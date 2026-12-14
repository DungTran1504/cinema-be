// node test-api.mjs — nạp api.js với k6/http giả, kiểm mọi request có timeout (mặc định 10s, đổi bằng HTTP_TIMEOUT).
import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';

async function load(env) {
  const calls = [];
  const res = { status: 201, json: () => ({ status: 'PAID' }) };
  globalThis.__http = {
    get: (u, p) => (calls.push(p), res), post: (u, b, p) => (calls.push(p), res), del: (u, b, p) => (calls.push(p), res),
  };
  globalThis.__ENV = env;
  const src = readFileSync(new URL('./api.js', import.meta.url), 'utf8')
    .replace("import http from 'k6/http';", 'const http = globalThis.__http;')
    .replace("import { sleep } from 'k6';", 'const sleep = () => {};')
    .replace("import { Counter } from 'k6/metrics';", 'class Counter { add() {} }')
    .replace(/__ENV/g, 'globalThis.__ENV');
  const api = await import('data:text/javascript,' + encodeURIComponent(src) + '%2F%2F' + Math.random());
  return { api, calls };
}

const seed = { slug: 's', showtimeId: 'x' };
const h = { holdId: 'h', holdToken: 't' };
for (const [env, want] of [[{}, '10s'], [{ HTTP_TIMEOUT: '3s' }, '3s']]) {
  const { api, calls } = await load(env);
  api.hold(seed, ['a']); api.hold(seed, ['a'], 'tok'); api.createOrder(seed, h); api.release(seed, h);
  api.simulate('p', 'success'); api.getOrder(seed, h, 'o'); api.counterOrder(seed, 'tok', 'h'); api.seats(seed);
  assert.equal(calls.length, 8);
  calls.forEach((p, i) => assert.equal(p.timeout, want, `request #${i} thiếu timeout ${want}`));
  console.log(`OK   8 request đều có timeout ${want}`);
}

// E2/E9: khách chỉ mua khi phòng còn ≥ nửa ghế trống (để ghế đổi trạng thái suốt thí nghiệm).
{
  const { api } = await load({});
  const room = (free, total) => ({ seats: Array.from({ length: total }, (_, i) => ({ seatId: `s${i}`, status: i < free ? 'AVAILABLE' : 'SOLD' })) });
  assert.deepEqual(api.freeOf(room(2, 4)), ['s0', 's1']);
  assert.deepEqual(api.freeOf(null), []);
  const can = (free, total) => api.canBuy(room(free, total), api.freeOf(room(free, total)));
  assert.equal(can(108, 216), true);
  assert.equal(can(107, 216), false);
  assert.equal(can(216, 216), true);
  console.log('OK   canBuy: mua khi còn ≥ nửa phòng (108/216 mua, 107/216 không)');
}
