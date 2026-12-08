// node test-e3.mjs — chạy 1 hành trình trả tiền của e3-ramp.js với api giả: ghế phải quay lại (fail + nhả), không bán đứt.
import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';

const calls = [];
globalThis.__api = {
  seats: () => ({ seats: [{ seatId: 'a', status: 'AVAILABLE' }] }),
  pick: (l, n) => l.slice(0, n),
  hold: () => ({ res: { status: 201 }, body: { holdId: 'h', holdToken: 't' } }),
  createOrder: () => ({ res: { status: 201 }, body: { id: 'o', paymentId: 'p' } }),
  simulate: (p, r) => calls.push(`simulate:${r}`),
  waitSettled: () => (calls.push('waitSettled'), 'CANCELLED'),
  release: () => calls.push('release'),
};
globalThis.__ENV = { SEED: 'seed.json' };
globalThis.open = () => JSON.stringify({ slug: 's', showtimeId: 'x', showtimes: ['x'] });
const src = readFileSync(new URL('../e3-ramp.js', import.meta.url), 'utf8')
  .replace("import http from 'k6/http';", 'const http = { setResponseCallback() {}, expectedStatuses() {} };')
  .replace(/import \{([^}]*)\} from '\.\/lib\/api\.js';/, 'const {$1} = globalThis.__api;')
  .replace(/__ENV/g, 'globalThis.__ENV');
const e3 = await import('data:text/javascript,' + encodeURIComponent(src));
Math.random = () => 0.01;
e3.default();
assert.deepEqual(calls, ['simulate:fail', 'waitSettled', 'release']);
console.log('OK   hành trình trả tiền: simulate fail → chờ đơn xong → nhả ghế');
