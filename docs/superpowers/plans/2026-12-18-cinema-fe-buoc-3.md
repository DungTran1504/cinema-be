# cinema-fe bước 3 (sơ đồ ghế + realtime) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dựng lib `@cinema/seat-map` (Seat, SeatLegend, SeatMap 3 chế độ, HoldTimer, SummaryBar, LiveIndicator) và lib `@cinema/realtime` (WebSocket sơ đồ ghế theo phiên bản), kèm mẫu Phòng 1/3/5 trên trang `/_ds`.

**Architecture:**
- Phần tính toán tách thành hàm thuần, có test Vitest: dựng phòng, nhãn đọc, điều hướng phím, phóng/khung nhìn, chọn vùng, áp delta.
- Component Angular giữ DOM và class `cb-*` y như `docs/design/reference/react/seat.jsx` và `booking.jsx`, để dùng thẳng `bundle.css`.
- `SeatMap` chỉ nhận `room` + `state` + `connection`, không tự mở WebSocket. Lib `realtime` cung cấp signal trạng thái ghế và kết nối cho từng suất.

**Tech Stack:** Angular 21.2 (zoneless, signals), Vitest + jsdom, Playwright MCP.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.4, §5.6. Nguồn hành vi:
- `cinema-fe/docs/design/INTERACTIONS.md` §1–3.
- `docs/design/reference/docs/seat-map.md`.
- `docs/design/components/{Seat,SeatLegend,SeatMap,HoldTimer,SummaryBar,LiveIndicator}.md`.
- `reference/react/seat.jsx` (toàn bộ) và `booking.jsx` (dòng 1–76).

## Global Constraints

- Repo `~/Workspace/cinema-booking/cinema-fe`, nhánh `feat/buoc-3-so-do-ghe` cắt từ `origin/main`. Dùng `npx ng`.
- Code sơ đồ ghế nằm trong `projects/seat-map/src/lib/`, code realtime trong `projects/realtime/src/lib/`; export qua `public-api.ts` của từng lib. Lib `seat-map` được import `@cinema/ui` (Icon, Button, pipe, `formatVND`, `formatClock`). Thêm 2 target vào script `test` của `package.json`: `ng test seat-map --watch=false && ng test realtime --watch=false`.
- Giữ nguyên DOM, class, ARIA và chữ tiếng Việt của bản React; chép đúng từng ký tự các chuỗi sau:
  - `SEAT_TYPES`, `STATE_TEXT`, `HELD_TEXT`, nhãn chú thích.
  - `LIVE` (Trực tiếp / Đang kết nối lại… / Mất kết nối và câu dải băng).
  - Lời đọc của HoldTimer.
  - `'Bạn chỉ chọn được tối đa ${maxSeats} ghế mỗi lượt'`, `'Đang kết nối lại, tạm thời chưa chọn được ghế mới'`.
  - Nhãn nút `Phóng to` / `Thu nhỏ` / `Vừa màn hình`.
- Component không có CSS riêng, trừ `:host { display: contents; }`. Các style inline có trong bản React (cột lưới `22px repeat(cols, var(--s)) 22px`, `rowGap` 8px cho thu ngân / 6px cho chế độ khác, `--s: var(--seat-<size>)`, `transform` của canvas, vị trí ô theo `gridColumn`/`gridRow`) chép nguyên, vì đó là bố cục chứ không phải màu.
- Hằng số hành vi: nhấp sáng 320 ms, rung 380 ms, lề cụm nút phóng 96 px (48 px mỗi bên), `maxK = max(fitK × 3, 1.5)`, bước phóng ×1,5, ngưỡng kéo 6 px, bản đồ thu nhỏ rộng 112 px, `maxSeats` mặc định 8, ping 25 s, đồng bộ lại 30 s, giãn cách nối lại `min(15000, 500 × 2^n) × (0.5 + random/2)` ms.
- Giao thức gateway (`cinema-be/realtime-gateway`):
  - Client gửi `{"type":"subscribe","showtimeId"}`, `{"type":"unsubscribe","showtimeId"}`, `{"type":"ping"}`.
  - Server gửi `snapshot` (`SeatMapSnapshot`: `showtimeId, version, salesStatus, salesCloseAt, startsAt, movieTitle, cinemaName, roomName, rows, cols, rowLabels[], seats[{seatId,label,type,price,status,heldBy,row,col,span}]` + `type`), `delta` (`{type,showtimeId,version,changes[{seatId,status,heldBy}],publishedAt}`), `pong`, `reconnect`, `error` (`{type:"error",code}`, mã `BAD_MESSAGE|RATE_LIMITED|TOO_MANY_SUBSCRIPTIONS|NOT_FOUND|UNAVAILABLE`).
  - Gửi lại `subscribe` cho suất đang theo dõi ⇒ nhận snapshot mới (dùng cho đồng bộ lại). Tối đa 5 suất mỗi kết nối.
- Ánh xạ backend → FE:
  - Loại ghế: `NORMAL→standard`, `VIP→vip`, `COUPLE→couple`.
  - Trạng thái: `AVAILABLE→available`, `HELD`/`PENDING_PAYMENT→held`, `SOLD→sold`, `BLOCKED→blocked`.
  - Người giữ: `ONLINE→online`, `COUNTER→counter`.
  - Ghế "của tôi" do màn gọi API biết (từ lượt giữ của mình), áp lên trên trạng thái realtime.
- Tiếng Việt, comment ít ngắn, TDD. Git như bước 2 (commit tiếng Việt + `Co-Authored-By`, push bằng gh credential, PR base `main`, chỉ merge khi người dùng duyệt).
- Không để ngữ cảnh bị nén: cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md` mục 5 sau mỗi task. Gần 85% ngữ cảnh thì dừng và báo người dùng.

## Review Focus

1. **Delta đến lệch phiên bản hoặc trùng** (Redis rơi tin, Sentinel đổi master): không được áp delta cũ hay nhảy cóc. Delta có `version ≤ hiện tại` thì bỏ; `> hiện tại + 1` thì gửi lại `subscribe` để lấy snapshot. Pin ở Task 7.
2. **Mất kết nối giữa lúc đang chọn ghế:** sơ đồ vẫn xem được, chặn chọn ghế mới, vẫn cho bỏ chọn ghế của mình; nối lại thì tự subscribe lại mọi suất. Pin ở Task 4 và Task 7.
3. **Thu ngân kéo vùng chọn nhiều hơn số ghế còn được chọn:** chỉ lấy đủ `maxSeats − đang chọn`, báo giới hạn; không lấy ghế đã bán/đang giữ. Pin ở Task 6.
4. **Người dùng bàn phím trong phòng có lối đi và hàng ghế đôi:** mũi tên lên/xuống sang ghế gần cột nhất, không kẹt ở lối đi. Lúc nào cũng có đúng một ghế nhận Tab, kể cả khi ghế đang focus đổi trạng thái. Pin ở Task 1 và Task 4.
5. **Đồng hồ khi tab bị treo rồi quay lại** (điện thoại khoá màn hình): tính theo `expiresAt − Date.now()`, không đếm lùi tích luỹ; hết giờ thì `expire` phát đúng một lần. Pin ở Task 3.

---

### Task 1: Mô hình phòng và hàm thuần

**Files:** Create `projects/seat-map/src/lib/model.ts`, `room.ts`, `room.spec.ts`, `nav.ts`, `nav.spec.ts`; Modify `projects/seat-map/src/public-api.ts`, `package.json` (script `test`)

**Interfaces:**
- Produces (`model.ts`):
  - `type SeatType = 'standard' | 'vip' | 'couple'`, `type SeatStatus = 'available' | 'mine' | 'held' | 'sold' | 'blocked'`, `type HeldBy = 'online' | 'counter'`, `type SeatMapMode = 'customer' | 'cashier' | 'editor'`, `type Connection = 'live' | 'reconnecting' | 'offline'`.
  - `interface SeatData { id: string; label: string; row: string; number: number | string; type: SeatType; status: SeatStatus; heldBy?: HeldBy; col: number; span: 1 | 2 }`. `id` là mã ổn định (UUID ở dữ liệu thật, bằng `label` ở dữ liệu mẫu); `label` là chữ hiển thị `F7`.
  - `interface Room { name: string; cols: number; rows: { label: string; cells: SeatData[] }[] }`.
  - `type SeatStateMap = Record<string, SeatStatus | { status: SeatStatus; heldBy?: HeldBy }>`.
  - `interface Prices { standard: number; vip: number; couple: number }`.
- Produces (`room.ts`):
  - `makeRoom(o)`, `PRICES`, `ROOMS.p1/p3/p5`, `sampleState(room, opts)`: port đúng `seat.jsx`, với `id = label`. `sampleState` dùng `rng` port từ `util.js` (thêm vào `room.ts`, không export).
  - `SEAT_TYPES`, `seatAriaLabel(seat, price, mode)`.
  - `mergeState(room: Room, state: SeatStateMap): SeatData[][]`.
  - `roomFromSnapshot(s: SnapshotSeatsLike): Room`, với `SnapshotSeatsLike = { roomName: string; cols: number; rowLabels: string[]; seats: { seatId: string; label: string; type: string; status: string; heldBy: string | null; row: number; col: number; span: number }[] }`. Hàng theo `rowLabels[row]`; `number` = phần số của `label`; ô trong hàng sắp theo `col`.
  - `toSeatStatus(status: string): SeatStatus`, `toSeatType(t: string): SeatType`, `toHeldBy(h: string | null): HeldBy | undefined`: ánh xạ ở Global Constraints. Giá trị lạ ⇒ `blocked` / `standard` / `undefined`.
- Produces (`nav.ts`):
  - `moveFocus(rows: SeatData[][], from: SeatData, key: 'ArrowLeft' | 'ArrowRight' | 'ArrowUp' | 'ArrowDown' | 'Home' | 'End'): SeatData | null`, đúng thuật toán `move` trong `seat.jsx` (lên/xuống chọn ô có tâm `col + span/2` gần nhất).
  - `firstFocusable(rows): string | undefined`: ghế `mine` đầu tiên, nếu không có thì ghế `available` đầu tiên, nếu không có thì ghế đầu tiên.

- [ ] **Step 1: Test đỏ.**
  - `room.spec.ts`:
    - `'Phòng 3 đúng bố cục'`: `ROOMS.p3()` ⇒ `cols === 20`, 12 hàng; `F5.type === 'vip'`, `F4.type === 'standard'`; hàng `L` toàn `couple`, `span 2`; ghế 5 hàng A có `col === 5` (sau lối đi đầu).
    - `'sampleState §12'`: `sampleState(ROOMS.p3())` ⇒ `F7`, `F8` là `mine`; đúng 6 ghế `held`; đúng 2 ghế `blocked`.
    - `'nhãn đọc'`:
      - `seatAriaLabel({…F5 vip available}, 95000, 'customer') === 'Ghế F5, VIP, 95.000 đồng, còn trống'`.
      - Thu ngân, `held` + `counter` ⇒ kết thúc bằng `quầy khác đang giữ`.
    - `'roomFromSnapshot'`: 2 hàng `['A','B']`, ghế `{seatId:'u1', label:'A1', type:'VIP', status:'PENDING_PAYMENT', heldBy:'ONLINE', row:0, col:0, span:1}` ⇒ `rows[0].label === 'A'`, ô có `id 'u1'`, `label 'A1'`, `number 1`, `type 'vip'`, `status 'held'`, `heldBy 'online'`.
    - `'trạng thái lạ'`: `toSeatStatus('XYZ') === 'blocked'`.
    - `'mergeState'`: chuỗi `'sold'` và object `{status:'held', heldBy:'counter'}` đều được áp.
  - `nav.spec.ts` trên `ROOMS.p3()`:
    - `ArrowRight` từ `A4` ⇒ `A5` (qua lối đi).
    - `ArrowDown` từ `K10` ⇒ ghế đôi hàng L có tâm gần cột của K10 nhất.
    - `ArrowUp` từ hàng A ⇒ `null`.
    - `Home` từ `F9` ⇒ `F1`; `End` ⇒ `F18`.
    - `firstFocusable` khi có `mine` ⇒ ghế `mine`.
- [ ] **Step 2:** `npx ng test seat-map --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết 3 file. Export qua `public-api.ts`. Thêm `seat-map`, `realtime` vào script `test` (realtime chưa có spec thì thêm ở Task 7).
- [ ] **Step 4:** PASS. **Step 5:** Commit `seat-map: mô hình phòng, dữ liệu mẫu, ánh xạ snapshot, điều hướng phím`.

### Task 2: Seat và SeatLegend

**Files:** Create `projects/seat-map/src/lib/seat.ts`, `seat-legend.ts`, `seat.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Consumes: `model.ts`, `seatAriaLabel`, `IconDirective`, `formatVND` (`@cinema/ui`).
- Produces:
  - `SeatComponent`, selector `button[cbSeat]`. Input: `seat: SeatData` (bắt buộc), `price?`, `size: 'sm' | 'md' | 'lg' = 'md'`, `mode: SeatMapMode = 'customer'`, `flash = false`, `shake = false`, `selected = false`, `label?`.
    - Host: `type="button"`, `data-seat`, class (`cb-seat cb-seat--{size}`, loại ghế, trạng thái hoặc `cb-seat--editor` (+`cb-seat--blocked`), `cb-seat--flash`, `cb-seat--shake`, `cb-seat--sel`), `aria-label`, `aria-pressed` (khác editor), `aria-disabled` (ghế không bấm được).
    - Nội dung đúng `Seat` trong `seat.jsx`: số ghế, ✓, đồng hồ / quả địa cầu / cửa hàng, ✕, ★ VIP, `cb-seat__corner` ở cỡ lg. Cỡ icon như bản gốc.
    - Click, keydown, focus nghe trực tiếp trên host (SeatMap gắn).
  - `SeatLegendComponent`, selector `cb-seat-legend`. Input: `prices?: Prices`, `types: SeatType[] = ['standard','vip','couple']`, `states: SeatStatus[] = ['available','mine','held','sold','blocked']`, `mode: 'customer' | 'cashier' = 'customer'`, `stack = false`.
    - Host là `div.cb-legend` (+`cb-legend--stack`), `aria-label="Chú thích ghế"`.
    - Ô mẫu là `button[cbSeat]` `tabindex=-1`. Ô ghế đôi có `style="--seat-gap: 2px"`.
    - Chế độ thu ngân tách `Khách online giữ` / `Quầy khác giữ`.
- [ ] **Step 1: Test đỏ** (`seat.spec.ts`):
  - `'ghế trống VIP'`: class `cb-seat--vip cb-seat--available`, có `svg.cb-seat__vip`, `.cb-seat__num` có chữ `5`, `aria-pressed="false"`, không có `aria-disabled`.
  - `'của tôi'`: cỡ md ⇒ có svg, không có `.cb-seat__num`, `aria-pressed="true"`. Cỡ lg ⇒ có `.cb-seat__num` + `svg.cb-seat__corner`.
  - `'người khác giữ'`: khách ⇒ có `aria-disabled="true"`. Thu ngân + `counter` ⇒ `aria-label` kết thúc bằng `quầy khác đang giữ`.
  - `'đã bán'`: không có số, không có svg.
  - `'trình vẽ'`: ghế hỏng ⇒ class `cb-seat--editor cb-seat--blocked`, không có `aria-pressed`. Ghế bán rồi vẫn hiện số (trình vẽ không quan tâm bán).
  - `'chú thích thu ngân'`: `cb-seat-legend` `mode="cashier"` `[prices]="PRICES"` ⇒ 2 mục `Khách online giữ`, `Quầy khác giữ`; mục Thường có `.cb-legend__price` chữ `75.000\u00a0₫`.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** PASS. **Step 5:** Commit `Seat và SeatLegend: hình trước màu sau, nhãn đọc đủ ý`.

### Task 3: LiveIndicator, HoldTimer, SummaryBar

**Files:** Create `projects/seat-map/src/lib/live-indicator.ts`, `hold-timer.ts`, `summary-bar.ts`, `booking-bits.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Consumes: `IconDirective`, `ButtonComponent`, `formatClock`, `formatVND`.
- Produces:
  - `LiveIndicatorComponent`, selector `cb-live-indicator`, `:host{display:contents}`. Input: `status: Connection = 'live'`, `variant: 'pill' | 'banner' = 'pill'`, `message?`. DOM và chữ theo `LiveIndicator` trong `booking.jsx`; banner khi `live` thì không vẽ gì.
  - `HoldTimerComponent`, selector `cb-hold-timer`, `:host{display:contents}`.
    - Input: `expiresAt?: number` (ms epoch), `seconds?: number`, `warnAt = 120`, `criticalAt = 30`, `label = 'Giữ ghế'`, `size: 'md' | 'lg' = 'md'`, `vibrate = true`. Output `expire`.
    - Mỗi 250 ms tính lại `ceil((expiresAt − Date.now())/1000)`, không âm. Interval dừng khi huỷ.
    - Trạng thái `normal|warning|critical|expired` ⇒ class `cb-timer--{st}`.
    - Lời đọc `aria-live` chỉ đổi khi đổi trạng thái: `Còn 2 phút giữ ghế`, `Còn ${criticalAt} giây giữ ghế`, `Hết thời gian giữ ghế`.
    - Vào `critical` thì `navigator.vibrate?.([120, 80, 120])`.
    - `expire` phát một lần khi vào `expired`.
    - `span[role=timer]` có `aria-label` `Còn {m} phút {s} giây`.
  - `SummaryBarComponent`, selector `cb-summary-bar`, `:host{display:contents}`.
    - Input: `seats: (string | SeatData)[] = []`, `total = 0`, `actionLabel = 'Tiếp tục'`, `actionHref?`, `actionDisabled = false`, `loading = false`, `floating = false`, `emptyText = 'Chưa chọn ghế'`. Output `action`.
    - Đồng hồ chiếu qua `ng-content select="cb-hold-timer"` vào `div.cb-summary__timer` (chỉ vẽ khi có).
    - Chữ ghế dùng `label` của `SeatData`.
    - Nút: `<a cbButton>` khi có `actionHref`, ngược lại `<button cbButton>` `variant=primary size=lg block iconRight=arrow-right`, disabled khi rỗng hoặc `actionDisabled`.
- [ ] **Step 1: Test đỏ** (`booking-bits.spec.ts`, dùng `vi.useFakeTimers()` + `vi.setSystemTime`):
  - `'banner chỉ hiện khi không live'`: `variant="banner"`. `live` ⇒ không có `.cb-live-banner`. `reconnecting` ⇒ có, chữ `Đang kết nối lại… sơ đồ ghế có thể chưa mới nhất`. `offline` ⇒ có class `cb-live-banner--offline`.
  - `'đồng hồ theo expiresAt'`: `expiresAt = now + 600_000` ⇒ `10:00`. Tiến 480 s ⇒ `02:00`, class `cb-timer--warning`, lời đọc `Còn 2 phút giữ ghế`.
  - `'tab treo rồi quay lại'`: `vi.setSystemTime(now + 700_000)` rồi tiến 250 ms ⇒ `00:00`, `cb-timer--expired`, `expire` phát đúng 1 lần dù tiến thêm 5 s.
  - `'summary rỗng'`: chữ `Chưa chọn ghế`, nút `disabled`.
  - `'summary có ghế'`: 2 ghế `F7`, `F8`, `total 190000` ⇒ `2 ghế`, `F7, F8`, `190.000\u00a0₫`. Bấm nút ⇒ `action` phát.
  - `'summary actionHref'`: thẻ `a.cb-btn[href]`.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** PASS. **Step 5:** Commit `LiveIndicator, HoldTimer, SummaryBar`.

### Task 4: SeatMap — lưới, chọn ghế, bàn phím, realtime nhìn thấy được

**Files:** Create `projects/seat-map/src/lib/seat-map.ts`, `seat-map.html`, `seat-map.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Consumes: Task 1–3.
- Produces `SeatMapComponent`, selector `cb-seat-map`.
  - Input: `room: Room` (bắt buộc), `state: SeatStateMap = {}`, `prices: Prices = PRICES`, `mode: SeatMapMode = 'customer'`, `maxSeats = 8`, `connection: Connection = 'live'`, `showLive = true`, `legend = true`, `height?`, `maxHeight = 560`, `minHeight = 320`, `selection?: Set<string>`, `shake?: { id: string; key: unknown }`, `announcement?`, `label?`.
  - Output: `toggle: { seat: SeatData; on: boolean }`, `selectMany: SeatData[]`, `limit: SeatData | undefined`, `blocked: { seat: SeatData; reason: SeatStatus | 'offline' }`, `paint: { row: string; col: number; seatId?: string }[]`.
  - Host là `div.cb-seatmap.cb-seatmap--{mode}` (+`cb-seatmap--offline` khi không live), `style --s: var(--seat-{lg cho thu ngân, md cho chế độ khác})`.
  - DOM theo phần `return` của `SeatMap` trong `seat.jsx`: stage, banner hoặc pill live, viewport, canvas, màn hình SVG + chữ `MÀN HÌNH`, lưới `role=group` có `aria-label`, nhãn hàng 2 bên, ghế `button[cbSeat]`, chú thích, `div.cb-sr[aria-live=polite]`.
  - **Task này chưa có** phóng/kéo/bản đồ thu nhỏ/chọn vùng/ô trống trình vẽ (Task 5–6): `view` cố định `{k:1,x:0,y:0}`.
  - Xử lý bấm ghế đúng `handleSeat`:
    - editor ⇒ `paint`;
    - ghế `mine` ⇒ `toggle(on=false)` (vẫn cho khi mất kết nối);
    - ghế không trống ⇒ `blocked` + lời đọc;
    - mất kết nối ⇒ `blocked('offline')` + lời đọc;
    - đủ `maxSeats` ⇒ `limit` + lời đọc;
    - còn lại ⇒ `toggle(on=true)`.
  - Lời đọc đặt qua signal `say`: xoá rồi đặt lại sau 30 ms.
  - Nhấp sáng: so trạng thái mới với lần trước (bỏ qua ghế liên quan `mine`), gắn `flash` 320 ms. Rung: khi `shake.key` đổi thì rung ghế `shake.id` 380 ms.
  - Bàn phím:
    - Roving tabindex: ghế đang focus `tabindex=0`; ghế đó không còn thì quay về `firstFocusable`.
    - Mũi tên/Home/End gọi `moveFocus` rồi `focus()` ghế đích.
    - Enter/Space để mặc định của `button` (click).
- [ ] **Step 1: Test đỏ** (`seat-map.spec.ts`, host dùng `ROOMS.p1()`):
  - `'vẽ đủ ghế và nhãn hàng'`: 8 hàng × 12, hàng H là 6 ghế đôi ⇒ 90 `button.cb-seat`; 16 `.cb-seatmap__rowlabel`; có chữ `MÀN HÌNH`.
  - `'bấm ghế trống thì toggle on'`: bấm `A1` ⇒ `toggle` `{on:true}` với `seat.id === 'A1'`.
  - `'bấm ghế của mình thì nhả, kể cả mất kết nối'`: `state {A1:'mine'}`, `connection='reconnecting'` ⇒ bấm A1 ⇒ `toggle on:false`.
  - `'mất kết nối chặn ghế mới'`: bấm A2 ⇒ không `toggle`; có `blocked` reason `offline`; có `.cb-live-banner`; host có `cb-seatmap--offline`; sau 30 ms vùng `.cb-sr` có chữ `Đang kết nối lại, tạm thời chưa chọn được ghế mới`.
  - `'giới hạn 8'`: 8 ghế `mine`, bấm ghế thứ 9 ⇒ `limit` phát, không `toggle`.
  - `'ghế đã bán'`: ⇒ `blocked` reason `sold`.
  - `'nhấp sáng khi người khác đổi'`: đổi `state` A3 → `sold` ⇒ A3 có `cb-seat--flash`; sau 320 ms (fake timers) thì mất.
  - `'rung khi 409'`: đặt `shake {id:'A4', key:1}` ⇒ A4 có `cb-seat--shake`.
  - `'một ghế nhận Tab'`: đúng 1 ghế `tabindex="0"` (A1). Đặt `state {A1:'sold'}` sau khi focus A1 ⇒ vẫn đúng 1 ghế `tabindex="0"`.
  - `'mũi tên di chuyển focus'`: focus A1, `keydown ArrowRight` ⇒ `activeElement` là A2.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** PASS. **Step 5:** Commit `SeatMap: lưới ghế, luật chọn, bàn phím, nhấp sáng và rung`.

### Task 5: SeatMap — vừa khung, phóng, kéo, bản đồ thu nhỏ

**Files:** Create `projects/seat-map/src/lib/viewport.ts`, `viewport.spec.ts`; Modify `seat-map.ts`, `seat-map.html`, `seat-map.spec.ts`

**Interfaces:**
- Produces (`viewport.ts`, hàm thuần):
  - `fitScale(vw: number, nat: {w,h}, availH: number, mode: SeatMapMode): number`: `fit0 = min(1, vw/w, availH/h)`. Nếu khác editor, `fit0 < 0.999` và `vw > 240` thì `min(1, (vw−96)/w, availH/h)`, ngược lại `fit0`. `nat.w = 0` ⇒ 1.
  - `clampView(k, x, y, nat, vw, vh): {k,x,y}`: nội dung nhỏ hơn khung thì canh giữa, lớn hơn thì kẹp trong `[v − c, 0]`.
  - `zoomAt(view, k, px, py, fitK, maxK, nat, vw, vh): {k,x,y,fit}`: giữ điểm `(px,py)` đứng yên.
  - `ensureVisible(view, p:{x,y,w,h}, vw, vh, nat): {k,x,y}`: lề 8 px.
- SeatMap thêm:
  - Đo bằng `ResizeObserver` trên viewport (ngắt khi huỷ): `vw = clientWidth`; `nat` = `offsetWidth/Height` của canvas; vị trí từng ghế lưu cho bản đồ thu nhỏ và chọn vùng.
  - `vh = height ?? min(maxHeight, max(minHeight, ceil(nat.h × fitK) || 300))`.
  - Cụm nút `.cb-seatmap__controls` (khi khác editor và `fitK < 0.999`), nút `disabled` như bản gốc.
  - Ctrl + cuộn để phóng quanh con trỏ. Đang phóng thì cuộn thường để di chuyển. Listener `wheel` `{ passive: false }`.
  - Khách đang phóng thì kéo 1 ngón để di chuyển (`cb-seatmap__viewport--pan`). Chụm 2 ngón để phóng.
  - Bỏ click sau khi kéo (`click` capture).
  - Bản đồ thu nhỏ SVG rộng 112 px (`cb-mm--{status}`, khung `cb-mm-view`) chỉ khi đang phóng.
  - Phím mũi tên khi đang phóng thì gọi `ensureVisible`.
- [ ] **Step 1: Test đỏ** (`viewport.spec.ts`):
  - `fitScale(390, {w:600,h:400}, 560, 'customer')` ⇒ `(390−96)/600 = 0.49`.
  - Cùng số liệu với `'editor'` ⇒ `0.65`.
  - `fitScale(1440, {w:600,h:400}, 560, 'customer')` ⇒ `1`.
  - `clampView(1, 50, 0, {w:300,h:200}, 400, 300)` ⇒ `x === 50, y === 50` (canh giữa).
  - `clampView(2, 10, 0, {w:300,h:200}, 400, 300)` ⇒ `x === 0` (kẹp).
  - `zoomAt` giữ điểm: tại `(100,100)` từ `{k:1,x:0,y:0}` lên `k=2` ⇒ `(100 − x)/k` không đổi (= 100).
  - `ensureVisible` đẩy ghế ở `x=900` vào khung `vw=400`.
- [ ] **Step 2:** FAIL. **Step 3:** viết `viewport.ts`, nối vào SeatMap.
  - Trong `seat-map.spec.ts` thêm stub `ResizeObserver` (jsdom không có).
  - Thêm test `'cụm nút phóng ẩn khi vừa khung'`: jsdom đo được 0 ⇒ `fitK = 1` ⇒ không có `.cb-seatmap__controls`.
  - Hành vi phóng thật kiểm ở Task 8 bằng Playwright.
- [ ] **Step 4:** PASS (`ng test seat-map`). **Step 5:** Commit `SeatMap: vừa khung chừa lề nút phóng, phóng/kéo/chụm, bản đồ thu nhỏ`.

### Task 6: SeatMap — kéo chọn vùng (thu ngân) và trình vẽ

**Files:** Create `projects/seat-map/src/lib/band.ts`, `band.spec.ts`; Modify `seat-map.ts`, `seat-map.html`, `seat-map.spec.ts`

**Interfaces:**
- Produces (`band.ts`):
  - `hitIds(pos: Record<string,{x,y,w,h}>, band:{x,y,w,h}, view:{k,x,y}): string[]`: đổi khung chọn về toạ độ canvas, lấy các ô giao nhau.
  - `pickForCounter(hit: SeatData[], mineCount: number, maxSeats: number): { pick: SeatData[]; overLimit: boolean }`: chỉ lấy ghế `available`, tối đa `maxSeats − mineCount`.
  - `paintCells(ids: string[], byId): { row, col, seatId? }[]`: khoá `cell:<row>:<col>` ⇒ ô trống.
- SeatMap thêm:
  - Kéo con trỏ ở chế độ thu ngân/editor vẽ `div.cb-seatmap__band`. Thả ra thì thu ngân `selectMany(pick)` (chỉ khi live), quá giới hạn thì `limit` + lời đọc; editor thì `paint`.
  - Editor vẽ thêm ô trống `button.cb-cell-empty` (`aria-label "Ô trống hàng {r}, cột {c+1}"`, `tabindex -1`, `cb-cell-empty--sel` khi `selection` có `cell:{r}:{c}`) và `cb-seat--sel` cho ghế trong `selection`.
- [ ] **Step 1: Test đỏ.**
  - `band.spec.ts`:
    - `hitIds` với `view {k:2,x:-100,y:0}` lấy đúng ô.
    - `pickForCounter`: 5 ghế, trong đó 1 `sold`, `mineCount 6`, `maxSeats 8` ⇒ `pick.length === 2`, `overLimit === true`.
    - `paintCells(['cell:A:4','A1'])` ⇒ `[{row:'A',col:4},{row:'A',col:0,seatId:'A1'}]`.
  - `seat-map.spec.ts`:
    - `'trình vẽ có ô trống'`: `ROOMS.p3()` `mode=editor` ⇒ có `button.cb-cell-empty` cho cột lối đi; bấm ô trống ⇒ `paint [{row, col}]`.
    - `'selection tô viền'`.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** PASS. **Step 5:** Commit `SeatMap: kéo chọn vùng cho thu ngân, trình vẽ ô trống và vùng chọn`.

### Task 7: Lib realtime — WebSocket sơ đồ ghế

**Files:** Create `projects/realtime/src/lib/seat-socket.ts`, `seat-socket.spec.ts`, `apply.ts`, `apply.spec.ts`; Modify `projects/realtime/src/public-api.ts`

**Interfaces:**
- Produces:
  - `apply.ts`:
    - `type SeatsLive = Record<string, { status: string; heldBy: string | null }>`.
    - `applyDelta(cur: { version: number; seats: SeatsLive }, d: { version: number; changes: { seatId: string; status: string; heldBy: string | null }[] }): { kind: 'applied' | 'stale' | 'gap'; next?: { version: number; seats: SeatsLive } }`:
      - `d.version ≤ cur.version` ⇒ `stale`;
      - `d.version > cur.version + 1` ⇒ `gap`;
      - ngược lại áp lên object **mới**.
  - `seat-socket.ts`:
    - `SEAT_SOCKET_URL = new InjectionToken<string>(…)`. Mặc định `ws(s)://<host>/ws` theo `location`.
    - `WEB_SOCKET_FACTORY = new InjectionToken<(url: string) => WebSocket>(…)`. Mặc định `url => new WebSocket(url)`.
    - `SeatSocket` (`providedIn: 'root'`), một kết nối cho cả app:
      - `watch(showtimeId: string): SeatFeed`.
      - `SeatFeed`: `{ snapshot: Signal<SnapshotMsg | null>; seats: Signal<SeatsLive>; version: Signal<number>; connection: Signal<Connection>; error: Signal<string | null>; resync(): void; close(): void }`.
      - `close()` gửi `unsubscribe`; feed cuối đóng thì đóng socket.
      - `SnapshotMsg` theo Global Constraints.
    - Hành vi:
      - Mở socket ở lần `watch` đầu. `open` ⇒ gửi `subscribe` cho mọi feed.
      - `snapshot` ⇒ thay `seats` + `version`, `connection 'live'`.
      - `delta` ⇒ `applyDelta`; `gap` ⇒ gửi lại `subscribe`.
      - Ping 25 s khi mở; đồng bộ lại 30 s (gửi lại `subscribe` mọi feed).
      - `reconnect` từ server hoặc `close` ngoài ý muốn ⇒ mọi feed `reconnecting`, mở lại sau `min(15000, 500·2^n)·(0.5 + Math.random()/2)` ms (`n` tăng mỗi lần thất bại, về 0 khi nhận snapshot).
      - `window` `offline` ⇒ `connection 'offline'`; `online` ⇒ thử nối ngay.
      - `error` có `showtimeId` không rõ ⇒ ghi vào `error` của mọi feed chưa có snapshot.
- [ ] **Step 1: Test đỏ.**
  - `apply.spec.ts`: 3 nhánh `stale` / `gap` / `applied`; khi `applied` thì object cũ không bị sửa.
  - `seat-socket.spec.ts`, dùng `FakeSocket` cung cấp qua `WEB_SOCKET_FACTORY` (ghi lại `send`, có `open()`, `message(obj)`, `serverClose()`) + `vi.useFakeTimers()`, `Math.random` cố định 1:
    - `'mở xong thì subscribe'`: `watch('s1')`, `open()` ⇒ đã gửi `{"type":"subscribe","showtimeId":"s1"}`; `connection()` chưa `live`.
    - `'snapshot rồi delta'`: nhận snapshot `version 5`, ghế `a: AVAILABLE` ⇒ `live`. Delta `version 6` `a: SOLD` ⇒ `seats().a.status === 'SOLD'`.
    - `'delta trùng bị bỏ'`: delta `version 6` lần nữa với `a: AVAILABLE` ⇒ vẫn `SOLD`.
    - `'delta nhảy cóc thì xin snapshot'`: delta `version 9` ⇒ gửi lại `subscribe s1`, `seats` không đổi.
    - `'ping và đồng bộ định kỳ'`: tiến 25 000 ms ⇒ có `{"type":"ping"}`; tiến tới 30 000 ms ⇒ thêm 1 `subscribe s1`.
    - `'server bảo reconnect'`: nhận `{"type":"reconnect"}` rồi `serverClose()` ⇒ `reconnecting`; tiến 500 ms ⇒ factory được gọi lần 2; `open()` ⇒ gửi lại `subscribe s1`.
    - `'giãn cách tăng dần'`: đóng 3 lần liên tiếp không mở được ⇒ lần mở thứ 2, 3, 4 lần lượt sau 500, 1000, 2000 ms.
    - `'close feed'`: `feed.close()` ⇒ gửi `unsubscribe s1`, rồi socket bị đóng.
- [ ] **Step 2:** `npx ng test realtime --watch=false` ⇒ FAIL. **Step 3:** viết; thêm `ng test realtime` vào script `test`. **Step 4:** PASS. **Step 5:** Commit `realtime: SeatSocket theo phiên bản, ping, đồng bộ lại, nối lại giãn cách`.

### Task 8: `/_ds` — Phòng 1/3/5, ba chế độ, kiểm bằng trình duyệt, PROGRESS, PR

**Files:** Create `projects/booking-web/src/app/ds/ds-seats.ts`, `ds-seats.html`; Modify `ds.page.ts`, `ds.page.html`, `ds.page.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: mọi component Task 1–6. **Không** dùng `SeatSocket` (chưa có backend). Giả realtime bằng nút "Người khác giữ 1 ghế" (đổi `state` 1 ghế trống ngẫu nhiên sang `held`) và Tabs `Trực tiếp / Đang kết nối lại / Mất kết nối` (đặt `connection`).
- Produces: component `DsSeats` (selector `app-ds-seats`) nhúng cuối `/_ds`:
  - Tabs chọn Phòng 1/3/5 và chế độ khách/thu ngân/editor.
  - `cb-seat-map` dùng `sampleState`, xử lý `toggle`: thêm/bỏ `mine`; nếu ghế đã bị nút giả lập chiếm thì đặt `shake` và gọi `ToastService.show({tone:'warning', message:'Ghế {label} vừa có người khác chọn'})`.
  - `cb-summary-bar` có `cb-hold-timer` (`expiresAt` = lúc chọn ghế đầu + 10 phút), `limit` ⇒ toast `Bạn chỉ chọn được tối đa 8 ghế mỗi lượt`.
  - Mẫu tĩnh: LiveIndicator 3 trạng thái (pill + banner), HoldTimer ở `seconds` 600/120/30/0.
- [ ] **Step 1: Test đỏ** (`ds.page.spec.ts` thêm): `'có sơ đồ ghế và thanh tóm tắt'` ⇒ có `.cb-seatmap`, `.cb-summary`, `.cb-timer`, `.cb-legend`, `.cb-live`.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** `npx ng test booking-web --watch=false` PASS; `npx ng build booking-web --configuration development` không lỗi.
- [ ] **Step 5: Playwright MCP** (dev server ở nền; ảnh lưu vào scratchpad, không commit; đọc lại ảnh đã thu nhỏ bằng `sips -Z 1100`). Phòng 3, chế độ khách:
  - **390×844:**
    - Sơ đồ vừa khung, cụm nút phóng không đè ghế: các nút `.cb-seatmap__ctl` không giao với ghế nào (so `getBoundingClientRect`).
    - Bấm `Phóng to` ⇒ có `.cb-seatmap__minimap`.
    - Focus ghế bằng Tab rồi `ArrowRight` 10 lần ⇒ ghế focus nằm trong viewport (`ensureVisible`).
    - `Vừa màn hình` ⇒ bản đồ thu nhỏ biến mất.
  - **1440×900:** không có cụm nút phóng (vừa khung tỉ lệ 1).
  - **Đặt cạnh ảnh thiết kế:** `docs/design/screens/booking-web/03-chon-ghe.phone.png`, `03-chon-ghe.desktop.png`, `03-chon-ghe.dang-ket-noi-lai.phone.png`. Chỉ so phần sơ đồ, chú thích và thanh tóm tắt (bố cục, khoảng cách, chữ, màu); khung trang làm ở bước 4. Liệt kê chênh lệch, sửa chênh lệch thuộc component.
  - **Thu ngân (Phòng 3):** kéo chuột qua 4 ghế trống ⇒ 4 ghế thành `mine`. Kéo qua 12 ghế ⇒ chỉ đủ 8, có toast giới hạn.
  - **Tương phản:** đoạn đo của bước 2 thêm selector `.cb-seat__num, .cb-legend__item, .cb-summary__v, .cb-timer` ⇒ không phần tử nào dưới ngưỡng, ở cả 2 theme.
- [ ] **Step 6:** Tích các mục Bước 3 trong `PROGRESS.md`, ghi chênh lệch còn lại so với ảnh và quyết định API khác bản React (output đổi tên: `toggle`, `selectMany`, `limit`, `blocked`, `paint`; ghế có `label` tách `id`).
- [ ] **Step 7:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh. Commit, push, mở PR base `main` (nếu GitHub trả 500 thì báo người dùng mở tay bằng link `pull/new/<nhánh>`), xem CI một lần. Không merge.
