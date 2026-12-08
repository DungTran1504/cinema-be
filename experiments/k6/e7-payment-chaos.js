// E7: luồng đặt vé bình thường trong lúc cổng thanh toán hỗn loạn (pha do run-e7.sh đặt qua chaos.sh).
import { check, sleep } from 'k6';
import { hold, createOrder, simulate, seats, pick } from './lib/api.js';

const seed = JSON.parse(open(__ENV.SEED));

export const options = {
  scenarios: {
    flow: { executor: 'constant-vus', vus: 30, duration: __ENV.DURATION || '2m' },
  },
  thresholds: {
    http_5xx: ['count==0'],
  },
};

export default function () {
  const map = seats(seed);
  const free = map ? map.seats.filter((s) => s.status === 'AVAILABLE').map((s) => s.seatId) : [];
  if (free.length === 0) {
    sleep(2);
    return;
  }
  const h = hold(seed, pick(free, 1), null, { phase: __ENV.PHASE || '' });
  if (h.res.status !== 201) return;
  const o = createOrder(seed, h.body, { phase: __ENV.PHASE || '' });
  if (!check(o.res, { 'tạo đơn: 201': (r) => r.status === 201 })) return;
  check(simulate(o.body.paymentId, Math.random() < 0.8 ? 'success' : 'fail'), { 'giả lập: 200': (r) => r.status === 200 });
  sleep(1 + Math.random() * 2);
}
