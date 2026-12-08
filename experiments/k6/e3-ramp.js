// E3: tăng tải từ START_RATE lên MAX_RATE hành trình/giây trong RAMP_S giây, dừng khi lỗi > 1% hoặc p95 > 1 giây.
// Trần thật tính lại theo cửa sổ 30 giây từ CSV (lib/ceiling.py); ngưỡng ở đây chỉ để dừng sớm.
import http from 'k6/http';
import { hold, createOrder, release, simulate, waitSettled, seats, pick } from './lib/api.js';

http.setResponseCallback(http.expectedStatuses({ min: 200, max: 399 }, 409, 410));

const seed = JSON.parse(open(__ENV.SEED));
const showtimes = seed.showtimes || [seed.showtimeId];
const START = parseInt(__ENV.START_RATE || '10', 10);
const MAX = parseInt(__ENV.MAX_RATE || '600', 10);
const RAMP_S = parseInt(__ENV.RAMP_S || '1200', 10);

export const options = {
  scenarios: {
    ramp: {
      executor: 'ramping-arrival-rate', startRate: START, timeUnit: '1s', preAllocatedVUs: 200, maxVUs: 3000,
      stages: [{ target: MAX, duration: `${RAMP_S}s` }],
    },
  },
  thresholds: {
    http_req_failed: [{ threshold: 'rate<0.01', abortOnFail: true, delayAbortEval: '60s' }],
    http_req_duration: [{ threshold: 'p(95)<1000', abortOnFail: true, delayAbortEval: '60s' }],
  },
};

// Xem + giữ + nhả; 5% đi hết đường thanh toán nhưng cổng báo thất bại ⇒ ghế về lượt giữ rồi nhả,
// để ghế không cạn giữa lượt đo (cạn ghế thì hành trình chỉ còn 1 GET, trần bị thổi lên).
export default function () {
  const s = Object.assign({}, seed, { showtimeId: showtimes[Math.floor(Math.random() * showtimes.length)] });
  const map = seats(s);
  const free = map ? map.seats.filter((x) => x.status === 'AVAILABLE').map((x) => x.seatId) : [];
  if (free.length === 0) return;
  const h = hold(s, pick(free, 1));
  if (h.res.status !== 201) return;
  if (Math.random() < 0.05) {
    const o = createOrder(s, h.body);
    if (o.res.status === 201) {
      simulate(o.body.paymentId, 'fail');
      waitSettled(s, h.body, o.body.id, 5000);
    }
  }
  release(s, h.body);
}
