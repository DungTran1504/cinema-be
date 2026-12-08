// E1: 1.000 người cùng giành 20 ghế giữa của một suất (spec §16).
import { check } from 'k6';
import { hold, createOrder, simulate, waitPaid, pick } from './lib/api.js';

const seed = JSON.parse(open(__ENV.SEED));
// Hàng F–G (row 5–6), cột 4–13.
const targets = seed.seats.filter((s) => (s.row === 5 || s.row === 6) && s.col >= 4 && s.col <= 13).map((s) => s.id);

export const options = {
  scenarios: {
    contention: { executor: 'per-vu-iterations', vus: 1000, iterations: 1, maxDuration: '3m' },
  },
  thresholds: {
    http_5xx: ['count==0'],
    http_429: ['count==0'],
    checks: ['rate>0.99'],
  },
};

export default function () {
  const h = hold(seed, pick(targets, 1 + Math.floor(Math.random() * 2)));
  check(h.res, { 'giữ ghế: 201 hoặc 409': (r) => r.status === 201 || r.status === 409 });
  if (h.res.status !== 201) return;
  const o = createOrder(seed, h.body);
  if (!check(o.res, { 'tạo đơn: 201': (r) => r.status === 201 })) return;
  check(simulate(o.body.paymentId, 'success'), { 'thanh toán giả lập: 200': (r) => r.status === 200 });
  check(waitPaid(seed, h.body, o.body.id, 15000), { 'đơn PAID': (s) => s === 'PAID' });
}
