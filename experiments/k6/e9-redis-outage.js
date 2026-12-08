// E9: tắt toàn bộ Redis giữa lúc tải (run-e9.sh tắt ở giây 120, bật lại ở giây 240).
// Đặt vé phải vẫn đúng; client realtime theo spec §9 phải tự đồng bộ lại khi Redis về.
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';
import { hold, createOrder, release, simulate, seats, pick } from './lib/api.js';
import { observe } from './lib/observer.js';

const seed = JSON.parse(open(__ENV.SEED));
const deltasAfterRecovery = new Counter('deltas_after_recovery');
const observerMismatch = new Counter('observer_mismatch');

export const options = {
  scenarios: {
    online: { executor: 'constant-vus', vus: 50, duration: '330s', exec: 'online' },
    observer: { executor: 'per-vu-iterations', vus: 5, iterations: 1, maxDuration: '400s', exec: 'observer' },
  },
  thresholds: {
    http_5xx: ['count==0'],
    'checks{phase:outage}': ['rate>0.95'],
    deltas_after_recovery: ['count>0'],
    observer_mismatch: ['count==0'],
  },
};

function elapsedSec() {
  return (Date.now() - exec.scenario.startTime) / 1000;
}

function phase() {
  const t = elapsedSec();
  return t < 120 ? 'before' : t < 250 ? 'outage' : 'after';
}

export function online() {
  const tags = { phase: phase() };
  const map = seats(seed);
  const free = map ? map.seats.filter((s) => s.status === 'AVAILABLE').map((s) => s.seatId) : [];
  if (free.length === 0) {
    sleep(1);
    return;
  }
  const h = hold(seed, pick(free, 1 + Math.floor(Math.random() * 2)), null, tags);
  check(h.res, { 'giữ ghế: 201 hoặc 409': (r) => r.status === 201 || r.status === 409 }, tags);
  if (h.res.status === 201) {
    if (Math.random() < 0.7) {
      const o = createOrder(seed, h.body, tags);
      if (check(o.res, { 'tạo đơn: 201': (r) => r.status === 201 }, tags)) simulate(o.body.paymentId, 'success', tags);
    } else {
      release(seed, h.body, tags);
    }
  }
  sleep(0.5 + Math.random());
}

export function observer() {
  observe(seed, 380 * 1000, observerMismatch, () => {
    if (elapsedSec() > 260) deltasAfterRecovery.add(1);
  });
}
