// Trang nút vặn sự cố. Tên rạp, mã đơn, kết quả webhook do người ngoài đặt: chỉ đưa vào trang bằng textContent.
const POLL_MS = 3000;
const OFF = { webhookDelayMs: 0, failureRatePct: 0, duplicateCount: 0, dropWebhook: false, outOfOrder: false, badSignature: false };
const RANGES = ['webhookDelayMs', 'failureRatePct'];
const SWITCHES = ['dropWebhook', 'outOfOrder', 'badSignature'];
const LABELS = {
  webhookDelayMs: 'Độ trễ webhook',
  failureRatePct: 'Tỉ lệ thất bại',
  duplicateCount: 'Số lần gửi trùng',
  dropWebhook: 'Mất webhook',
  outOfOrder: 'Gửi sai thứ tự',
  badSignature: 'Sai chữ ký',
};
const MAX_TIMES = 5;

const $ = (id) => document.getElementById(id);
const clone = (id) => $(id).content.firstElementChild.cloneNode(true);
const number = new Intl.NumberFormat('vi-VN');
const time = new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', hourCycle: 'h23', hour: '2-digit', minute: '2-digit', second: '2-digit' });
const ms = (n) => number.format(n) + ' ms';

/** Cấu hình server báo gần nhất. */
let saved = null;
/** Giá trị người dùng đang kéo hoặc đang chờ lưu; hiện đè lên `saved` nên lần hỏi định kỳ không kéo nút về. */
const wanted = new Map();
let queue = [];
let active = null;
let writes = 0;
let stopped = false;

async function api(path, method = 'GET', body) {
  // location.origin: mở trang bằng địa chỉ có sẵn mật khẩu (http://a:b@…) thì fetch từ chối đường dẫn tương đối.
  const response = await fetch(`${location.origin}/admin/api/${path}`, {
    method,
    // Cloudflare Access hết phiên thì chuyển hướng sang trang đăng nhập của họ.
    redirect: 'manual',
    signal: AbortSignal.timeout(10_000),
    // Có X-Requested-With thì 401 không bật hộp hỏi mật khẩu của trình duyệt ở mỗi lần hỏi.
    headers: { 'X-Requested-With': 'XMLHttpRequest', ...(body && { 'Content-Type': 'application/json' }) },
    body: body && JSON.stringify(body),
  });
  if (response.status === 401 || response.type === 'opaqueredirect') {
    stop();
  }
  if (!response.ok) {
    throw Object.assign(new Error(`HTTP ${response.status}`), { status: response.status });
  }
  return response.json();
}

function stop() {
  stopped = true;
  clearTimeout(timer);
  queue = [];
  wanted.clear();
  $('expired').hidden = false;
  showLive('offline');
  render();
}

// ---------- Nút vặn ----------

const value = (field) => (wanted.has(field) ? wanted.get(field) : saved[field]);

function setText(node, text) {
  // Gán lại chữ y hệt cũng làm trình đọc màn hình đọc lại.
  if (node.textContent !== text) {
    node.textContent = text;
  }
}

function render() {
  for (const id of [...RANGES, ...SWITCHES, 'less', 'more', 'all-off']) {
    $(id).disabled = !saved || stopped;
  }
  if (!saved) {
    return;
  }
  renderRange('webhookDelayMs', ms(value('webhookDelayMs')));
  renderRange('failureRatePct', `${value('failureRatePct')}%`);
  const times = value('duplicateCount') + 1;
  setText($('duplicateCount-text'), `×${times}`);
  setText($('duplicateCount'), String(times));
  $('less').setAttribute('aria-disabled', times <= 1);
  $('more').setAttribute('aria-disabled', times >= MAX_TIMES);
  markOn('duplicateCount');
  for (const field of SWITCHES) {
    $(field).setAttribute('aria-checked', value(field));
    markOn(field);
  }
  renderBanner();
}

function renderRange(field, text) {
  const input = $(field);
  // Đang kéo thì hai số bằng nhau: không gán lại vào giữa lượt kéo.
  if (input.valueAsNumber !== value(field)) {
    input.value = value(field);
  }
  input.setAttribute('aria-valuetext', text);
  setText($(`${field}-text`), text);
  markOn(field);
}

const markOn = (field) => $(field).closest('.kx-knob').classList.toggle('is-on', Boolean(value(field)));

/** Dải báo theo cấu hình đã lưu, không theo nút đang kéo. */
function renderBanner() {
  const on = [
    saved.webhookDelayMs > 0 && `trễ ${ms(saved.webhookDelayMs)}`,
    saved.failureRatePct > 0 && `thất bại ${saved.failureRatePct}%`,
    saved.duplicateCount > 0 && `gửi trùng ×${saved.duplicateCount + 1}`,
    saved.dropWebhook && 'mất webhook',
    saved.outOfOrder && 'sai thứ tự',
    saved.badSignature && 'sai chữ ký',
  ].filter(Boolean);
  const hadFocus = document.activeElement === $('all-off');
  if (on.length) {
    setText($('on-count'), String(on.length));
    setText($('on-text'), on.join(' · '));
  }
  $('alarm').hidden = on.length === 0;
  $('calm').hidden = on.length > 0;
  if (hadFocus && on.length === 0) {
    $('calm').focus();
  }
}

/** Hiện ngay rồi gửi lần lượt từng việc; việc còn chờ mà bị việc mới thay hết thì bỏ. */
function send(change, method = 'PATCH') {
  for (const [field, v] of Object.entries(change)) {
    wanted.set(field, v);
  }
  queue = queue.filter((job) => !Object.keys(job.change).every((field) => field in change));
  queue.push({ method, change });
  render();
  flush();
}

async function flush() {
  if (active) {
    return;
  }
  while ((active = queue.shift() ?? null)) {
    const { method, change } = active;
    let error = null;
    writes++;
    try {
      saved = await api('chaos', method, change);
    } catch (e) {
      error = e;
    }
    writes++;
    for (const [field, v] of Object.entries(change)) {
      // Người dùng đã chỉnh tiếp thì giữ giá trị mới của họ.
      if (wanted.get(field) === v && !queue.some((job) => field in job.change)) {
        wanted.delete(field);
      }
    }
    render();
    report(error, method, change);
  }
}

function report(error, method, change) {
  if (stopped) {
    return;
  }
  // Lưu được nút này không xóa báo lỗi của nút khác.
  const all = method === 'PUT';
  const field = Object.keys(change)[0];
  if (all) {
    $('toasts').replaceChildren();
  } else {
    $('toasts').querySelector(`[data-field="${field}"]`)?.remove();
  }
  if (!error) {
    return;
  }
  const toast = clone('toast');
  toast.dataset.field = all ? '' : field;
  toast.querySelector('.cb-toast__title').textContent = all ? 'Chưa tắt hết được' : `Chưa lưu được “${LABELS[field]}”`;
  toast.querySelector('.cb-toast__msg').textContent = error.status
    ? `Cổng trả lời mã ${error.status}. Nút đã về giá trị cũ.`
    : 'Nút đã về giá trị cũ. Kiểm tra kết nối rồi thử lại.';
  toast.querySelector('button').addEventListener('click', () => toast.remove());
  $('toasts').append(toast);
}

/**
 * Kéo đi rồi thả về chỗ cũ thì trình duyệt không báo `change`: chốt ở đây để nút lại đi theo server.
 * `cancelled`: ngón tay thật ra đang cuộn trang, bỏ giá trị lỡ chạm.
 */
function settle(cancelled) {
  for (const field of RANGES) {
    if (!wanted.has(field) || [active, ...queue].some((job) => job && field in job.change)) {
      continue;
    }
    if (cancelled || wanted.get(field) === saved[field]) {
      wanted.delete(field);
      render();
    } else {
      send({ [field]: wanted.get(field) });
    }
  }
}

for (const field of RANGES) {
  $(field).addEventListener('input', (e) => {
    wanted.set(field, e.target.valueAsNumber);
    render();
  });
  $(field).addEventListener('change', (e) => send({ [field]: e.target.valueAsNumber }));
}
addEventListener('pointerup', () => setTimeout(settle, 0, false));
addEventListener('pointercancel', () => setTimeout(settle, 0, true));

for (const field of SWITCHES) {
  $(field).addEventListener('click', () => send({ [field]: !value(field) }));
}
$('less').addEventListener('click', () => value('duplicateCount') > 0 && send({ duplicateCount: value('duplicateCount') - 1 }));
$('more').addEventListener('click', () => value('duplicateCount') + 1 < MAX_TIMES && send({ duplicateCount: value('duplicateCount') + 1 }));
$('all-off').addEventListener('click', () => send(OFF, 'PUT'));
$('reload').addEventListener('click', () => location.reload());

// ---------- Bảng giao dịch ----------

/** Map, không phải object: bên nhận trả `result` là `constructor` thì vẫn chỉ là một mã lạ. */
const ACCEPTED = new Map([
  ['APPLIED', ['ok']],
  ['DUPLICATE', ['dup', 'trùng, đã bỏ qua']],
  ['STALE', ['dup', 'đến sau, đã bỏ qua']],
  ['NEEDS_REFUND', ['ok', 'hết ghế, hoàn tiền']],
]);

function outcome(attempt) {
  if (attempt.status === null) {
    return ['bad', 'không trả lời'];
  }
  if (attempt.badSignature) {
    return ['bad', 'sai chữ ký'];
  }
  if (attempt.status < 200 || attempt.status > 299) {
    return ['bad', 'bị từ chối'];
  }
  return attempt.result === null ? ['ok'] : (ACCEPTED.get(attempt.result) ?? ['', attempt.result]);
}

function after(millis) {
  return millis >= 60_000 ? `+${number.format(Math.round(millis / 60_000))} phút` : `+${ms(Math.max(0, millis))}`;
}

/** [kiểu, chữ] của từng lần gửi, xếp theo giờ gửi rồi tới các bản đang chờ và các bản bị bỏ. */
function chips(payment) {
  const { deliveries } = payment;
  const done = Date.parse(payment.finishedAt);
  const tries = deliveries
    .flatMap((d) => d.tries.map((t) => ({ ...t, badSignature: d.badSignature })))
    .sort((a, b) => Date.parse(a.at) - Date.parse(b.at) || (a.at < b.at ? -1 : 1))
    .map((t) => {
      const [kind, note] = outcome(t);
      return [kind, [after(Date.parse(t.at) - done), t.status, note].filter(Boolean).join(' · ')];
    });
  const withoutDetail = deliveries.filter((d) => ['SENT', 'FAILED'].includes(d.status) && d.tries.length === 0).map(() => ['', 'không có chi tiết']);
  const waiting = deliveries
    .filter((d) => d.status === 'PENDING')
    .map((d) => Date.parse(d.nextAttemptAt))
    .sort((a, b) => a - b)
    .map((at) => ['', `hẹn gửi lúc ${time.format(at)}`]);
  const dropped = deliveries.filter((d) => d.status === 'DROPPED').map(() => ['', 'không gửi']);
  return [...tries, ...withoutDetail, ...waiting, ...dropped].map(([kind, text], i) => [kind, `#${i + 1} ${text}`]);
}

function badge(payment) {
  if (payment.status === 'SUCCESS') {
    return clone(payment.deliveries.some((d) => d.status === 'SENT') ? 'badge-paid' : 'badge-waiting');
  }
  return clone(`badge-${payment.status.toLowerCase()}`);
}

function node(tag, className, text) {
  const e = document.createElement(tag);
  e.className = className;
  e.textContent = text;
  return e;
}

function cell(child, className = '') {
  const td = node('td', className, '');
  td.append(child);
  return td;
}

/** Lúc khách trả xong, để khớp với số ms ở các lần gửi; chưa trả thì lúc tạo. */
const moment = (payment) => Date.parse(payment.finishedAt ?? payment.createdAt);

function row(payment) {
  const list = node('span', 'kx-tries', '');
  list.setAttribute('role', 'list');
  for (const [kind, text] of chips(payment)) {
    const chip = node('span', kind ? `kx-try is-${kind}` : 'kx-try', text);
    chip.setAttribute('role', 'listitem');
    list.append(chip);
  }
  const tr = document.createElement('tr');
  tr.append(
    cell(node('span', 'kx-mono', time.format(moment(payment)))),
    cell(node('span', 'kx-mono', payment.id)),
    node('td', 'kx-who', [payment.merchantName, payment.orderCode].filter(Boolean).join(' · ')),
    node('td', 'is-num', `${number.format(payment.amount)} ₫`),
    cell(badge(payment)),
    cell(list),
  );
  return tr;
}

let shown = '';

function renderPayments(payments) {
  // Không dựng lại khi dữ liệu y nguyên: giữ chỗ đang bôi đen và con trỏ đọc.
  const key = JSON.stringify(payments);
  if (key === shown) {
    return;
  }
  shown = key;
  const rows = payments.toSorted((a, b) => moment(b) - moment(a)).map(row);
  if (rows.length === 0) {
    const empty = node('td', 'cb-table__muted', 'Chưa có giao dịch nào.');
    empty.colSpan = 6;
    rows.push(document.createElement('tr'));
    rows[0].append(empty);
  }
  $('payments').replaceChildren(...rows);
}

// ---------- Hỏi lại định kỳ ----------

let timer;
let polling = false;
let live = '';

function showLive(state) {
  if (state !== live) {
    live = state;
    $('live').replaceChildren(clone(`live-${state}`));
  }
}

async function poll() {
  clearTimeout(timer);
  if (polling || stopped || document.hidden) {
    return;
  }
  polling = true;
  const before = writes;
  const [config, payments] = await Promise.allSettled([api('chaos'), api('payments')]);
  polling = false;
  if (stopped) {
    return;
  }
  // Có lượt lưu xen vào thì câu trả lời này có thể đã cũ.
  if (config.value && before === writes) {
    saved = config.value;
    render();
  }
  if (payments.value) {
    renderPayments(payments.value);
  }
  showLive(config.value && payments.value ? 'live' : navigator.onLine ? 'reconnecting' : 'offline');
  if (!document.hidden) {
    timer = setTimeout(poll, POLL_MS);
  }
}

document.addEventListener('visibilitychange', () => (document.hidden ? clearTimeout(timer) : poll()));
addEventListener('online', poll);
addEventListener('offline', () => stopped || showLive('offline'));
poll();
