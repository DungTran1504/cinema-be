// Gọi API qua Traefik kèm header Host; đếm 5xx/429 cho ngưỡng.
// k3d: BASES=http://127.0.0.1:8088, HOST_SUFFIX=cinema.localhost. GCP: BASES = NodePort 3 nút, HOST_SUFFIX = tên miền.
import http from 'k6/http';
import { sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASES = (__ENV.BASES || __ENV.BASE || 'http://127.0.0.1:8088').split(',');
const SUFFIX = __ENV.HOST_SUFFIX || 'cinema.localhost';
const PAY_HOST = `pay.${SUFFIX}`;
// Request treo (nút chết, TCP không trả lời) phải fail nhanh để đo được cửa sổ gián đoạn.
const TIMEOUT = __ENV.HTTP_TIMEOUT || '10s';

// Mỗi request chọn ngẫu nhiên một nút (giống LB rải tải).
export function base() {
  return BASES[Math.floor(Math.random() * BASES.length)];
}

export function wsBase() {
  return base().replace(/^http/, 'ws');
}

export function returnUrl(seed) {
  return (__ENV.RETURN_URL_TEMPLATE || 'http://{slug}.cinema.localhost:8088/').replace('{slug}', seed.slug);
}

export const http5xx = new Counter('http_5xx');
export const http429 = new Counter('http_429');

export function host(seed) {
  return `${seed.slug}.${SUFFIX}`;
}

export function track(res) {
  if (res.status >= 500) http5xx.add(1);
  if (res.status === 429) http429.add(1);
  return res;
}

function body(res) {
  try {
    return res.json();
  } catch (e) {
    return null;
  }
}

function publicHeaders(seed, extra) {
  return Object.assign({ 'Content-Type': 'application/json', Host: host(seed), 'X-Tenant': seed.slug }, extra || {});
}

// token có thì giữ ghế với tư cách thu ngân (tenant lấy từ JWT).
export function hold(seed, seatIds, token, tags) {
  const headers = token
    ? { 'Content-Type': 'application/json', Host: host(seed), Authorization: `Bearer ${token}` }
    : publicHeaders(seed);
  const res = track(http.post(`${base()}/api/v1/booking/holds`, JSON.stringify({ showtimeId: seed.showtimeId, seatIds }),
    { timeout: TIMEOUT, headers, tags: Object.assign({ name: 'hold' }, tags || {}) }));
  return { res, body: res.status === 201 ? body(res) : null };
}

export function createOrder(seed, h, tags) {
  const payload = {
    holdId: h.holdId, customerName: 'Khách thí nghiệm', phone: '0901234567', email: 'k6@example.com',
    returnUrl: returnUrl(seed),
  };
  const res = track(http.post(`${base()}/api/v1/booking/orders`, JSON.stringify(payload),
    { timeout: TIMEOUT, headers: publicHeaders(seed, { 'X-Hold-Token': h.holdToken }), tags: Object.assign({ name: 'order' }, tags || {}) }));
  return { res, body: res.status === 201 || res.status === 200 ? body(res) : null };
}

export function release(seed, h, tags) {
  return track(http.del(`${base()}/api/v1/booking/holds/${h.holdId}`, null,
    { timeout: TIMEOUT, headers: publicHeaders(seed, { 'X-Hold-Token': h.holdToken }), tags: Object.assign({ name: 'release' }, tags || {}) }));
}

export function simulate(paymentId, result, tags) {
  return track(http.post(`${base()}/api/payments/${paymentId}/simulate?result=${result}`, null,
    { timeout: TIMEOUT, headers: { Host: PAY_HOST }, tags: Object.assign({ name: 'simulate' }, tags || {}) }));
}

export function getOrder(seed, h, orderId) {
  const res = track(http.get(`${base()}/api/v1/booking/orders/${orderId}`,
    { timeout: TIMEOUT, headers: publicHeaders(seed, { 'X-Hold-Token': h.holdToken }), tags: { name: 'order-get' } }));
  return res.status === 200 ? body(res) : null;
}

// Chờ đơn sang PAID; trả trạng thái cuối cùng thấy được.
export function waitPaid(seed, h, orderId, timeoutMs) {
  const deadline = Date.now() + timeoutMs;
  let status = null;
  while (Date.now() < deadline) {
    const o = getOrder(seed, h, orderId);
    status = o ? o.status : status;
    if (status === 'PAID') break;
    sleep(0.3);
  }
  return status;
}

// Chờ đơn rời PENDING_PAYMENT (webhook đã xử lý); trả trạng thái cuối cùng thấy được.
export function waitSettled(seed, h, orderId, timeoutMs) {
  const deadline = Date.now() + timeoutMs;
  let status = null;
  while (Date.now() < deadline) {
    const o = getOrder(seed, h, orderId);
    status = o ? o.status : status;
    if (status && status !== 'PENDING_PAYMENT') break;
    sleep(0.3);
  }
  return status;
}

export function counterOrder(seed, token, holdId) {
  const res = track(http.post(`${base()}/api/v1/booking/counter/orders`, JSON.stringify({ holdId, paymentMethod: 'CASH' }),
    { timeout: TIMEOUT, headers: { 'Content-Type': 'application/json', Host: host(seed), Authorization: `Bearer ${token}` }, tags: { name: 'counter' } }));
  return { res, body: res.status === 201 ? body(res) : null };
}

export function seats(seed) {
  const res = track(http.get(`${base()}/api/v1/booking/showtimes/${seed.showtimeId}/seats`,
    { timeout: TIMEOUT, headers: publicHeaders(seed), tags: { name: 'seats' } }));
  return res.status === 200 ? body(res) : null;
}

export function freeOf(map) {
  return map ? map.seats.filter((s) => s.status === 'AVAILABLE').map((s) => s.seatId) : [];
}

// Khách chỉ mua khi phòng còn ≥ nửa ghế trống, dưới mức đó giữ rồi nhả: ghế đổi trạng thái suốt thí nghiệm.
export function canBuy(map, free) {
  return free.length * 2 >= map.seats.length;
}

export function pick(list, n) {
  const copy = list.slice();
  for (let i = copy.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy.slice(0, n);
}
