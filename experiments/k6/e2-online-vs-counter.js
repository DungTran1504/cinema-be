// E2: 500 khách online + 5 thu ngân cùng bán một suất; ghế quầy bán phải hiện ngay trên sơ đồ khách (spec §16).
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';
import { setInterval, clearInterval, setTimeout } from 'k6/timers';
import { WebSocket } from 'k6/websockets';
import { wsBase, host, hold, createOrder, release, simulate, counterOrder, seats, freeOf, canBuy, pick } from './lib/api.js';

const seed = JSON.parse(open(__ENV.SEED));
const DURATION_S = 180;
// Mỗi thu ngân bán một lượt mỗi 10 giây: nửa phòng lớn (108 ghế) đủ bán quanh 3 phút.
const CASHIER_EVERY_S = 10;
const counterSales = new Counter('counter_sales');
const counterVisible = new Trend('counter_visible_ms', true);

export const options = {
  scenarios: {
    online: { executor: 'constant-vus', vus: 500, duration: `${DURATION_S}s`, exec: 'online' },
    cashier: { executor: 'per-vu-iterations', vus: 5, iterations: 1, maxDuration: `${DURATION_S + 30}s`, exec: 'cashier' },
  },
  thresholds: {
    http_5xx: ['count==0'],
    http_429: ['count==0'],
    counter_sales: ['count>0'],
    counter_visible_ms: ['p(95)<1000'],
    'checks{scenario:online}': ['rate>0.99'],
  },
};

export function online() {
  const map = seats(seed);
  const free = freeOf(map);
  if (free.length === 0) {
    sleep(1);
    return;
  }
  const h = hold(seed, pick(free, 1 + Math.floor(Math.random() * 3)));
  check(h.res, { 'giữ ghế: 201 hoặc 409': (r) => r.status === 201 || r.status === 409 });
  if (h.res.status === 201) {
    if (canBuy(map, free) && Math.random() < 0.7) {
      const o = createOrder(seed, h.body);
      if (check(o.res, { 'tạo đơn: 201': (r) => r.status === 201 })) simulate(o.body.paymentId, 'success');
    } else {
      check(release(seed, h.body), { 'nhả ghế: 204': (r) => r.status === 204 });
    }
  }
  sleep(0.5 + Math.random() * 1.5);
}

// Thu ngân vừa theo dõi sơ đồ qua WebSocket vừa bán; đo từ lúc gửi lệnh bán tới lúc thấy ghế SOLD.
export function cashier() {
  const token = seed.cashiers[(exec.vu.idInTest - 1) % seed.cashiers.length].token;
  const sentAt = {};
  const ws = new WebSocket(`${wsBase()}/ws`, null, { headers: { Host: host(seed) } });
  let timer = null;
  const sell = () => {
    const free = freeOf(seats(seed));
    if (free.length === 0) return;
    const h = hold(seed, pick(free, 1 + Math.floor(Math.random() * 2)), token);
    if (h.res.status !== 201) return;
    const t0 = Date.now();
    const c = counterOrder(seed, token, h.body.holdId);
    if (check(c.res, { 'bán tại quầy: 201': (r) => r.status === 201 })) {
      counterSales.add(1);
      h.body.seatIds.forEach((id) => { sentAt[id] = t0; });
    }
  };
  ws.onopen = () => {
    ws.send(JSON.stringify({ type: 'subscribe', showtimeId: seed.showtimeId }));
    setTimeout(() => {
      clearInterval(timer);
      ws.close();
    }, DURATION_S * 1000);
  };
  ws.onmessage = (e) => {
    const m = JSON.parse(e.data);
    // Bán ngay khi đã nhận snapshot (đăng ký xong), sau đó đều đặn.
    if (m.type === 'snapshot' && timer === null) {
      sell();
      timer = setInterval(sell, CASHIER_EVERY_S * 1000);
      return;
    }
    if (m.type !== 'delta') return;
    m.changes.forEach((c) => {
      if (c.status === 'SOLD' && sentAt[c.seatId] !== undefined) {
        counterVisible.add(Date.now() - sentAt[c.seatId]);
        delete sentAt[c.seatId];
      }
    });
  };
}
