# cinema-fe bước 4a (booking-web màn 1–3) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dựng `@cinema/api-client`, các component duyệt phim của lib `ui`, script `seed-dev`, rồi 3 màn đầu của booking-web (Trang chủ rạp, Chi tiết phim, Chọn ghế) chạy trên backend thật.

**Architecture:**
- `api-client`: service viết tay, trả `Observable`, lỗi đổi thành `ApiError`. Slug rạp đọc từ Host; interceptor gắn `X-Tenant` cho lời gọi công khai.
- booking-web: mỗi màn một component standalone, đổi bố cục ở ≥ 960px theo `flow.css`. Phần tính toán là hàm thuần (`*.model.ts`, `seat-state.ts`) có test. Trạng thái màn bằng signal; tải dữ liệu qua `createLoader` (lần gọi cuối thắng).
- Chọn ghế: bố cục phòng + trạng thái đầu từ REST `seats`, sau đó theo `SeatSocket`. `SeatSelection` xếp hàng các lời gọi giữ ghế, giữ ghế "của tôi", đồng hồ và lỗi 409/410.

**Tech Stack:** Angular 21.2 (zoneless, signals, `HttpClient` + interceptor hàm), Vitest + jsdom + `HttpTestingController`; Node 20 (`fetch`, `node:test`) cho seed; Java 21 + Testcontainers cho bản vá `cinema-be`; Docker Compose; Playwright MCP.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.5, §5.7, §5.8, §5.9, §5.10. Nguồn giao diện (trong `cinema-fe/docs/design/`):
- `screens/SCREENS.md` dòng 1–3; `screens/source/d2-Home*.dc.html`, `d2-Movie*.dc.html`, `B-phone*.dc.html`, `B-desktop.dc.html`, `flow.css`, `dir-b.css`.
- `INTERACTIONS.md` §1–3; `reference/react/browse.jsx`, `util.js`; `components/{DateChip,ShowtimeChip,Poster,CinemaLogo,MovieCard}.md`.
- Dữ liệu mẫu: brief §12 (`reference/specs/2026-12-07-cinema-booking-ui-ux-brief.md`).

## So màn với API (§5.10)

Đã so 20/12 với code `cinema-be` (main `ff2c04e`).

| Màn | Hiển thị | Nguồn (endpoint → trường) | Kết quả |
|---|---|---|---|
| 1 | Tên, logo, màu rạp | `GET /core/public/tenant` → `PublicCatalogController.TenantInfo.name, logoUrl, brandColor` | OK |
| 1 | Ô chọn cụm | `GET /core/public/cinemas` → `CinemaView.id, name, address` | OK |
| 1 | Tabs Đang chiếu / Sắp chiếu + số | `GET /core/public/movies` → `MovieView.status` (`NOW_SHOWING`/`COMING_SOON`, đã bỏ `STOPPED`) | OK |
| 1 | Thẻ phim: tên, tuổi, thời lượng, thể loại, poster | `MovieView.title, ageRating, durationMinutes, genres[0], posterUrl` | OK. API không có `hue/art`: poster thiếu ảnh vẽ theo băm tên ⇒ màu khác ảnh mẫu (chấp nhận) |
| 1 | Nhãn "Khởi chiếu 19/12" | `MovieView.releaseDate` | OK |
| 1 | Giờ chiếu nhóm theo định dạng | `GET /core/public/showtimes?cinemaId&date` → `ShowtimeView.movieId, startsAt, format, language, salesCloseAt` (chỉ suất `ON_SALE`) | OK. "Ngừng bán" suy từ `salesCloseAt ≤ now` |
| 1 | "còn X ghế / Sắp hết / Hết vé" | `GET /booking/showtimes/availability?ids=` → `Availability.available, total` | OK |
| 1 | Ngày không có suất | danh sách rỗng | OK. Chip ngày **không** khóa trước (phải gọi 7 lần) |
| 2 | Đầu trang phim, mô tả, Đạo diễn, Diễn viên, Thể loại, Ngôn ngữ, "Đang chiếu · Khởi chiếu 05/12/2026" | `GET /core/public/movies/{id}` → `description, director, castNames, genres, language, status, releaseDate` | OK |
| 2 | Định dạng "2D, 3D" | không có ở `MovieView` ⇒ suy từ `ShowtimeView.format` của ngày đang xem | OK (suy ra) |
| 2 | Lịch theo cụm × ngày | `/public/cinemas` + `/public/showtimes?cinemaId&date&movieId` mỗi cụm + `availability` | OK |
| 3 | Poster, tên, tuổi, "128 phút · 2D Phụ đề", cụm, phòng, ngày | `GET /core/public/showtimes/{id}` → `ShowtimeDetail.movie, cinemaName, roomName, startsAt, format, language, prices` | OK |
| 3 | Chip đổi suất trong ngày | `/public/showtimes?cinemaId&date&movieId` + `availability` | OK |
| 3 | Sơ đồ ghế, giá từng ghế, suất ngừng bán | `GET /booking/showtimes/{id}/seats` → `SeatMapSnapshot` (`salesStatus`, `seats[].price`) + WebSocket `snapshot/delta` | OK |
| 3 | Đồng hồ, ghế của tôi, 409, hết hạn | `POST/GET/DELETE /booking/holds…` → `HoldResult.holdId, holdToken, expiresAt, seatIds, status`; lỗi `ApiError.code` (`SEAT_UNAVAILABLE` + `details.seatIds`, `HOLD_EXPIRED` 410, `MAX_SEATS_EXCEEDED` 422 + `details.max`, `SALES_CLOSED`, `RATE_LIMITED`) | OK |
| 3 | "tối đa 8 ghế mỗi lượt" + `maxSeats` của SeatMap | `max_seats_per_hold` chỉ có ở `SettingsView` (chủ rạp) và `TenantView` (nền tảng) | **Thiếu nhỏ** ⇒ Task 1: thêm `maxSeatsPerHold` vào `TenantInfo` công khai, PR riêng ở `cinema-be`, merge trước PR FE. FE vẫn chạy khi thiếu trường (mặc định 8) |

Không có chỗ thiếu lớn. Cờ "tạm ngưng bán online" và màn 10 thuộc bước 4c.

## Global Constraints

- Repo `~/Workspace/cinema-booking/cinema-fe`, nhánh `feat/buoc-4a-booking-web`: `git fetch origin && git switch -c feat/buoc-4a-booking-web --no-track origin/main`. Dùng `npx ng` (không dùng `ng` toàn cục).
- Bản vá backend: repo `cinema-be`, nhánh riêng `feat/public-tenant-max-seats` (cũng `--no-track origin/main`), PR riêng, merge trước. PR FE ghi "Phụ thuộc DungTran1504/cinema-be#<số>". `cinema-be` có file chưa theo dõi (`docs/design-handoff*`, `docs/experiments/raw/*`): để nguyên, chỉ `git add` đúng file.
- Git: commit tiếng Việt, kết thúc bằng `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, mô tả kết thúc bằng `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Xem CI một lần. **Chỉ merge khi người dùng nói "duyệt"/"merge".**
- Comment code tiếng Việt, ít, ngắn. TDD: test đỏ trước. Unit test không cần backend (`HttpTestingController`, socket giả).
- Màu, chữ, khoảng cách: chỉ token (`var(--…)`). Px trong `.dc.html` khớp `--space-*` thì dùng token; kích thước bố cục khác (cao 196px, rộng 440px, 40px…) chép nguyên. `flow.css`, `dir-b.css` chép nguyên văn (spec §5.3 xếp chúng là CSS bố cục màn).
- Giữ DOM, class `cb-*`, `fl-*`, `dirB*` và chữ của bản React / `.dc.html`. Xưng "bạn"; tiền `75.000 ₫`; giờ `19:30`; ngày `T7 · 12/12`.
- Chép đúng từng ký tự các chuỗi:
  - Toast: `Ghế ${label} vừa có người khác chọn` (warning), `Đã cập nhật sơ đồ ghế` (success), `Bạn chỉ chọn được tối đa ${max} ghế mỗi lượt` (warning).
  - Hộp thoại hết giờ: tiêu đề `Hết thời gian giữ ghế`, mô tả `Ghế bạn chọn đã được nhả. Bạn chọn lại ghế nhé.`, nút `Chọn lại`.
  - Trang chủ: `Tra cứu vé`, `Cụm rạp`, `Chọn ngày chiếu`, `Danh sách phim`, `Đang chiếu`, `Sắp chiếu`, `Đang tải lịch chiếu`; trống: `Chưa có suất chiếu cho ${full}` / `Rạp chưa mở bán lịch chiếu ngày này. Bạn xem ngày khác nhé — lịch thường có trước 3 ngày.` / nút `Xem ${full}`; Sắp chiếu rỗng: `Chưa có phim sắp chiếu`; nhãn `Khởi chiếu ${dd/mm}`.
  - Chi tiết phim: `Về trang chủ rạp`, `Lịch chiếu`, `Đạo diễn`, `Diễn viên`, `Thể loại`, `Ngôn ngữ`, `Định dạng`, `Đang chiếu · Khởi chiếu ${dd/mm/yyyy}` (`Sắp chiếu · …`); không thấy phim: `Không tìm thấy phim` / `Phim này không còn trên trang bán vé. Bạn xem các phim khác nhé.`
  - Chọn ghế: `Quay lại chọn suất` (điện thoại), `Đổi phim` (máy tính), `Đổi suất trong ngày`, `Chọn ghế`, `Chạm vào ghế để giữ · tối đa ${max} ghế mỗi lượt`, `Tiếp tục`; không thấy suất: `Không tìm thấy suất chiếu` / `Suất này không còn trên trang bán vé. Bạn chọn suất khác nhé.`; ngừng bán (theo `d2-Special` kind `stopped`): `Suất này đã ngừng bán vé online` / `Suất ${time} · ${title} đã đóng bán trên trang này. Bạn chọn suất khác, hoặc hỏi quầy của rạp nếu còn ghế.` / nút `Xem suất khác`.
  - Lỗi chung lấy từ `ERROR_KINDS` của lib ui: mạng `Mất kết nối mạng. Kiểm tra Wi-Fi hoặc dữ liệu di động rồi thử lại.`, khác `Có lỗi xảy ra phía chúng tôi. Bạn thử lại sau ít phút nhé.`
- Route: `/` (`?cum=&ngay=YYYY-MM-DD`), `/phim/:id` (`?ngay=`), `/suat/:id/chon-ghe`. Chỗ giữ cho bước sau (trang tạm): `/suat/:id/thanh-toan` (4b), `/tra-cuu` (4c), `/khong-tim-thay-rap`, `/rap-tam-ngung` (màn 10, 4c).
- Docker: **hỏi người dùng trước khi mở Docker Desktop** (Task 1 Step 1). Sau khi mở, kiểm `df -h /`: dưới 20 GB trống thì dừng và báo người dùng, không tự dọn cache/image của người dùng. Không đụng container công việc (mongo, mysql, rabbitmq, redis). Chỉ dừng/khởi động container của Compose `cinema-be`.
- Mật khẩu dev chỉ nằm trong `scripts/seed-dev.example.env`; không in ra chat, log tóm tắt hay mô tả PR.
- Không để ngữ cảnh bị nén: sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md` mục 5 (dòng "Bước 4a: [x] T1 …", số PR, id suất mẫu). Gần 85% ngữ cảnh thì dừng và báo người dùng.
- Playwright MCP ghi file vào `cdp-frontend/.playwright-mcp/`: **không xoá thư mục đó**. Ảnh chụp lưu vào scratchpad, không commit; đọc ảnh đã thu bằng `sips -Z 1100`.
- Page spec chỉ giả `Date` (`vi.useFakeTimers({ toFake: ['Date'] })`) để không chặn lịch đổi giao diện của Angular; spec hàm thuần/service được giả hết timer.

## Review Focus

1. **Bấm nhanh 2–3 ghế khi lượt giữ đầu chưa trả về:** chỉ tạo đúng một lượt giữ; ghế sau được thêm vào lượt đó; không có lượt giữ mồ côi. Pin ở Task 9.
2. **Tải lại trang hoặc quay lại từ màn 4 khi đang giữ ghế:** ghế vẫn là "của tôi", đồng hồ chạy tiếp theo `expiresAt` của server (không về 10:00). Lượt giữ đã hết hạn hoặc không còn thì xoá êm. Pin ở Task 9.
3. **Đổi ngày/cụm liên tục khi mạng chậm:** phản hồi cũ về sau không ghi đè danh sách đang xem. Pin ở Task 6 (`createLoader`) và Task 7.
4. **Quanh nửa đêm giờ Việt Nam, máy ở múi giờ khác:** ngày gửi API theo giờ VN; suất 00:15 thuộc ngày sau; "Hôm nay" đổi khi qua 0:00 mà không tải lại trang. Pin ở Task 2 (và sửa `test:tz` để chạy mọi project dưới TZ khác).
5. **Tên miền lạ** (`localhost` trần, IP, `admin.localhost`, slug 2 ký tự, `a.b.localhost`): không gửi `X-Tenant`; trang rạp hiện "Không tìm thấy rạp"; `/_ds` vẫn mở được. Pin ở Task 4 và Task 6.

---

### Task 1: cinema-be — `maxSeatsPerHold` trong thông tin rạp công khai

**Files:** Modify `cinema-be/core-api/src/main/java/com/cinema/core/publicapi/PublicCatalogController.java` (record `TenantInfo`, hàm `tenant()`); Test `cinema-be/core-api/src/test/java/com/cinema/core/PublicCatalogApiTest.java`

**Interfaces:**
- Produces: `GET /api/v1/core/public/tenant` → `{ name, slug, logoUrl, brandColor, maxSeatsPerHold }` (`int`, mặc định 8, lấy từ cột `tenant.max_seats_per_hold`). Task 4 dùng làm `TenantInfo.maxSeatsPerHold?`.

- [ ] **Step 1: Hỏi người dùng** có cho mở Docker Desktop không (cần cho Testcontainers ở task này và Compose ở Task 5). Chờ trả lời "đồng ý". Không đồng ý thì làm Task 2–4, 6–9 (chỉ unit test), bỏ qua phần chạy thật, rồi báo người dùng. Mở xong: `df -h /` theo Global Constraints. Cụm k3d `cinema` tự chạy theo Docker và máy chậm thì hỏi trước khi `k3d cluster stop cinema`.
- [ ] **Step 2:** `cd ~/Workspace/cinema-booking/cinema-be && git fetch origin && git switch -c feat/public-tenant-max-seats --no-track origin/main`.
- [ ] **Step 3: Test đỏ** — thêm vào `PublicCatalogApiTest`:

```java
@Test
void tenantInfoHasMaxSeatsPerHold() {
    assertThat(pub("/tenant").body().path("maxSeatsPerHold").asInt()).isEqualTo(8);
    http.put("/api/v1/core/admin/settings", Map.of("holdMinutes", 10, "maxSeatsPerHold", 6),
            com.cinema.testsupport.TestHttp.bearer(tenant.ownerToken()));
    assertThat(pub("/tenant").body().path("maxSeatsPerHold").asInt()).isEqualTo(6);
}
```

- [ ] **Step 4:** `export JAVA_HOME=$(/usr/libexec/java_home -v 21) && ./mvnw -q -pl core-api -am test -Dtest=PublicCatalogApiTest -Dsurefire.failIfNoSpecifiedTests=false`
  Expected: FAIL `expected: 8 but was: 0`.
- [ ] **Step 5:** Thêm `int maxSeatsPerHold` vào cuối record `TenantInfo`; câu `select` lấy thêm `max_seats_per_hold`.
- [ ] **Step 6:** Lệnh Step 4 ⇒ PASS. Rồi `./mvnw -q -pl core-api -am test` ⇒ xanh.
- [ ] **Step 7:** Commit `core-api: trả maxSeatsPerHold trong thông tin rạp công khai (màn Chọn ghế cần giới hạn ghế mỗi lượt)`. Push, mở PR base `main` (lý do: bảng So màn với API của kế hoạch này; test đã thêm). Xem CI một lần. Không merge. Ghi số PR vào HANDOFF.

### Task 2: ui — ngày giờ VN cho API, pipe an toàn, "Hôm nay" qua nửa đêm, DateStrip

**Files:** Modify `projects/ui/src/lib/format/format.ts`, `format.spec.ts`, `format.pipes.ts`, `format.pipes.spec.ts`, `projects/ui/src/public-api.ts`, `package.json`; Create `projects/ui/src/lib/format/today.ts`, `today.spec.ts`, `projects/ui/src/lib/browse/date-strip.ts`, `date-strip.spec.ts`

**Interfaces:**
- Produces (`format.ts`, đều theo giờ VN UTC+7 như các hàm sẵn có):
  - `startOfVnDay(t: Date | number): Date` — 00:00 giờ VN của ngày chứa `t`.
  - `vnDateKey(d: Date): string` — `'YYYY-MM-DD'`; ngày hỏng ⇒ `''`.
  - `parseVnDateKey(key: string | null | undefined): Date | null` — 00:00 giờ VN; sai dạng hoặc ngày không tồn tại ⇒ `null`.
  - `formatDateKey(key: string | null | undefined, withYear = true): string` — `'2026-12-05'` ⇒ `'05/12/2026'` | `'05/12'`; hỏng ⇒ `''`.
- Produces (`today.ts`): `TodayService` (`providedIn: 'root'`), `readonly today: Signal<Date>` (00:00 giờ VN). Hẹn `setTimeout` tới nửa đêm VN kế tiếp + 1 s rồi hẹn lại; nghe `visibilitychange` (hiện lại thì tính lại); gỡ khi huỷ.
- Produces (`format.pipes.ts`): `DayLabelPipe.transform(date, part = 'full', today?: Date)` truyền `today` vào `formatDayLabel`. `DayLabelPipe`, `TimePipe` nhận ngày hỏng/rỗng ⇒ `''`.
- Produces (`date-strip.ts`): `DateStripComponent`, selector `cb-date-strip`. Host `class="cb-date-strip"`, `role="group"`, `aria-label`.
  - Input: `dates: Date[]` (bắt buộc), `today?: Date` (không có thì dùng `TodayService.today()`), `label = 'Chọn ngày'`. Model: `value: Date | undefined`.
  - Mỗi ngày một `<button type="button" class="cb-date">` với `cb-date__dow` + `cb-date__day`, `aria-pressed` (so bằng `vnDateKey`), `aria-label` = `dow + ', '` (chỉ khi `Hôm nay`/`Ngày mai`) + `full`. DOM theo `DateChip`/`DateStrip` trong `browse.jsx`.
- `package.json`: `"test:tz": "TZ=America/Los_Angeles npm test"` (bản cũ chỉ đặt TZ cho lệnh đầu).

- [ ] **Step 0:** Tạo nhánh FE theo Global Constraints.
- [ ] **Step 1: Test đỏ.**
  - `format.spec.ts`:
    - `'vnDateKey theo giờ VN'`: `2026-12-12T17:30:00Z` ⇒ `'2026-12-13'`; `2026-12-12T16:59:59Z` ⇒ `'2026-12-12'`; `new Date(NaN)` ⇒ `''`.
    - `'parseVnDateKey'`: `'2026-12-13'` ⇒ `toISOString() === '2026-12-12T17:00:00.000Z'`; `'2026-02-30'`, `'13-12-2026'`, `''`, `null` ⇒ `null`.
    - `'formatDateKey'`: `'2026-12-05'` ⇒ `'05/12/2026'`; `withYear=false` ⇒ `'05/12'`; `'x'` ⇒ `''`.
    - `'startOfVnDay'`: `2026-12-12T20:00:00Z` ⇒ `'2026-12-12T17:00:00.000Z'`.
  - `format.pipes.spec.ts`:
    - `'ngày rỗng/hỏng không ra NaN'`: `dayLabel('')`, `dayLabel('abc')`, `time('')`, `time(NaN)` ⇒ `''`.
    - `'dayLabel nhận today'`: `transform('2026-12-12T17:30:00Z', 'dow', new Date('2026-12-12T17:00:00Z')) === 'Hôm nay'`.
  - `today.spec.ts` (`vi.useFakeTimers()`):
    - `'qua nửa đêm VN thì đổi ngày'`: `setSystemTime('2026-12-12T16:59:00Z')` ⇒ `today()` là `2026-12-11T17:00:00Z`; tiến 61 000 ms ⇒ `2026-12-12T17:00:00Z`.
    - `'tab hiện lại thì tính lại'`: `setSystemTime` +2 ngày, không tiến timer, phát `visibilitychange` ⇒ `today()` đổi.
  - `date-strip.spec.ts` (host test, `dates = nextDays(7, today)`, `today = 12/12/2026` — Thứ 7):
    - `'7 chip, Hôm nay / Ngày mai'`: 7 `button.cb-date`; chip 1 `.cb-date__dow` là `Hôm nay`, chip 2 `Ngày mai`, chip 3 `T2`; chip 1 `aria-label === 'Hôm nay, T7 · 12/12'`; host `role="group"`.
    - `'chọn ngày'`: bấm chip 3 ⇒ `value` là ngày 14/12; chỉ chip 3 có `aria-pressed="true"`, kể cả khi `value` là một `Date` khác instance cùng ngày.
    - `'đổi today thì nhãn đổi'`: đặt input `today` sang 13/12 ⇒ chip 1 không còn `Hôm nay`.
- [ ] **Step 2:** `npx ng test ui --watch=false` ⇒ FAIL (thiếu `vnDateKey`, `TodayService`, `DateStripComponent`).
- [ ] **Step 3:** Viết. Export qua `public-api.ts`. Sửa `test:tz`.
- [ ] **Step 4:** `npx ng test ui --watch=false` ⇒ PASS; `TZ=America/Los_Angeles npx ng test ui --watch=false` ⇒ PASS.
- [ ] **Step 5:** Commit `ui: ngày YYYY-MM-DD giờ VN cho API, pipe không ra NaN, Hôm nay đổi qua nửa đêm, DateStrip; test:tz chạy mọi project`.

### Task 3: ui — ShowtimeChip, Poster, CinemaLogo, MovieCard (+ `/_ds`)

**Files:** Create `projects/ui/src/lib/browse/showtime-chip.ts`, `poster.ts`, `cinema-logo.ts`, `movie-card.ts`, `browse.spec.ts`; Modify `projects/ui/src/lib/rating/age-rating.ts`, `projects/ui/src/public-api.ts`, `projects/booking-web/src/app/ds/ds.page.{ts,html,spec.ts}`

**Interfaces:**
- Consumes: `IconDirective`, `AgeRatingComponent`, `StatusBadgeComponent`, `formatDuration`, `oklchToHex`, `Rating`.
- Produces (`showtime-chip.ts`):
  - `type ShowtimeAvailability = 'available' | 'low' | 'soldout' | 'closed'`.
  - `availabilityOf(o: { status?: ShowtimeAvailability; seatsLeft?: number; capacity?: number }): ShowtimeAvailability` — port nguyên `browse.jsx` (≤ 10 ghế hoặc ≤ 15% ⇒ `low`).
  - `showtimeAriaLabel(o: { time: string; seatsLeft?: number; capacity?: number; status?: ShowtimeAvailability; format?: string }): string` — đúng công thức `label` của bản React.
  - `ShowtimeChipComponent`, selector `a[cbShowtime], button[cbShowtime]` (tắt luật selector một dòng như Button). Input: `time` (bắt buộc), `seatsLeft?`, `capacity?`, `status?`, `format?`, `selected = false`, `size: 'md' | 'sm' = 'md'`.
    - Host: class `cb-showtime cb-showtime--{st}` (+`cb-showtime--sm`), `aria-label`. Trên `button`: `type="button"`, `disabled` khi `soldout|closed`, `aria-pressed`. Trên `a`: `aria-current="true"` khi `selected`.
    - Nội dung: `span.cb-showtime__time` + `span.cb-showtime__meta` (icon `triangle-alert` cỡ 13, nét 2.25 khi `low`).
    - Quy ước cho trang: suất hết vé/ngừng bán luôn là `button`.
- Produces (`poster.ts`):
  - `hashStr(s: string): number`, `rng(seed: number): () => number` (port `util.js`).
  - `posterArt(seed: string, hue: number, variant?: number): { bg: string; shapes: PosterShape[] }`, với `PosterShape = { kind: 'circle' | 'rect' | 'path'; attrs: Record<string, string | number> }`. Port 4 biến thể của `PosterArt`; vẽ bằng `@for` + `@switch` trong SVG `viewBox="0 0 200 300"` `preserveAspectRatio="xMidYMid slice"`.
  - `PosterComponent`, selector `cb-poster`. Host `class="cb-poster"`, `role="img"`, `aria-label="Poster {title}"`. Input: `src?`, `title = ''`, `hue?` (mặc định `hashStr(title) % 360`), `art?`. Có `src` ⇒ `<img alt="">`.
- Produces (`cinema-logo.ts`): `initials(name: string): string` (port); `CinemaLogoComponent`, selector `cb-cinema-logo`, host `span.cb-logo` (+`cb-logo--sm`). Input `name` (bắt buộc), `src?`, `sub?`, `size: 'md' | 'sm' = 'md'`.
- Produces (`movie-card.ts`):
  - `interface ShowtimeChipData { id?: string; time: string; seatsLeft?: number; capacity?: number; status?: ShowtimeAvailability; href?: string }`.
  - `interface ShowtimeGroup { label: string; times: ShowtimeChipData[] }`.
  - `MovieCardComponent`, selector `cb-movie-card`, host `class="cb-movie"` `role="article"`. Input: `title` (bắt buộc), `rating?: Rating`, `genre?`, `duration?`, `durationStyle: 'short' | 'long' = 'short'`, `poster?`, `hue?`, `art?`, `href?`, `showtimes: ShowtimeGroup[] = []`, `selectedTime?`.
  - DOM theo `MovieCard` (`layout="row"`) của `browse.jsx`. Nhãn ngày chiếu chiếu qua `<ng-content select="cb-status-badge">` trong `div.cb-movie__badge`, chỉ vẽ khi có (`contentChild`).
  - `href` của tên phim và chip có thể kèm query: đổi bằng `Router.parseUrl()` rồi đưa vào `routerLink`.
- Produces (`age-rating.ts`): `toRating(s: string | null | undefined): Rating` — giá trị lạ ⇒ `'P'`.
- Không làm `layout="poster"` và góc tuổi của Poster (màn 1–3 không dùng).

- [ ] **Step 1: Test đỏ** (`browse.spec.ts`, có `provideRouter([])`):
  - `'availabilityOf'`: `{seatsLeft:0}` ⇒ `soldout`; `{seatsLeft:6,capacity:207}` ⇒ `low`; `{seatsLeft:30,capacity:207}` ⇒ `low`; `{seatsLeft:97,capacity:207}` ⇒ `available`; `{status:'closed',seatsLeft:50}` ⇒ `closed`; `{}` ⇒ `available`.
  - `'chip còn ghế'`: `button[cbShowtime]` `time="19:30" [seatsLeft]="97" [capacity]="207" format="2D · Phụ đề"` ⇒ class `cb-showtime--available`; meta `còn 97 ghế`; `aria-label === 'Suất 19:30, 2D · Phụ đề, còn 97 ghế'`; `aria-pressed="false"`.
  - `'chip sắp hết'`: `seatsLeft 6` ⇒ meta có `svg` và chữ `Sắp hết`; `aria-label` kết thúc `sắp hết, còn 6 ghế`.
  - `'chip hết vé'`: `seatsLeft 0` ⇒ `disabled`, meta `Hết vé`. `status="closed"` ⇒ `Ngừng bán`.
  - `'chip là link'`: `a[cbShowtime]` `selected` ⇒ `aria-current="true"`, không có `aria-pressed`; `size="sm"` ⇒ `cb-showtime--sm`.
  - `'poster vẽ theo tên'`: không `src` ⇒ có `svg rect`; `posterArt('Hành Tinh Cuối Cùng', 205, 0)` gọi 2 lần ra cùng kết quả; host `aria-label === 'Poster Hành Tinh Cuối Cùng'`; có `src` ⇒ `img[alt=""]`, không có `svg`.
  - `'logo'`: `initials('Rạp Mây Xanh') === 'MX'`, `initials('Rạp Hải Đăng') === 'HĐ'`, `initials('Galaxy') === 'GA'`; `size="sm"` ⇒ `cb-logo--sm`; có `.cb-logo__mark` chữ `MX`.
  - `'thẻ phim'`: `href="/phim/m1?ngay=2026-12-12"` ⇒ `.cb-movie__title a` có `href="/phim/m1?ngay=2026-12-12"`; meta có `.cb-rating` `T13`, `128 phút`, thể loại; 2 nhóm `.cb-movie__group` có `aria-label` = nhãn nhóm; chip có `href` ⇒ `a.cb-showtime`; chip `seatsLeft 0` có `href` vẫn là `button[disabled]`; chiếu `cb-status-badge` ⇒ có `.cb-movie__badge`, không chiếu ⇒ không có.
  - `'toRating'`: `'T18'` ⇒ `'T18'`; `'X'`, `null` ⇒ `'P'`.
  - `ds.page.spec.ts` thêm `'nhóm duyệt phim'`: có `.cb-date-strip`, `.cb-showtime`, `.cb-poster`, `.cb-logo`, `.cb-movie`.
- [ ] **Step 2:** `npx ng test ui --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết 4 file, export. Thêm mục "Duyệt phim" vào `/_ds`: DateStrip 7 ngày, chip đủ 4 trạng thái + cỡ `sm`, Poster 4 biến thể, CinemaLogo 2 cỡ, MovieCard dữ liệu `d2-Home` (Hành Tinh Cuối Cùng, 2 nhóm giờ) và một thẻ "Khởi chiếu 19/12".
- [ ] **Step 4:** `npx ng test ui --watch=false && npx ng test booking-web --watch=false` ⇒ PASS.
- [ ] **Step 5:** Commit `ui: ShowtimeChip, Poster, CinemaLogo, MovieCard và mục Duyệt phim trên /_ds`.

### Task 4: api-client — model, lỗi, tenant, CatalogApi, BookingApi

**Files:** Create `projects/api-client/src/lib/models.ts`, `errors.ts`, `errors.spec.ts`, `tenant.ts`, `tenant.spec.ts`, `catalog.api.ts`, `booking.api.ts`, `api.spec.ts`; Modify `projects/api-client/src/public-api.ts`, `package.json` (script `test` thêm `ng test api-client --watch=false`)

**Interfaces:**
- Produces (`models.ts`, theo record Java đã dẫn ở bảng trên; UUID và Instant là `string`):
  - `TenantInfo { name: string; slug: string; logoUrl: string | null; brandColor: string | null; maxSeatsPerHold?: number }`.
  - `CinemaView { id; name; address: string | null; openingHours: string | null }`.
  - `type MovieStatus = 'NOW_SHOWING' | 'COMING_SOON' | 'STOPPED'`; `MovieView { id; title; durationMinutes: number; ageRating: string; genres: string[]; language; description; director; castNames; posterUrl; releaseDate (đều string | null); status: MovieStatus }`.
  - `ShowtimeView { id; cinemaId; roomId; roomName; movieId; movieTitle; startsAt; endsAt; salesCloseAt; format: string; language: string; status: string; prices: Record<string, number> }`.
  - `ShowtimeDetail { id; movie: MovieView; cinemaId; cinemaName; roomName; startsAt; endsAt; salesCloseAt; format; language; status; prices: Record<string, number> }`.
  - `SeatStateDto { seatId; label; type: string; price: number; status: string; heldBy: string | null; row: number; col: number; span: number }`; `SeatMapSnapshot { showtimeId; version: number; salesStatus: string; salesCloseAt: string | null; startsAt; movieTitle; cinemaName; roomName; rows: number; cols: number; rowLabels: string[]; seats: SeatStateDto[] }` (hợp kiểu với `SnapshotSeatsLike` của seat-map).
  - `Availability { showtimeId: string; available: number; total: number }`.
  - `HoldResult { holdId: string; holdToken: string | null; expiresAt: string; seatIds: string[]; status: string }`.
- Produces (`errors.ts`):
  - `class ApiError extends Error { status: number; code: string; details: Record<string, unknown> }`.
  - `toApiError(e: unknown): ApiError`: body `{code, message, details}` ⇒ giữ nguyên; `status 0` ⇒ `code 'NETWORK'` + chuỗi lỗi mạng; body không phải JSON ⇒ `code 'HTTP_<status>'` + chuỗi lỗi chung; không phải `HttpErrorResponse` ⇒ `code 'UNKNOWN'`.
  - Toán tử `mapApiError<T>(): OperatorFunction<T, T>`.
- Produces (`tenant.ts`):
  - `slugFromHost(hostname: string): string | null`. Hạ chữ thường. `<slug>.localhost` (đúng 2 nhãn) hoặc host ≥ 3 nhãn ⇒ nhãn đầu. Còn lại ⇒ `null`: `localhost` trần, IP, `a.b.localhost`, slug sai `^[a-z0-9][a-z0-9-]{1,30}[a-z0-9]$`, tên dành riêng `admin, platform, pay, api, ws, www, grafana, mail`.
  - `TENANT_SLUG = new InjectionToken<string | null>(…)`, mặc định `slugFromHost(location.hostname)`.
  - `tenantInterceptor: HttpInterceptorFn`: gắn `X-Tenant: <slug>` khi URL bắt đầu `/api/v1/`, có slug, request chưa có `Authorization` và chưa có `X-Tenant`.
- Produces (`catalog.api.ts`, `CatalogApi`, `providedIn: 'root'`, gốc `/api/v1/core/public`):
  - `tenant(): Observable<TenantInfo>`, `cinemas(): Observable<CinemaView[]>`, `movies(status?: MovieStatus): Observable<MovieView[]>`, `movie(id: string): Observable<MovieView>`.
  - `showtimes(q: { cinemaId: string; date: string; movieId?: string }): Observable<ShowtimeView[]>` (`date` = `vnDateKey`), `showtime(id: string): Observable<ShowtimeDetail>`.
- Produces (`booking.api.ts`, `BookingApi`, gốc `/api/v1/booking`):
  - `seats(showtimeId): Observable<SeatMapSnapshot>`; `availability(ids: string[]): Observable<Availability[]>` (`ids=a,b`; rỗng ⇒ `of([])`, không gọi).
  - `createHold(showtimeId, seatIds): Observable<HoldResult>` (`POST /holds`).
  - `addSeats(holdId, token, seatIds)` (`POST /holds/{id}/seats`), `removeSeat(holdId, token, seatId)` (`DELETE /holds/{id}/seats/{seatId}`), `releaseHold(holdId, token): Observable<void>` (`DELETE /holds/{id}`), `getHold(holdId, token)` (`GET /holds/{id}`). Bốn hàm này gửi `X-Hold-Token: <token>`.
  - Mọi hàm của 2 service đi qua `mapApiError()`.

- [ ] **Step 1: Test đỏ** (`provideHttpClient(withInterceptors([tenantInterceptor])), provideHttpClientTesting()`, `{provide: TENANT_SLUG, useValue: 'may-xanh'}`):
  - `tenant.spec.ts`:
    - `'slugFromHost'` bảng: `may-xanh.localhost` ⇒ `may-xanh`; `MAY-XANH.localhost` ⇒ `may-xanh`; `hai-dang.cinema.example.com` ⇒ `hai-dang`; `localhost`, `127.0.0.1`, `a.b.localhost`, `admin.localhost`, `ab.localhost`, `-x-.localhost` ⇒ `null`.
    - `'gắn X-Tenant cho lời gọi công khai'`: GET `/api/v1/core/public/cinemas` ⇒ header `X-Tenant: may-xanh`.
    - `'không gắn khi có Authorization'`, `'không gắn khi slug null'`, `'không gắn ngoài /api/v1/'`.
  - `errors.spec.ts`: 409 body `{code:'SEAT_UNAVAILABLE', message:'Ghế vừa có người khác chọn', details:{seatIds:['s1']}}` ⇒ `status 409`, `code`, `details.seatIds`; `status 0` ⇒ `NETWORK` + chuỗi lỗi mạng; 502 body HTML ⇒ `HTTP_502` + chuỗi lỗi chung; `new Error('x')` ⇒ `UNKNOWN`.
  - `api.spec.ts`:
    - `'showtimes chỉ gửi tham số có giá trị'`: không `movieId` ⇒ params chỉ có `cinemaId`, `date`.
    - `'lỗi rạp thành ApiError'`: `cinemas()` nhận 404 `{code:'TENANT_NOT_FOUND'}` ⇒ lỗi là `ApiError` với `code 'TENANT_NOT_FOUND'`.
    - `'availability rỗng không gọi'`: `expectNone`; `['a','b']` ⇒ URL có `ids=a,b`.
    - `'giữ ghế'`: `createHold('s1',['x'])` ⇒ POST body `{showtimeId:'s1', seatIds:['x']}`; `addSeats('h1','t1',['y'])` ⇒ header `X-Hold-Token: t1`; `releaseHold` ⇒ `DELETE /api/v1/booking/holds/h1`.
- [ ] **Step 2:** `npx ng test api-client --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết, export qua `public-api.ts`, thêm `ng test api-client` vào script `test`.
- [ ] **Step 4:** `npx ng test api-client --watch=false && npx ng test booking-web --watch=false` ⇒ PASS.
- [ ] **Step 5:** Commit `api-client: model theo DTO backend, ApiError, slug rạp từ Host + X-Tenant, CatalogApi, BookingApi`.

### Task 5: `scripts/seed-dev.sh` + chạy backend local

**Files:** Create `scripts/seed-dev.sh`, `scripts/seed-dev.mjs`, `scripts/seed-data.mjs`, `scripts/seed-data.test.mjs`, `scripts/seed-dev.example.env`; Modify `package.json`, `.gitignore`, `CLAUDE.md`

**Interfaces:**
- Consumes (API thật, như `cinema-be/scripts/smoke.sh`):
  - `POST /api/v1/core/auth/login {email,password}` → `accessToken`.
  - `GET|POST /api/v1/core/platform/tenants` (`CreateTenantRequest {name, slug, ownerEmail, ownerName, ownerPassword, brandColor}`).
  - `GET|POST /api/v1/core/admin/cinemas {name, address}`; `GET|POST /api/v1/core/admin/cinemas/{id}/rooms {name, layout: {rows, cols, rowLabels, seats:[{row,col,span,type,label,broken}]}}`; `PUT /api/v1/core/admin/cinemas/{id}/prices {NORMAL,VIP,COUPLE}`.
  - `GET|POST /api/v1/core/admin/movies` (`MovieRequest`); `GET /api/v1/core/admin/showtimes?cinemaId&date`; `POST /api/v1/core/admin/showtimes {roomId, movieId, startsAt, format, language}`; `POST /api/v1/core/admin/showtimes/open {ids}` → `[{id, ok, code}]`.
  - `GET|POST /api/v1/core/admin/staff {email, name, password, roles, cinemaIds}`.
  - Bán mẫu tại quầy (Bearer thu ngân): đổi nhãn ghế → `seatId` qua `GET /api/v1/booking/showtimes/{id}/seats` (header `X-Tenant`), rồi `POST /api/v1/booking/holds {showtimeId, seatIds}` và `POST /api/v1/booking/counter/orders {holdId, paymentMethod:'CASH'}`.
- Produces (`seed-data.mjs`, hàm thuần, ESM):
  - `TENANTS`: `Rạp Mây Xanh` (`may-xanh`, `#2f80ed`; cụm `Mây Xanh Quận 1` — `Quận 1, TP Hồ Chí Minh` — Phòng 1/3/5; `Mây Xanh Thủ Đức` — `TP Thủ Đức, TP Hồ Chí Minh` — Phòng 1/3), `Rạp Hải Đăng` (`hai-dang`, `#f2542d`; cụm `Hải Đăng Nha Trang` — `TP Nha Trang, Khánh Hòa` — Phòng 1/3).
  - `ROOM_SPECS`: `p1`, `p3`, `p5` giống hệt `ROOMS` trong `projects/seat-map/src/lib/room.ts`. `p3` thêm 2 ghế hỏng `B1`, `J18`.
  - `MOVIES`: 5 phim brief §12. `Hành Tinh Cuối Cùng` lấy mô tả, đạo diễn, diễn viên, ngôn ngữ, khởi chiếu `2026-12-05` từ `d2-Movie.dc.html`, `genres ['Khoa học viễn tưởng', 'phiêu lưu']`. `Mùa Hè Ở Phố Cũ` có `genres ['Tâm lý, gia đình']`. `Cuộc Đua Cuối Năm` là `COMING_SOON`, khởi chiếu = ngày chạy + 7. Còn lại `NOW_SHOWING`.
  - `roomLayout(spec): { rows, cols, rowLabels, seats }` — cùng thuật toán `makeRoom`, kiểu `NORMAL|VIP|COUPLE`.
  - `vnDateKeys(n: number, now: Date): string[]`, `isMonday(key: string): boolean`.
  - `daySchedule(roomName: string, movies, dateKey: string): { movieTitle, startsAt, format, language }[]`:
    - Phòng 1 `2D/DUB` bắt đầu 09:00; Phòng 3 `2D/SUB` 09:45; Phòng 5 `3D/DUB` 10:30.
    - Xoay vòng 4 phim đang chiếu, mỗi phòng bắt đầu ở phim khác nhau.
    - Suất sau = kết thúc suất trước (`duration + 15` phút) làm tròn lên 15 phút; suất cuối bắt đầu ≤ 22:30.
    - `startsAt` dạng `YYYY-MM-DDTHH:mm:00+07:00`.
  - `pickSeats(layout, mode: 'leave6' | 'all' | 'half'): string[]` — nhãn ghế không hỏng để bán: còn đúng 6 / hết / ~55% (chọn theo băm nhãn, cố định).
- Produces (`seed-dev.mjs`): chạy được lại nhiều lần (theo slug, tên cụm, tên phòng, tên phim, email).
  - Mỗi cụm đặt giá `{NORMAL: 75000, VIP: 95000, COUPLE: 180000}` (PUT, chạy lại vô hại).
  - Ngày nào của cụm đã có suất thì chỉ mở bán suất `DRAFT` còn sót. Chưa có thì tạo theo `daySchedule` rồi mở bán.
  - Cụm Thủ Đức **không có suất vào thứ Hai** (để kiểm trạng thái "ngày không có suất").
  - Mỗi rạp: chủ rạp `chu-rap@<slug>.example.com` (tạo cùng rạp), và `quan-ly@`, `thu-ngan@`, `soat-ve@<slug>.example.com` với vai trò `CINEMA_MANAGER`, `CASHIER`, `TICKET_CHECKER`, `cinemaIds` = mọi cụm.
  - Bán mẫu, chỉ khi suất vừa được tạo trong lần chạy này: các suất **ngày mai** của Phòng 3, Mây Xanh Quận 1. Suất thứ 2 còn 6 ghế, suất thứ 3 hết vé, suất cuối ~55%. Mỗi lượt ≤ 8 ghế.
  - In tóm tắt (không in mật khẩu): số cụm/phòng/phim/suất mới, URL `http://may-xanh.localhost:4200`, `http://hai-dang.localhost:4200`, id các suất bán mẫu.
- `seed-dev.sh`: `set -euo pipefail`; về gốc repo; `exec node scripts/seed-dev.mjs "$@"`. Đọc `scripts/seed-dev.env` nếu có, không thì `scripts/seed-dev.example.env`.
- `seed-dev.example.env` (commit): `CORE_URL=http://localhost:18081`, `BOOKING_URL=http://localhost:18082`, `SEED_ADMIN_EMAIL`, `SEED_ADMIN_PASSWORD` (giá trị mặc định ghi trong README `cinema-be`), `SEED_STAFF_PASSWORD` (mật khẩu dev tự chọn, ≥ 8 ký tự).
- `package.json`: `"seed:dev": "bash scripts/seed-dev.sh"`, `"test:scripts": "node --test scripts/seed-data.test.mjs"`; script `test` thêm `&& npm run test:scripts`. `.gitignore`: `scripts/seed-dev.env`. `CLAUDE.md`: thêm dòng `npm run seed:dev` và cách bật backend (Step 6).

- [ ] **Step 1: Test đỏ** (`seed-data.test.mjs`, `node:test` + `node:assert/strict`):
  - `'phòng 3 đúng bố cục'`: `roomLayout(ROOM_SPECS.p3)` ⇒ `rows 12`, `cols 20`, `rowLabels.length 12`; hàng `L` 9 ghế `COUPLE` `span 2`; `E5` là `VIP`, `E4` `NORMAL`; ghế `A5` có `col 5`; nhãn không trùng; đúng 2 ghế `broken`.
  - `'phòng 1 và 5'`: p1 ⇒ 90 ghế; p5 ⇒ `cols 26`.
  - `'ngày theo giờ VN'`: `vnDateKeys(7, new Date('2026-12-12T18:00:00Z'))[0] === '2026-12-13'`, độ dài 7; `isMonday('2026-12-14') === true`.
  - `'lịch một phòng không trùng'`: `daySchedule('Phòng 3', movies, '2026-12-13')` ⇒ suất đầu `T09:45:00+07:00`; mỗi suất sau ≥ suất trước + `duration + 15`; suất cuối ≤ 22:30; mọi suất `2D/SUB`.
  - `'chọn ghế bán mẫu'`: trên p3 — `leave6` ⇒ còn đúng 6 ghế không hỏng; `all` ⇒ mọi ghế không hỏng; `half` ⇒ 50–60%; không chọn ghế hỏng.
- [ ] **Step 2:** `npm run test:scripts` ⇒ FAIL (thiếu `seed-data.mjs`).
- [ ] **Step 3:** Viết `seed-data.mjs`. **Step 4:** `npm run test:scripts` ⇒ PASS.
- [ ] **Step 5:** Viết `seed-dev.mjs`, `seed-dev.sh`, `seed-dev.example.env`. Sửa `package.json`, `.gitignore`, `CLAUDE.md`.
- [ ] **Step 6: Bật backend** (Docker đã được cho phép ở Task 1):

```bash
cd ~/Workspace/cinema-booking/cinema-be   # đang ở nhánh feat/public-tenant-max-seats
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
df -h /                                    # < 20 GB trống thì dừng, hỏi người dùng
./mvnw -q -DskipTests package jib:dockerBuild
docker compose --profile apps up -d
curl -s localhost:18081/actuator/health/readiness; curl -s localhost:18082/actuator/health/readiness; curl -s localhost:18083/actuator/health/readiness
```

  Expected: cả 3 trả `{"status":"UP"…}`. Image `<none>` cũ của `cinema/*` thì xoá theo ID; không `prune` toàn máy.
- [ ] **Step 7: Chạy seed 2 lần.** `npm run seed:dev`
  - Expected lần 1: tóm tắt có 3 cụm, 7 phòng, 10 phim, > 150 suất mới, id 3 suất bán mẫu.
  - Expected lần 2: `0 suất mới`, không lỗi.
  - Kiểm: `curl -s -H 'X-Tenant: may-xanh' localhost:18081/api/v1/core/public/tenant` ⇒ `"name":"Rạp Mây Xanh"`, `"maxSeatsPerHold":8`. `availability` của suất "còn 6" ⇒ `"available":6`.
- [ ] **Step 8:** Commit `seed-dev: dữ liệu mẫu brief §12 qua API thật (2 rạp, 3 cụm, Phòng 1/3/5, 5 phim, suất 7 ngày, nhân viên mỗi vai trò), chạy lại được`.

### Task 6: booking-web — khung app: HTTP, rạp theo tên miền, route, trang tạm, style màn

**Files:** Create `projects/booking-web/src/app/core/tenant.store.ts`, `tenant.store.spec.ts`, `tenant.guard.ts`, `tenant.guard.spec.ts`, `projects/booking-web/src/app/shared/loader.ts`, `loader.spec.ts`, `media.ts`, `media.spec.ts`, `projects/booking-web/src/app/pages/placeholder.page.ts`, `pages/home/home.page.ts`, `pages/movie/movie.page.ts`, `pages/seats/seats.page.ts` (3 trang rỗng), `projects/booking-web/src/app/app.routes.spec.ts`, `projects/booking-web/src/styles/flow.css`, `dir-b.css`; Modify `app.config.ts`, `app.routes.ts`, `angular.json` (styles booking-web)

**Interfaces:**
- Consumes: `CatalogApi`, `ApiError`, `TENANT_SLUG`, `tenantInterceptor` (Task 4); `applyBrand`.
- Produces:
  - `app.config.ts`: `provideHttpClient(withInterceptors([tenantInterceptor]))`, `provideRouter(routes, withComponentInputBinding(), withInMemoryScrolling({ scrollPositionRestoration: 'top' }))`.
  - `type TenantState = 'loading' | 'ready' | 'notfound' | 'locked' | 'error'`.
  - `TenantStore` (`providedIn: 'root'`): `state: Signal<TenantState>`, `tenant: Signal<TenantInfo | null>`, `maxSeats: Signal<number>` (`maxSeatsPerHold ?? 8`), `ensure(): Promise<TenantState>`.
    - Gọi `tenant()` một lần (lần sau dùng lại kết quả; riêng `error` thì gọi lại).
    - Slug `null` ⇒ `notfound`, không gọi API.
    - `TENANT_NOT_FOUND` ⇒ `notfound`; `TENANT_LOCKED` ⇒ `locked`; lỗi khác ⇒ `error`.
    - `ready` ⇒ `applyBrand(brandColor, 'dark')` (màu null thì bỏ qua) và `document.title = name`.
  - `tenantGuard: CanActivateFn`: `notfound` ⇒ `router.navigate(['/khong-tim-thay-rap'], { skipLocationChange: true })`, trả `false`. `locked` ⇒ `/rap-tam-ngung` tương tự. `ready`/`error` ⇒ `true` (màn tự hiện lỗi + Thử lại).
  - `type LoadState<T> = { status: 'loading' } | { status: 'ready'; value: T } | { status: 'error'; error: ApiError }`. `createLoader<T>(): { state: Signal<LoadState<T>>; run(fn: () => Promise<T>): Promise<void> }` — đánh số lượt gọi; chỉ lượt mới nhất được ghi.
  - `mediaSignal(query: string): Signal<boolean>` — `matchMedia` + nghe `change`; không có `matchMedia` (jsdom) ⇒ `false`.
  - `PlaceholderPage` (`app-placeholder-page`) đọc `data.kind`:
    - `'notfound'` ⇒ `cb-error-state kind="notfound"`, mô tả `Địa chỉ này không khớp với rạp nào. Kiểm tra lại tên rạp trong đường dẫn, ví dụ mayxanh.«tên-miền».`
    - `'paused'` ⇒ `cb-empty-state icon="store"` `Rạp tạm ngưng bán vé online`.
    - `'todo'` ⇒ `cb-empty-state icon="clock"` với `data.title` và mô tả `Màn này làm ở bước {data.step}.`
    - Bọc trong `div.fl` `data-theme="dark"`.
  - `routes`:
    - `_ds`, `khong-tim-thay-rap` (`notfound`), `rap-tam-ngung` (`paused`) không qua guard.
    - Nhóm `''` có `canActivateChild: [tenantGuard]`: `''` → `HomePage`, `phim/:id` → `MoviePage`, `suat/:id/chon-ghe` → `SeatsPage`, `suat/:id/thanh-toan` → trang tạm (`Thông tin & thanh toán`, `4b`), `tra-cuu` → trang tạm (`Tra cứu vé`, `4c`), `**` → `''`.
    - Mọi màn `loadComponent`. Task 6 tạo sẵn `HomePage`, `MoviePage`, `SeatsPage` rỗng (selector `app-home-page`, `app-movie-page`, `app-seats-page`) để route biên dịch.
  - Style: chép nguyên `docs/design/screens/source/flow.css`, `dir-b.css` sang `projects/booking-web/src/styles/`, thêm vào `styles` sau `bundle.css`.

- [ ] **Step 1: Test đỏ.**
  - `tenant.store.spec.ts`:
    - `'slug null thì không gọi API'`: `TENANT_SLUG = null` ⇒ `ensure()` trả `notfound`, `expectNone`.
    - `'rạp có thật'`: flush `{name:'Rạp Mây Xanh', slug:'may-xanh', logoUrl:null, brandColor:'#2f80ed', maxSeatsPerHold:6}` ⇒ `ready`; `document.documentElement.style.getPropertyValue('--brand') === '#2073df'`; `document.title === 'Rạp Mây Xanh'`; `maxSeats() === 6`.
    - `'404 TENANT_NOT_FOUND'` ⇒ `notfound`; `'403 TENANT_LOCKED'` ⇒ `locked`.
    - `'gọi 2 lần chỉ 1 request'`.
    - `'thiếu maxSeatsPerHold'` ⇒ `maxSeats() === 8`.
  - `tenant.guard.spec.ts`: `notfound` ⇒ `false` và `navigate` được gọi với `['/khong-tim-thay-rap']` + `{ skipLocationChange: true }`; `locked` ⇒ `/rap-tam-ngung`; `ready` ⇒ `true`.
  - `app.routes.spec.ts`: `'/_ds' không qua guard`: route `_ds` không có `canActivate`/`canActivateChild`; nhóm `''` có `tenantGuard`.
  - `loader.spec.ts` (`'lần gọi cuối thắng'`): `run(A)` rồi `run(B)`; B xong trước, A xong sau ⇒ `state()` là `ready` với giá trị của B. Lỗi ⇒ `{status:'error', error}` với `ApiError`.
  - `media.spec.ts`: không có `matchMedia` ⇒ `false`; `matchMedia` giả phát `change` `matches:true` ⇒ `true`.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết. **Step 4:** PASS; `npx ng build booking-web --configuration development` không lỗi.
- [ ] **Step 5: Kiểm chạy thật.** `npm run start:booking` ở nền.
  - `curl -s -o /dev/null -w '%{http_code}' -H 'Host: may-xanh.localhost:4200' http://localhost:4200/` ⇒ `200`. Nếu dev server chặn host (`Blocked request`) thì thêm `"allowedHosts": [".localhost"]` vào `serve.options` của booking-web.
  - `curl -s -H 'X-Tenant: may-xanh' http://localhost:4200/api/v1/core/public/tenant` ⇒ có `"Rạp Mây Xanh"` (qua proxy).
  - Playwright MCP: `http://localhost:4200/` ⇒ chữ `Không tìm thấy rạp`; `http://localhost:4200/_ds` vẫn mở; `http://may-xanh.localhost:4200/tra-cuu` ⇒ trang tạm, `--brand` trên `<html>` là `#2073df`.
- [ ] **Step 6:** Commit `booking-web: HttpClient + X-Tenant, TenantStore áp màu rạp, guard không tìm thấy rạp, route màn 1–3 và trang tạm, flow.css/dir-b.css`.

### Task 7: Màn 1 — Trang chủ rạp (+ đang tải, ngày không có suất)

**Files:** Create `projects/booking-web/src/app/shared/showtimes.ts`, `showtimes.spec.ts`, `projects/booking-web/src/app/pages/home/home.model.ts`, `home.model.spec.ts`, `home.page.html`, `home.page.css`, `home.page.spec.ts`; Modify `home.page.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 2–6.
- Produces (`showtimes.ts`):
  - `formatLabel(format: string, language: string, sep = ' · '): string` — `SUB` ⇒ `Phụ đề`, `DUB` ⇒ `Lồng tiếng`.
  - `availabilityMap(list: Availability[]): Map<string, Availability>`.
  - `groupShowtimes(list: ShowtimeView[], avail: Map<string, Availability>, now: number): ShowtimeGroup[]`.
    - Sắp theo `startsAt`; nhóm theo `formatLabel`, thứ tự xuất hiện đầu.
    - Chip `{ id, time: formatTime(startsAt), seatsLeft: available, capacity: total, status: salesCloseAt ≤ now ? 'closed' : undefined, href: '/suat/<id>/chon-ghe' }`.
- Produces (`home.model.ts`): `interface MovieRow { id; title; rating: Rating; genre?: string; duration: number; poster?: string; href: string; groups: ShowtimeGroup[]; releaseText?: string }`. `buildHome(movies: MovieView[], showtimes: ShowtimeView[], avail: Map<string, Availability>, now: number, dateKey: string): { now: MovieRow[]; soon: MovieRow[] }`.
  - `now`: phim `NOW_SHOWING` có suất trong ngày, sắp theo suất sớm nhất; `href = /phim/<id>?ngay=<dateKey>`; `genre = genres[0]`.
  - `soon`: phim `COMING_SOON`, `releaseText = 'Khởi chiếu ' + formatDateKey(releaseDate, false)`, `groups = []`.
- Produces `HomePage` (`app-home-page`), input `cum?: string`, `ngay?: string` (query param).
  - Ngày: `dates = nextDays(7, today())`; `ngay` hỏng hoặc ngoài dải ⇒ hôm nay. Cụm: `cum` lạ ⇒ cụm đầu.
  - Đổi cụm/ngày ⇒ `router.navigate([], { queryParams: { cum, ngay }, replaceUrl: true })`.
  - Tải một lần `cinemas()` + `movies()`. Mỗi (cụm, ngày): `showtimes` rồi `availability`, qua `createLoader`.
  - DOM theo `d2-Home.dc.html`:
    - `div.fl` (`--fl-min-h: 100dvh`) > `section.fl-hero` (backdrop = poster phim đầu) > `header.fl-head` (`cb-cinema-logo` tên rạp, `a.fl-link` `Tra cứu vé` → `/tra-cuu`).
    - Hàng lọc: `cb-select` `Cụm rạp` cỡ `lg`, rộng tối đa 320px; `cb-date-strip` `Chọn ngày chiếu`.
    - `main.fl-wrap`: `cb-tabs` `Danh sách phim` (`Đang chiếu` / `Sắp chiếu` kèm số), lưới `fl-grid2` các `cb-movie-card`.
  - Trạng thái:
    - đang tải: 3 khung xương như nguồn (`aria-busy="true"`, `aria-label="Đang tải lịch chiếu"`);
    - trống: `div.fl-card` + `cb-empty-state icon="calendar-clock"` + nút `Xem ${full}` (`variant="secondary"`, icon `calendar`) tới hôm nay, hoặc ngày mai nếu đang xem hôm nay;
    - lỗi: `cb-error-state` `showRetry`;
    - tab Sắp chiếu rỗng: `cb-empty-state` `Chưa có phim sắp chiếu`.
  - Phim sắp chiếu có `cb-status-badge tone="info" icon="calendar"` chữ `releaseText`.

- [ ] **Step 1: Test đỏ.**
  - `showtimes.spec.ts`:
    - `formatLabel('2D','SUB') === '2D · Phụ đề'`; `formatLabel('3D','DUB',' ') === '3D Lồng tiếng'`.
    - `groupShowtimes`: suất `2026-12-12T12:30:00Z` ⇒ chip `time '19:30'`, `href '/suat/s1/chon-ghe'`, `seatsLeft`/`capacity` từ availability; `salesCloseAt` đã qua ⇒ `status 'closed'`; 2 định dạng ⇒ 2 nhóm theo thứ tự xuất hiện.
  - `home.model.spec.ts`:
    - phim đang chiếu không có suất bị bỏ;
    - sắp theo suất sớm nhất;
    - `href === '/phim/m1?ngay=2026-12-12'`;
    - phim sắp chiếu có `releaseText === 'Khởi chiếu 19/12'`;
    - `genre` là `genres[0]`.
  - `home.page.spec.ts` (`HttpTestingController`; giả `Date` ở `2026-12-12T03:00:00Z` — Thứ 7; `TenantStore` giả trả `Rạp Mây Xanh`, `maxSeats 8` — dùng lại ở spec màn 2, 3):
    - `'đang tải'`: trước khi flush showtimes ⇒ có `[aria-busy="true"]`.
    - `'có phim'`: flush 2 phim có suất ⇒ 2 `.cb-movie`; tab `Đang chiếu` có `.cb-tab__count` `2`.
    - `'ngày không có suất'`: `ngay='2026-12-14'`, flush `[]` ⇒ chữ `Chưa có suất chiếu cho T2 · 14/12`; nút `Xem T7 · 12/12`; bấm ⇒ `navigate` với `queryParams.ngay === '2026-12-12'`.
    - `'đổi ngày nhanh'`: chọn 13/12 rồi 14/12; flush request 14/12 trước, 13/12 sau ⇒ danh sách là của 14/12.
    - `'lỗi và thử lại'`: showtimes trả 500 ⇒ `.cb-state` có nút `Thử lại`; bấm ⇒ có request mới.
    - `'cum lạ dùng cụm đầu'`: `cum='x'` ⇒ request showtimes có `cinemaId` của cụm đầu.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** `npx ng test booking-web --watch=false` PASS; `npx ng build booking-web --configuration development` không lỗi.
- [ ] **Step 5: Playwright MCP** (dev server ở nền; backend + seed đã chạy).
  - `http://may-xanh.localhost:4200/?ngay=<ngày mai>` ở **390×844** và **1440×900**. Đặt cạnh `docs/design/screens/booking-web/01-trang-chu.phone.png`, `.desktop.png`.
  - Liệt kê chênh lệch bố cục, khoảng cách, chữ, màu (dữ liệu khác ảnh là đương nhiên). Sửa chênh lệch thuộc màn hoặc component.
  - Đang tải: `browser_run_code_unsafe` hoãn `**/public/showtimes**` 3 giây, chụp ở 390 ⇒ so `01-trang-chu.dang-tai.phone.png`.
  - Trống: cụm Thủ Đức, ngày thứ Hai trong dải ⇒ so `01-trang-chu.khong-co-suat.phone.png`.
  - Chip `Sắp hết` / `Hết vé` thấy được ở Phòng 3 Quận 1 ngày mai.
  - Bàn phím: Tab qua `Tra cứu vé` → ô cụm → 7 chip ngày → tab (mũi tên trái/phải đổi tab) → tên phim → chip giờ. Mỗi điểm dừng có vòng focus. Enter trên chip giờ ⇒ tới `/suat/:id/chon-ghe`.
  - Tương phản: đoạn đo của kế hoạch bước 2 (Task 10 Step 5) với selector `.cb-logo__name, .fl-link, .cb-date__dow, .cb-date__day, .cb-tab, .cb-movie__title, .cb-movie__meta, .cb-movie__group-label, .cb-showtime__time, .cb-showtime__meta, .cb-state__title, .cb-state__desc, .cb-field__label` ⇒ mảng rỗng.
  - Không tràn ngang ở 390px (`document.documentElement.scrollWidth <= 390`).
- [ ] **Step 6:** Tích mục 1 trong `PROGRESS.md`, ghi chênh lệch còn lại và lý do: màu poster theo băm tên; chip ngày không khóa trước; dữ liệu seed.
- [ ] **Step 7:** Commit `Màn 1 Trang chủ rạp: cụm, 7 ngày, Đang chiếu/Sắp chiếu, giờ chiếu kèm ghế còn, đang tải, ngày không có suất`.

### Task 8: Màn 2 — Chi tiết phim

**Files:** Create `projects/booking-web/src/app/pages/movie/movie.model.ts`, `movie.model.spec.ts`, `movie.page.html`, `movie.page.css`, `movie.page.spec.ts`; Modify `movie.page.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: `groupShowtimes`, `formatLabel`, `availabilityMap` (Task 7), `createLoader`, `TenantStore`, ui.
- Produces (`movie.model.ts`):
  - `interface ClusterSchedule { id: string; name: string; address: string | null; groups: ShowtimeGroup[] }`.
  - `buildClusters(cinemas: CinemaView[], byCinema: Record<string, ShowtimeView[]>, avail: Map<string, Availability>, now: number): ClusterSchedule[]` — giữ thứ tự cụm, bỏ cụm không có suất.
  - `formatsOf(list: ShowtimeView[]): string` — định dạng khác nhau, sắp tăng, nối `', '` (`'2D, 3D'`); rỗng ⇒ `''`.
- Produces `MoviePage` (`app-movie-page`), input `id` (bắt buộc), `ngay?`.
  - Tải `movie(id)`; với ngày đang chọn: `cinemas()` + `showtimes({cinemaId, date, movieId: id})` từng cụm (song song) + `availability`.
  - DOM theo `d2-Movie.dc.html`:
    - `section.fl-hero`: backdrop; `header.fl-head` (`a.fl-iconlink` `Về trang chủ rạp` → `/?ngay=`; logo `sm`).
    - Poster rộng 116px (≥ 960px: 220px); `span.fl-micro` trạng thái + khởi chiếu; `h1.fl-display`; `cb-age-rating` `showText` + `formatDuration(…, 'long') · genres[0]`.
    - `main` > `div.fl-cols.fl-cols--side`: cột trái `p.fl-p` mô tả + `dl.fl-dl` (dòng nào rỗng thì bỏ; `Định dạng` = `formatsOf`); cột phải `section` `h2#lich.fl-h2` `Lịch chiếu`, `cb-date-strip`, mỗi cụm một `div.fl-card` (h3 tên, `span.fl-cap` địa chỉ, nhóm `span.fl-micro` + chip `a|button[cbShowtime]`).
  - Không có suất ngày đó ⇒ `cb-empty-state` cùng chữ màn 1. 404 ⇒ `cb-error-state` `Không tìm thấy phim` + link về trang chủ. Lỗi khác ⇒ `showRetry`.

- [ ] **Step 1: Test đỏ.**
  - `movie.model.spec.ts`: 2 cụm, một cụm không suất ⇒ 1 `ClusterSchedule`; `formatsOf` suất `3D`, `2D`, `2D` ⇒ `'2D, 3D'`.
  - `movie.page.spec.ts` (giả `Date`):
    - `'đầu trang'`: `h1` `Hành Tinh Cuối Cùng`; `.fl-micro` `Đang chiếu · Khởi chiếu 05/12/2026`; có `2 giờ 8 phút`.
    - `'bảng thông tin bỏ dòng rỗng'`: `director null` ⇒ không có `dt` `Đạo diễn`; `Định dạng` là `2D, 3D`.
    - `'lịch theo cụm'`: 2 cụm có suất ⇒ 2 `.fl-card` có `h3`; chip `.cb-showtime` đúng số.
    - `'không tìm thấy phim'`: movie trả 404 ⇒ chữ `Không tìm thấy phim`.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** PASS + build development.
- [ ] **Step 5: Playwright MCP** `/phim/<id Hành Tinh Cuối Cùng>?ngay=<ngày mai>` ở 390×844 và 1440×900.
  - So `02-chi-tiet-phim.phone.png`, `.desktop.png`, sửa chênh lệch.
  - Bàn phím: Tab từ nút về → chip ngày → chip giờ; Enter chip ⇒ Chọn ghế.
  - Tương phản: selector `.fl-micro, .fl-display, .fl-p, .fl-dl dt, .fl-dl dd, .fl-h2, .fl-cap, .cb-rating-desc, .cb-showtime__time, .cb-showtime__meta` ⇒ rỗng.
  - Không tràn ngang ở 390.
- [ ] **Step 6:** Tích mục 2 trong `PROGRESS.md` + chênh lệch còn lại. **Step 7:** Commit `Màn 2 Chi tiết phim: thông tin phim, lịch theo cụm × ngày, định dạng suy từ suất`.

### Task 9: Chọn ghế — trạng thái ghế và lượt giữ (`SeatSelection`)

**Files:** Create `projects/booking-web/src/app/pages/seats/seat-state.ts`, `seat-state.spec.ts`, `hold.store.ts`, `seat-selection.ts`, `seat-selection.spec.ts`

**Interfaces:**
- Consumes: `BookingApi`, `HoldResult`, `ApiError` (Task 4); `toSeatStatus`, `toHeldBy`, `SeatStateMap`, `Prices`, `Connection` (`@cinema/seat-map`); `SeatsLive` (`@cinema/realtime`); `ToastService`.
- Produces (`seat-state.ts`, hàm thuần):
  - `liveFromSnapshot(s: { seats: { seatId: string; status: string; heldBy: string | null }[] }): SeatsLive`.
  - `seatState(base: SeatsLive, mine: ReadonlySet<string>, taken: ReadonlySet<string>): SeatStateMap`.
    - Thứ tự ưu tiên: `mine` ⇒ `'mine'`. Rồi `taken` ⇒ `{status:'held', heldBy:'online'}`, chỉ khi `base` còn `AVAILABLE` hoặc chưa có ghế đó. Còn lại ánh xạ `toSeatStatus/toHeldBy`.
  - `shownConnection(conn: Connection, hasWs: boolean, graceOver: boolean): Connection`. `hasWs` ⇒ `conn`. Chưa có WS: `offline` ⇒ `offline`; chưa hết 5 s ân hạn ⇒ `live`; hết ân hạn ⇒ `conn`.
  - `pricesOf(p: Record<string, number>): Prices` — `NORMAL→standard`, `VIP→vip`, `COUPLE→couple`; thiếu ⇒ `0`.
- Produces (`hold.store.ts`): `interface StoredHold { holdId: string; holdToken: string; expiresAt: string }`; `loadHold(showtimeId): StoredHold | null` (JSON hỏng ⇒ `null`); `saveHold(showtimeId, h)`; `clearHold(showtimeId)`. Khoá `localStorage` là `cb-hold:<showtimeId>`.
- Produces (`seat-selection.ts`): `SeatSelection` (`@Injectable()`, cung cấp ở `SeatsPage`).
  - Signal: `mine: Signal<ReadonlySet<string>>`, `taken: Signal<ReadonlySet<string>>`, `expiresAt: Signal<number | undefined>` (ms, từ `HoldResult.expiresAt`), `expired: Signal<boolean>`, `busy: Signal<boolean>`, `shake: Signal<{ id: string; key: number } | undefined>`.
  - `init(showtimeId: string, resync: () => void): Promise<void>`: xoá trạng thái cũ. Có `StoredHold` ⇒ `getHold`: `ACTIVE` và còn hạn ⇒ khôi phục `mine` + `expiresAt`; khác hoặc lỗi 403/404 ⇒ `clearHold`.
  - `toggle(seat: { id: string; label: string }, on: boolean): Promise<void>`. Xếp hàng tuần tự (chuỗi promise); cập nhật `mine` ngay rồi gọi API:
    - bật, chưa có lượt giữ ⇒ `createHold` ⇒ `saveHold` + `expiresAt`;
    - bật, đã có ⇒ `addSeats` (không đổi `expiresAt`);
    - tắt, còn ghế khác ⇒ `removeSeat`;
    - tắt ghế cuối ⇒ `releaseHold` ⇒ `clearHold`, `expiresAt` về `undefined`.
  - Lỗi (hoàn tác `mine` trước):
    - `SEAT_UNAVAILABLE` ⇒ `details.seatIds` vào `taken`, `shake {id, key: Date.now()}`, toast `Ghế ${label} vừa có người khác chọn`, gọi `resync()`.
    - `HOLD_EXPIRED` / `HOLD_NOT_FOUND` ⇒ `expired = true`.
    - `MAX_SEATS_EXCEEDED` ⇒ toast giới hạn với `details.max`.
    - Lỗi khác ⇒ toast `tone:'danger'` với `ApiError.message`.
  - `expire(): void` — đồng hồ hết giờ ⇒ `expired = true`.
  - `reset(): Promise<void>` — nút `Chọn lại`: `releaseHold` (bỏ qua lỗi), `clearHold`, xoá `mine`/`expiresAt`, `expired = false`.
  - `release(): Promise<void>` — đổi suất: như `reset` nhưng không đụng `expired`.
  - `holdId(): string | undefined` cho nút Tiếp tục.

- [ ] **Step 1: Test đỏ.**
  - `seat-state.spec.ts`:
    - realtime báo ghế của tôi `HELD/ONLINE` ⇒ vẫn `'mine'`;
    - `taken` khi base `AVAILABLE` ⇒ `held/online`; khi base đã `SOLD` ⇒ `'sold'`;
    - `PENDING_PAYMENT` ⇒ `'held'`;
    - `shownConnection` đủ 4 nhánh;
    - `pricesOf({NORMAL:75000, VIP:95000, COUPLE:180000})`.
  - `seat-selection.spec.ts` (`HttpTestingController`, `ToastService` thật đọc `toasts()`, `localStorage.clear()` mỗi test):
    - `'ghế đầu tạo lượt giữ'`: `toggle(A1, true)` ⇒ `mine` có A1 ngay; POST `/holds` body `{showtimeId:'s1', seatIds:['a1']}`; flush `{holdId:'h1', holdToken:'t1', expiresAt:'2026-12-12T12:40:00Z', seatIds:['a1'], status:'ACTIVE'}` ⇒ `expiresAt() === Date.parse(...)`; `loadHold('s1').holdToken === 't1'`.
    - `'bấm nhanh 2 ghế: một lượt giữ'`: `toggle(A1)`, `toggle(A2)` liền nhau ⇒ chỉ 1 request `/holds` đang chờ; flush ⇒ request tiếp theo là `POST /holds/h1/seats` có `X-Hold-Token: t1`; `expiresAt` không đổi.
    - `'409'`: flush lỗi `{code:'SEAT_UNAVAILABLE', details:{seatIds:['a1']}}` ⇒ `mine` rỗng; `taken` có `a1`; `shake().id === 'a1'`; toast `Ghế A1 vừa có người khác chọn`; `resync` được gọi 1 lần.
    - `'bỏ một ghế / bỏ ghế cuối'`: còn 2 ghế ⇒ `DELETE /holds/h1/seats/a2`; ghế cuối ⇒ `DELETE /holds/h1`, `expiresAt() === undefined`, `loadHold('s1') === null`.
    - `'410 khi thêm ghế'` ⇒ `expired() === true`.
    - `'422'`: `details.max = 6` ⇒ toast `Bạn chỉ chọn được tối đa 6 ghế mỗi lượt`.
    - `'mất mạng'`: lỗi `status 0` ⇒ hoàn tác, toast có `Mất kết nối mạng`.
    - `'khôi phục sau tải lại'`: `saveHold` trước, `init('s1')` ⇒ `GET /holds/h1` có token; flush `ACTIVE` ⇒ `mine` = `seatIds`, `expiresAt` theo server. Flush `EXPIRED` ⇒ `loadHold` `null`, `mine` rỗng.
    - `'Chọn lại'`: `reset()` ⇒ `DELETE /holds/h1`; lỗi vẫn xoá trạng thái; `expired() === false`.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL. **Step 3:** viết. **Step 4:** PASS.
- [ ] **Step 5:** Commit `Chọn ghế: trạng thái ghế gộp realtime + của tôi, lượt giữ xếp hàng, 409/410/422, khôi phục sau tải lại`.

### Task 10: Màn 3 — Chọn ghế (+ đang kết nối lại, rạp Hải Đăng), kiểm trình duyệt, PR

**Files:** Create `projects/booking-web/src/app/pages/seats/seats.page.html`, `seats.page.css`, `seats.page.spec.ts`; Modify `seats.page.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 9; `CatalogApi.showtime`, `CatalogApi.showtimes`, `BookingApi.seats`, `BookingApi.availability`; `SeatSocket.watch()` (`@cinema/realtime`); `roomFromSnapshot`, `SeatMapComponent`, `SeatLegendComponent`, `SummaryBarComponent`, `HoldTimerComponent` (`@cinema/seat-map`); `DialogComponent`, `ToastService`, ui; `TenantStore.maxSeats`, `mediaSignal('(min-width: 960px)')`.
- Produces `SeatsPage` (`app-seats-page`, `providers: [SeatSelection]`), input `id` (bắt buộc).
  - Effect theo `id()` (router dùng lại component khi chỉ đổi `:id`):
    - `feed = seatSocket.watch(id)`, dọn bằng `feed.close()`.
    - Tải `showtime(id)` + `seats(id)`, rồi suất cùng phim/cụm/ngày + `availability`.
    - `selection.init(id, () => feed.resync())`.
    - Bắt đầu 5 s ân hạn.
  - Dữ liệu vẽ:
    - `room = roomFromSnapshot(feed.snapshot() ?? rest)`.
    - `base = feed.snapshot() ? feed.seats() : liveFromSnapshot(rest)`.
    - `state = seatState(base, mine, taken)`.
    - `connection = shownConnection(feed.connection(), !!feed.snapshot(), graceOver)`.
    - `prices = pricesOf(detail.prices)`; tổng tiền = cộng `price` của ghế mình theo snapshot.
  - Nút `Tiếp tục`: `cb-summary-bar` dùng output `action` (không `actionHref`). `router.navigate(['/suat', id, 'thanh-toan'])`. `actionDisabled` khi `busy()`.
  - `cb-hold-timer [expiresAt]` chiếu vào `cb-summary-bar` khi có; `(expire)` ⇒ `selection.expire()`.
  - `cb-dialog` mở khi `expired()`: `tone="warning"`, `[dismissible]="false"`, chữ theo Global Constraints, nút `Chọn lại` ⇒ `selection.reset()`.
  - `(limit)` ⇒ toast giới hạn với `maxSeats()`. `[maxSeats]="maxSeats()"`.
  - Nối lại: kết nối hiển thị từng `live` (có WS) → không live → `live` ⇒ toast `Đã cập nhật sơ đồ ghế` đúng 1 lần.
  - Chip đổi suất: `a[cbShowtime]` (`selected` ở suất hiện tại, `sm` trên điện thoại). Bấm suất khác khi đang giữ ghế ⇒ `selection.release()` (không chờ) rồi điều hướng.
  - Trạng thái khác:
    - `salesStatus !== 'ON_SALE'` hoặc lỗi `SALES_CLOSED` ⇒ `cb-empty-state icon="lock"` chữ ngừng bán + nút `Xem suất khác` → `/phim/<movieId>?ngay=` (bước 4c làm đủ màn 10).
    - 404 ⇒ `cb-error-state` `Không tìm thấy suất chiếu`.
    - Đang tải ⇒ `cb-skeleton` giữ khung.
  - Bố cục: `div.dirB` + `mediaSignal`.
    - Điện thoại theo `B-phone.dc.html`: hero 196px (backdrop, nút về `Quay lại chọn suất` → `/phim/<movieId>?ngay=`, poster 68px, `span` `{cinemaName} · {roomName}`, `h1`, tuổi + `{duration} phút · {formatLabel(format, language, ' ')}`); hàng chip `Đổi suất trong ngày` với nhãn ngày `full`; `cb-seat-map [height]="320" [legend]="false"`; `cb-seat-legend`; `cb-summary-bar` dính đáy (`position: sticky; bottom: 0`).
    - Máy tính theo `B-desktop.dc.html`: `aside` 440px (`Đổi phim` → `/?cum=<cinemaId>&ngay=`, poster 150px, `{tenant.name} · {cinemaName}`, h1, tuổi `lg` + `{duration} phút · {genres[0]}`, nhãn `{full} · {roomName} · {formatLabel(…, ' ')}`, chip cỡ thường, `cb-seat-legend [stack]="true"` ở đáy); `main` (h2 `Chọn ghế` + câu tối đa ghế, `cb-seat-map [height]="620"`, `cb-summary-bar [floating]="true"`).

- [ ] **Step 1: Test đỏ** (`seats.page.spec.ts`; `SeatSocket` giả: `watch()` trả feed gồm signal ghi được + `resync`/`close` là `vi.fn()`; `HttpTestingController`; stub `ResizeObserver` như `ds.page.spec.ts`; giả `Date`):
  - `'tiêu đề từ suất chiếu'`: có `Hành Tinh Cuối Cùng`, `Mây Xanh Quận 1 · Phòng 3`, `128 phút · 2D Phụ đề`.
  - `'REST trước, WebSocket sau'`: REST `A1 AVAILABLE` ⇒ A1 có `cb-seat--available`; feed đặt snapshot + `A1 SOLD` ⇒ A1 có `cb-seat--sold`.
  - `'ân hạn 5 giây'`: chưa có snapshot WS, feed `reconnecting` ⇒ chưa có `.cb-live-banner`. Giả lập hết ân hạn ⇒ có banner.
  - `'nối lại thì báo một lần'`: snapshot + `live` → `reconnecting` → `live` ⇒ đúng 1 toast `Đã cập nhật sơ đồ ghế`.
  - `'bấm ghế thì giữ'`: bấm A1 ⇒ có request `POST /api/v1/booking/holds`; flush ⇒ có `.cb-timer`.
  - `'Tiếp tục'`: có ghế, bấm nút ⇒ `navigate(['/suat','s1','thanh-toan'])`.
  - `'hết giờ'`: `selection.expire()` ⇒ dialog `Hết thời gian giữ ghế`, không có nút `Đóng`; bấm `Chọn lại` ⇒ dialog đóng.
  - `'ngừng bán'`: REST `salesStatus 'CLOSED'` ⇒ chữ `Suất này đã ngừng bán vé online`, không có `.cb-seatmap`.
  - `'đổi suất'`: `setInput('id','s2')` ⇒ feed cũ `close` được gọi, `watch('s2')` được gọi.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** `npx ng test booking-web --watch=false` PASS; `npx ng build booking-web --configuration development` không lỗi.
- [ ] **Step 5: Playwright MCP** (backend + seed chạy; suất bán ~55% của ngày mai).
  - **390×844** và **1440×900**, `http://may-xanh.localhost:4200/suat/<id>/chon-ghe`: so `03-chon-ghe.phone.png`, `.desktop.png` cả khung trang (hero, chip đổi suất, sơ đồ, chú thích, thanh tóm tắt), sửa chênh lệch.
  - Giữ ghế thật: bấm 2 ghế ⇒ đồng hồ `10:00` rồi đếm; `curl` `GET /api/v1/booking/holds/<holdId>` (header `X-Tenant`, `X-Hold-Token` đọc từ `localStorage`) có 2 `seatIds`. Tải lại trang ⇒ 2 ghế vẫn là của tôi, đồng hồ chạy tiếp.
  - Tab thứ hai cùng suất: ghế vừa giữ ở tab 1 nhấp sáng rồi thành "đang giữ" (delta thật).
  - **Đang kết nối lại:** `cd ~/Workspace/cinema-booking/cinema-be && docker compose stop realtime-gateway` ⇒ dải vàng, bấm ghế trống bị chặn, ghế của mình vẫn bỏ được ⇒ so `03-chon-ghe.dang-ket-noi-lai.phone.png`. `docker compose start realtime-gateway` ⇒ trong ≤ 15 s về `Trực tiếp`, toast `Đã cập nhật sơ đồ ghế`.
  - **409:** `browser_run_code_unsafe` dùng `page.route('**/api/v1/booking/holds', …)` trả 409 `{code:'SEAT_UNAVAILABLE', message:'Ghế vừa có người khác chọn', details:{seatIds:[<id ghế>]}}`. Bấm ghế đó ⇒ có class `cb-seat--shake` và toast `Ghế … vừa có người khác chọn`. Gỡ route sau đó. (Khó tạo tranh chấp thật bằng tay; 409 thật đã có test ở Task 9.)
  - **Hết giờ:** `page.clock.install()` rồi tải lại, giữ 1 ghế, `page.clock.fastForward('10:01')` ⇒ dialog `Hết thời gian giữ ghế`; `Chọn lại` ⇒ không còn ghế của tôi.
  - **Giới hạn:** chọn 8 ghế, bấm ghế thứ 9 ⇒ toast `Bạn chỉ chọn được tối đa 8 ghế mỗi lượt`.
  - **Rạp Hải Đăng:** `http://hai-dang.localhost:4200/suat/<id>/chon-ghe` ở 390 ⇒ `--brand` là `#d93b0c`; so `03-chon-ghe.rap-hai-dang.phone.png`.
  - **Bàn phím:** Tab vào sơ đồ ⇒ đúng một ghế nhận focus; mũi tên di chuyển; Enter giữ ghế; Tab tới `Tiếp tục`, Enter ⇒ trang tạm `thanh-toan`. Esc không đóng dialog hết giờ.
  - **Tương phản:** selector `.cb-seat__num, .cb-legend__item, .cb-summary__v, .cb-timer, .cb-showtime__time, .cb-showtime__meta, .cb-live` + chữ hero ⇒ rỗng. Không tràn ngang ở 390.
  - Dừng dev server.
- [ ] **Step 6:** Tích mục 3 trong `PROGRESS.md`. Ghi chênh lệch còn lại và các quyết định:
  - REST trước rồi WS, ân hạn 5 s;
  - bỏ ghế cuối = nhả cả lượt giữ; đổi suất thì nhả, nút quay lại thì giữ;
  - màn 4 tạm ở `/suat/:id/thanh-toan`, lượt giữ lưu `localStorage` theo suất;
  - 409 kiểm trình duyệt bằng route giả.
- [ ] **Step 7:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh.
- [ ] **Step 8:** Commit `Màn 3 Chọn ghế: sơ đồ realtime, giữ ghế + đồng hồ server, 409 rung + toast, kết nối lại, hết giờ, thương hiệu theo rạp`.
  - Push nhánh, mở PR base `main`. Mô tả gồm: tóm tắt theo task; kết quả kiểm; bảng So màn với API; dòng **"Phụ thuộc DungTran1504/cinema-be#<số PR Task 1> (merge trước)"**; minor để sau. Không ghi mật khẩu.
  - GitHub trả 500 thì báo người dùng mở tay bằng link `pull/new/<nhánh>`.
  - Xem CI một lần. Không merge.
- [ ] **Step 9:** `docker compose --profile apps stop` trong `cinema-be` (giữ container, không `down`). Báo người dùng: Docker Desktop vẫn mở, tắt hay không là do người dùng. Cập nhật HANDOFF mục 5 + mục 6 (việc tiếp theo: bước 4b).
