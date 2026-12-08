// Client realtime đúng spec §9: lệch version ⇒ xin lại snapshot; 30 giây đồng bộ một lần;
// mất kết nối hoặc nhận "reconnect" ⇒ nối lại sau 1–5 giây. Hết giờ thì so sơ đồ cục bộ với HTTP.
import { setInterval, clearInterval, setTimeout } from 'k6/timers';
import { WebSocket } from 'k6/websockets';
import { wsBase, host, seats } from './api.js';

/**
 * observe(seed, durationMs, mismatch, onDelta)
 * - mismatch: Counter, cộng số ghế lệch khi so cuối cùng (không lấy được sơ đồ ⇒ +1).
 * - onDelta: hàm gọi mỗi khi nhận delta (vd đếm delta sau khi Redis về).
 */
export function observe(seed, durationMs, mismatch, onDelta) {
  const state = {};
  let version = -1;
  let ws = null;
  let finished = false;

  const subscribe = () => {
    if (ws && ws.readyState === 1) ws.send(JSON.stringify({ type: 'subscribe', showtimeId: seed.showtimeId }));
  };
  const connect = () => {
    ws = new WebSocket(`${wsBase()}/ws`, null, { headers: { Host: host(seed) } });
    ws.onopen = subscribe;
    ws.onmessage = (e) => {
      const m = JSON.parse(e.data);
      if (m.type === 'snapshot') {
        m.seats.forEach((s) => { state[s.seatId] = s.status; });
        version = m.version;
      } else if (m.type === 'delta') {
        if (onDelta) onDelta(m);
        if (version >= 0 && m.version !== version + 1) {
          subscribe();
          return;
        }
        m.changes.forEach((c) => { state[c.seatId] = c.status; });
        version = m.version;
      } else if (m.type === 'reconnect') {
        ws.close();
      }
    };
    ws.onclose = () => {
      if (!finished) setTimeout(connect, 1000 + Math.random() * 4000);
    };
    ws.onerror = () => {};
  };

  connect();
  const resync = setInterval(subscribe, 30000);
  setTimeout(() => {
    finished = true;
    clearInterval(resync);
    const map = seats(seed);
    if (map) {
      map.seats.forEach((s) => {
        if (state[s.seatId] !== s.status) mismatch.add(1);
      });
    } else {
      mismatch.add(1);
    }
    if (ws) ws.close();
  }, durationMs);
}
