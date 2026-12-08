// Tải đều cho E4/E5/E6/E10: RATE hành trình/giây trong DURATION_S giây, rải trên nhiều suất.
// Hành trình: xem sơ đồ → giữ 1 ghế → PAY_RATIO trả tiền (chờ PAID, ghi "PAID <id>" ra log) / còn lại nhả ghế.
// Không đặt ngưỡng: run-e*.sh tính cửa sổ lỗi từ CSV (lib/outage-window.sh) và kiểm đơn PAID trong DB.
import http from 'k6/http';
import { Counter } from 'k6/metrics';
import { hold, createOrder, release, simulate, waitPaid, seats, pick } from './lib/api.js';
import { observe } from './lib/observer.js';

http.setResponseCallback(http.expectedStatuses({ min: 200, max: 399 }, 409, 410));

const seed = JSON.parse(open(__ENV.SEED));
const showtimes = seed.showtimes || [seed.showtimeId];
const RATE = parseInt(__ENV.RATE || '20', 10);
const DURATION_S = parseInt(__ENV.DURATION_S || '600', 10);
const PAY_RATIO = parseFloat(__ENV.PAY_RATIO || '0.3');
const observerMismatch = new Counter('observer_mismatch');
const paidConfirmed = new Counter('paid_confirmed');

export const options = {
  scenarios: {
    journeys: {
      executor: 'constant-arrival-rate', rate: RATE, timeUnit: '1s', duration: `${DURATION_S}s`,
      preAllocatedVUs: RATE * 4, maxVUs: RATE * 20, exec: 'journey',
    },
    observer: { executor: 'per-vu-iterations', vus: 3, iterations: 1, maxDuration: `${DURATION_S + 90}s`, exec: 'watch' },
  },
};

export function journey() {
  const s = Object.assign({}, seed, { showtimeId: showtimes[Math.floor(Math.random() * showtimes.length)] });
  const map = seats(s);
  const free = map ? map.seats.filter((x) => x.status === 'AVAILABLE').map((x) => x.seatId) : [];
  if (free.length === 0) return;
  const h = hold(s, pick(free, 1));
  if (h.res.status !== 201) return;
  if (Math.random() >= PAY_RATIO) {
    release(s, h.body);
    return;
  }
  const o = createOrder(s, h.body);
  if (o.res.status !== 201) return;
  if (simulate(o.body.paymentId, 'success').status !== 200) return;
  if (waitPaid(s, h.body, o.body.id, 15000) === 'PAID') {
    paidConfirmed.add(1);
    console.log(`PAID ${o.body.id}`);
  }
}

// Client realtime theo dõi suất đầu tiên suốt lượt chạy, cuối cùng so với sơ đồ thật.
export function watch() {
  observe(seed, (DURATION_S + 30) * 1000, observerMismatch);
}
