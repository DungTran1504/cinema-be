# cinema-fe bước 4b (booking-web màn 4–6 + cổng thanh toán) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Khách đi trọn từ ghế đang giữ tới vé điện tử trên backend thật: màn 4 Thông tin & thanh toán, cổng thanh toán thử nghiệm (`pay.html` restyle), màn 5 Đang xác nhận, màn 6 Vé điện tử.

**Architecture:**
- `cinema-be` (1 PR, merge trước PR FE): `OrderView` có thêm thông tin phim chụp lúc mở bán và loại ghế; danh sách đơn quản trị hết N+1; tạo đơn nhận `{orderId}` trong `returnUrl`, email không bắt buộc, gửi mã đơn + nội dung cho cổng; payment-mock hiện mã đơn/nội dung, `pay.html` dựng theo `d2-Gateway` bằng bản sao `tokens.css`/`bundle.css`/`flow.css`.
- booking-web: màn 4 ở `/suat/:id/thanh-toan` (đơn chỉ có khi bấm Thanh toán): đọc lượt giữ đã lưu, form bằng signal, tạo đơn rồi chuyển hẳn sang `payUrl`. Màn 5, 6 ở `/don/:id/…`: đọc `holdToken` lưu theo mã đơn trong `localStorage`, hỏi `GET /orders/{id}`. Phần tính toán là hàm thuần có test; việc hỏi lặp tách ra `OrderPoller`.
- Lib `ui`: `cb-qr-code` (SVG từ `qrcode-generator`, như bản React) và `cb-ticket-card` bản điện tử (bản in 80 mm để bước 5).

**Tech Stack:** Angular 21.2 (zoneless, signals), Vitest + jsdom + `HttpTestingController`; `qrcode-generator` (gói mới, hỏi trước khi cài); Java 21 + Spring Boot + Thymeleaf + Flyway + Testcontainers; Docker Compose (Jib build image); Playwright MCP.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.5 (Giữ ghế và vé, Thanh toán), §5.8, §5.9, §5.10 (dòng "Màn Đơn/Vé cần loại ghế, poster, định dạng"). Nguồn giao diện (trong `cinema-fe/docs/design/`):
- `screens/SCREENS.md` dòng 4, Cổng thanh toán, 5, 6; `screens/source/d2-Checkout*.dc.html`, `d2-Gateway*.dc.html`, `d2-Confirming*.dc.html`, `d2-Ticket*.dc.html`, `flow.css`.
- `INTERACTIONS.md` §2, §4; `reference/react/booking.jsx` (`QRCode`, `TicketCard`); `components/TicketCard.md`.
- Brief `reference/specs/2026-12-07-cinema-booking-ui-ux-brief.md` dòng 140–142 ("Lưu vé (tải ảnh)").

## So màn với API (§5.10)

Đã so 20/12 với code `cinema-be` (main `c9b0207`).

| Màn | Hiển thị | Nguồn (endpoint → trường) | Kết quả |
|---|---|---|---|
| 4 | Lượt giữ, ghế, hạn giữ | `cb-hold:<showtimeId>` (4a) + `GET /booking/holds/{id}` → `seatIds, expiresAt, status` | OK |
| 4 | Poster, tên, tuổi, `2D · Phụ đề`, cụm, phòng, suất | `GET /core/public/showtimes/{id}` → `ShowtimeDetail` | OK |
| 4 | `Ghế F7 · VIP` + giá từng ghế | `GET /booking/showtimes/{id}/seats` → `seats[].label, type, price` | OK |
| 4 | Email "Không bắt buộc." | `CustomerInfo.validate` bắt buộc email | **Thiếu nhỏ** ⇒ Task 2 |
| 4 → cổng | `returnUrl = <origin>/don/:id/xac-nhan` (spec §5.5) | Mã đơn chỉ có sau `POST /orders`, mà `returnUrl` gửi trong chính lời gọi đó | **Thiếu nhỏ** ⇒ Task 2: chỗ giữ `{orderId}` |
| Cổng | `Thanh toán cho <rạp>`, số tiền, đồng hồ hết hạn | payment-mock `merchant.name, amount, expires_at` | OK |
| Cổng | `Mã đơn MX-7K3Q9P`, `Vé xem phim · 2 ghế` | payment-mock chỉ có `orderRef` (UUID đơn) | **Thiếu nhỏ** ⇒ Task 2 + 3: thêm `orderCode`, `description` |
| 5 | Trạng thái, mã đơn, `phim · giờ`, ghế, số tiền | `GET /booking/orders/{id}` (`X-Hold-Token`) → `status, code, showtime.movieTitle/startsAt, seats[].label, amount` | OK |
| 6 | Cụm, phòng, ngày giờ, ghế, tổng, mã, QR cả đơn, QR từng vé | `OrderView.showtime.*, seats, amount, code, qr, tickets[].qr` | OK |
| 6 | Tuổi, `2D · Phụ đề`, poster nền | không có trong `OrderView` | **Thiếu nhỏ, đã chốt ở spec §5.10** ⇒ Task 1: chụp lúc mở bán (thêm `ageRating` vì TicketCard cần) |
| 6 (và màn 8, Đơn hàng quản trị) | Loại ghế | `seat_inventory.seat_type` chưa trả ra | Task 1: `OrderSeat.type` |
| Đơn hàng quản trị (bước 6) | Danh sách đơn | `AdminOrderController.list` gọi `views::load` từng đơn (~4 truy vấn/đơn) | Spec §5.10 bảo sửa cùng đợt ⇒ Task 1 |

Không có chỗ thiếu lớn. Ngoài phạm vi 4b: giới hạn tốc độ Tra cứu (màn 9), cờ bán online (màn 10), màn 7–10 — để 4c.

## Global Constraints

- **Nhánh:**
  - `cinema-be` (Task 1–3, 1 PR): `cd ~/Workspace/cinema-booking/cinema-be && git fetch origin && git switch -c feat/buoc-4b-don-hang-cong-thanh-toan --no-track origin/main`. File chưa theo dõi (`docs/design-handoff*`, `docs/experiments/raw/*`): để nguyên, chỉ `git add` đúng file.
  - `cinema-fe` (Task 4–9): `cd ~/Workspace/cinema-booking/cinema-fe && git fetch origin && git switch -c feat/buoc-4b-thanh-toan-ve --no-track origin/main`. PR FE ghi "Phụ thuộc DungTran1504/cinema-be#<số> (merge trước)".
  - Java: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`. Dùng `npx ng` (không dùng `ng` toàn cục).
- Git: commit tiếng Việt, kết thúc bằng `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, mô tả kết thúc bằng `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Xem CI một lần. **Chỉ merge khi người dùng nói "duyệt"/"merge".** GitHub trả 500 khi tạo PR thì báo người dùng mở tay bằng link `pull/new/<nhánh>`.
- Comment code tiếng Việt, ít, ngắn. TDD: test đỏ trước. Unit test FE không cần backend (`HttpTestingController`).
- Màu, chữ, khoảng cách: chỉ token (`var(--…)`). Style viết thẳng trong `.dc.html` chuyển vào CSS của trang; px khớp `--space-*` thì dùng token, kích thước bố cục khác (56px, 440px, 1.5px…) chép nguyên. Giữ DOM, class `cb-*`, `fl-*` và chữ của bản React / `.dc.html`. Tiền `190.000 ₫`; giờ `19:30`; ngày `T7 · 12/12`.
- **Route** (booking-web, trong nhóm có `tenantGuard`): `suat/:id/thanh-toan` (màn 4, `:id` là suất — giữ quyết định 4a vì đơn chưa có trước khi bấm Thanh toán; SCREENS gợi ý `/don/:id/thanh-toan`), `don/:id/xac-nhan` (5), `don/:id/ve` (6), `don/:id/that-bai` (trang tạm 4c).
- **Lưu đơn:** khoá `localStorage` `cb-order:<orderId>` = `{ orderId, holdId, holdToken, showtimeId, startsAt }`; xoá khi quá `startsAt` 12 giờ hoặc JSON hỏng. `localStorage` bị chặn thì chỉ mất khả năng mở lại đơn, không ném lỗi.
- **Hằng số:** hỏi đơn mỗi 2 000 ms; sau 30 000 ms kể từ khi mở màn 5 thì đổi lời và giãn ra 5 000 ms; `createOrder` quá 20 s, `getOrder` quá 10 s ⇒ lỗi `NETWORK`. `returnUrl = location.origin + '/don/{orderId}/xac-nhan'`.
- **Chép đúng từng ký tự các chuỗi:**
  - Màn 4: aria-label nút về `Quay lại chọn ghế`; h1 `Thanh toán`; h2 `Thông tin nhận vé`; ô `Họ tên` (bắt buộc), `Số điện thoại` (bắt buộc, gợi ý `Dùng cùng mã đơn để tra cứu vé.`), `Email` (gợi ý `Không bắt buộc.`, placeholder `ban@email.com`); `Thanh toán qua`; `Cổng thanh toán thử nghiệm` / `Bạn sẽ chuyển sang trang cổng thanh toán rồi quay lại đây.`; `Vé sẽ hiện ngay sau khi thanh toán. Giữ lại mã đơn để tra cứu khi cần.`; aria-label tóm tắt `Tóm tắt đơn`; `Cụm rạp`, `Phòng`, `Suất` (`19:30 · T7 · 12/12`); dòng ghế `Ghế F7 · VIP`; `Tổng cộng`; nút máy tính `Thanh toán 190.000 ₫`; nút thanh tóm tắt điện thoại `Thanh toán`.
  - Màn 4, lỗi form (tự đặt, thiết kế không có): `Bạn nhập họ tên nhé`, `Họ tên tối đa 100 ký tự`, `Số điện thoại gồm 10 số, bắt đầu bằng 0`, `Email chưa đúng dạng, ví dụ ban@email.com`.
  - Hộp thoại hết giờ, ngừng bán, không thấy suất: chép y chữ màn 3 (Global Constraints kế hoạch 4a).
  - Màn 5: `Đang xác nhận thanh toán…` / `Thường chỉ mất vài giây. Bạn đừng đóng trang này nhé.`; quá 30 giây: `Thanh toán đang được xác nhận` / `Vé sẽ hiện ở đây ngay khi có kết quả. Bạn cũng có thể tra cứu bằng mã đơn bên dưới.` + nút `Tra cứu vé bằng mã đơn`; `Mã đơn`, `Phim` (`Hành Tinh Cuối Cùng · 19:30`), `Ghế` (`F7, F8`), `Số tiền`.
  - Màn 5, 6 không có đơn đã lưu hoặc 403/404 (tự đặt): tiêu đề `Không mở được đơn trên trình duyệt này`, mô tả `Đơn chỉ mở được trên trình duyệt đã đặt vé. Bạn tra cứu bằng mã đơn và số điện thoại nhé.`, nút `Tra cứu vé`.
  - Màn 6: `Tra cứu vé`; `Đặt vé thành công`; n ≥ 2: `Đưa mã QR cho nhân viên soát vé ở cửa phòng chiếu.` + đậm `Một mã dùng cho cả ${n} ghế` + ` — cả nhóm vào cùng một lượt quét.`, dòng `Mỗi người vào riêng? ` + nút `Tách thành ${n} vé`; n = 1: chỉ câu đầu, không có nút tách. Đã tách (tự đặt): `Mỗi vé một mã QR cho từng ghế — lướt ngang để xem từng vé.` + `Cả nhóm vào cùng lúc? ` + nút `Gộp thành 1 mã`. Nút `Về trang chủ rạp`. Lưu lỗi (tự đặt): toast `Không lưu được vé. Bạn chụp màn hình vé thay thế nhé.`
  - TicketCard: `Ghế`, `Ngày`, `Giờ`, `Phòng`, `Tổng tiền`, `Mã đơn`, `Lưu vé`; aria-label thẻ `Vé ${movie}, ${seats.join(', ')}`; QR `Mã QR vé ${code}. Đưa mã này cho nhân viên soát vé.`; chấm `Vé ${page} trên ${pages}`.
  - Cổng: `Môi trường thử nghiệm — không trừ tiền thật`; `«Tên nền tảng» Pay` (brief dòng 48: chưa có tên, dùng chữ giữ chỗ); `Cổng thanh toán thử nghiệm`; `Thanh toán cho <strong>{rạp}</strong>`; `Mã đơn`, `Nội dung`, `Giao dịch hết hạn sau`; `Thanh toán thành công`, `Thanh toán thất bại`, `Hủy và quay về rạp`; `Cổng giả lập để thử luồng đặt vé. Chọn một kết quả, bạn sẽ được đưa về trang của rạp.`; giao dịch đã xong (tự đặt): `Giao dịch đã thành công` / `Giao dịch thất bại` / `Giao dịch đã hủy` / `Giao dịch đã hoàn tiền` + liên kết `Quay về trang của rạp`.
  - Nội dung gửi cổng: `Vé xem phim · ${n} ghế`.
- Docker: Docker Desktop đang mở từ 4a; backend đã `stop` (container + seed còn). `docker info` lỗi ⇒ hỏi người dùng có cho mở Docker Desktop không. Kiểm `df -h /`: dưới 15 GB trống thì dừng và báo người dùng (20/12 còn ~19 GB), không tự dọn cache/image. Không đụng container công việc (mongo, mysql, rabbitmq, redis). Cuối kế hoạch: `docker compose --profile apps stop` (không `down`).
- Cài gói: `qrcode-generator` là gói npm mới ⇒ hỏi người dùng trước (Task 5 Step 1).
- Mật khẩu dev chỉ nằm trong `scripts/seed-dev.example.env` / biến môi trường Compose; không in ra chat, log tóm tắt hay mô tả PR.
- Không để ngữ cảnh bị nén: sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md` mục 5 (dòng `Bước 4b: [x] T1 …`, số PR, id đơn/suất mẫu). Gần 85% ngữ cảnh thì dừng và báo người dùng.
- Playwright MCP ghi file vào `cdp-frontend/.playwright-mcp/`: **không xoá thư mục đó**. Ảnh chụp lưu scratchpad, không commit; đọc ảnh đã thu bằng `sips -Z 1100`.
- Page spec chỉ giả `Date` (`vi.useFakeTimers({ toFake: ['Date'] })`); spec hàm thuần/class thường được giả hết timer.

## Review Focus

1. **Quay lui từ cổng rồi bấm Thanh toán lại, hoặc bấm 2 lần:** chỉ một đơn, cùng `payUrl`; tải lại màn 4 khi lượt giữ đã `CONVERTED` vẫn tiếp tục trả được (điền sẵn, đồng hồ theo hạn thanh toán của đơn). Pin ở Task 6 (`'bấm 2 lần chỉ 1 đơn'`, `'về từ bfcache thì bấm lại được'`, `'lượt giữ đã thành đơn chờ trả'`); backend đã có `createOrderTwiceReturnsSameOrder`.
2. **Webhook về trễ quá 30 giây, mất mạng giữa chừng, tab ẩn rồi hiện:** đổi lời, không báo lỗi, không chồng lời gọi, vẫn sang vé khi `PAID`. Pin ở Task 7 (`OrderPoller`).
3. **Đồng hồ máy lệch server, hết giờ đúng lúc đang ở màn 4:** đếm theo `ServerClock`; hết giờ ⇒ hộp thoại; `POST` trả 410 ⇒ cùng hộp thoại, lượt giữ đã lưu bị xoá. Pin ở Task 6.
4. **Suất mở bán trước bản vá (`format`, `language`, `ageRating`, `posterUrl` null):** backend không lỗi; vé vẫn hiện, không có chữ `null`/`undefined`, poster vẽ theo tên. Pin ở Task 1 (`legacyInventoryWithoutSnapshotStillWorks`) và Task 8 (`ticketCards` thiếu snapshot, `'suất cũ không lộ null'`).
5. **Mở link `/don/:id/…` ở trình duyệt khác hoặc token sai (403):** trạng thái "Không mở được đơn…" + Tra cứu vé, không hỏi lặp mãi. Pin ở Task 7 và Task 8.

---

### Task 1: cinema-be — `OrderView` có thông tin phim chụp lúc mở bán, loại ghế; danh sách đơn quản trị hết N+1

**Files:**
- Modify `core-api/src/main/java/com/cinema/core/sync/InventoryPayload.java`, `core-api/src/main/java/com/cinema/core/showtime/ShowtimeService.java` (`openOne`)
- Test `core-api/src/test/java/com/cinema/core/ShowtimeApiTest.java`
- Create `booking-service/src/main/resources/db/migration/V3__showtime_movie_snapshot.sql`
- Modify `booking-service/src/main/java/com/cinema/booking/inventory/InventoryPayload.java`, `inventory/InventoryService.java` (`open`), `order/OrderView.java`, `order/OrderViews.java`, `admin/AdminOrderController.java` (`list`)
- Test `booking-service/src/test/java/com/cinema/booking/support/BookingTestBase.java`, `OrderApiTest.java`, `AdminReportApiTest.java`

**Interfaces:**
- Produces (cả 2 record `InventoryPayload`, JSON cùng tên): thêm cuối `String format, String language, String ageRating, String posterUrl` (null được). core-api điền từ `ShowtimeView.format/language` và phim của suất (`ageRating`, `posterUrl`).
- Bảng `showtime_state` thêm 4 cột `format`, `language`, `age_rating`, `poster_url` kiểu `text`, null được (suất mở trước bản vá giữ null; booking-service không đọc schema core-api nên không bù).
- `OrderView.ShowtimeInfo(UUID id, String movieTitle, String cinemaName, String roomName, Instant startsAt, String format, String language, String ageRating, String posterUrl)`.
- `OrderView.OrderSeat(UUID seatId, String label, long price, String type)` — `type` lấy từ `seat_inventory.seat_type` (`NORMAL|VIP|COUPLE`) theo `(showtime_id, seat_id)`.
- `OrderViews.loadAll(List<UUID> ids): List<OrderView>` — đúng 4 câu truy vấn bất kể số đơn (đầu đơn, ghế, vé, thanh toán mới nhất mỗi đơn bằng `distinct on (order_id)`), giữ thứ tự `ids`, id không có thì bỏ. `load(id)` dùng `loadAll` và giữ lỗi 404 `NOT_FOUND` cũ. `AdminOrderController.list` dùng `loadAll(ids)`.
- Task 4 dùng JSON mới của `OrderView`.

- [ ] **Step 1:** `docker info >/dev/null && df -h /` theo Global Constraints (Testcontainers cần Docker).
- [ ] **Step 2:** Tạo nhánh `cinema-be` theo Global Constraints.
- [ ] **Step 3: Test đỏ.**
  - `ShowtimeApiTest.openSendsMovieSnapshot`: tạo phim qua `POST /api/v1/core/admin/movies` có thêm `"posterUrl": "https://img.example.com/htcc.jpg"`, tạo suất, `open`. `p = bookingSync.inventory(id)`; `pub = GET /api/v1/core/public/showtimes/{id}` (header `X-Tenant`) ⇒ `p.format()` = `pub.format`, `p.language()` = `pub.language`, `p.ageRating()` = `"T13"`, `p.posterUrl()` = `"https://img.example.com/htcc.jpg"`.
  - `BookingTestBase.openShowtime(...)`: body thêm `format "2D"`, `language "SUB"`, `ageRating "T13"`, `posterUrl "https://img.example.com/htcc.jpg"`. Thêm `openShowtimeLegacy(TenantRef t, int seats)`: như cũ nhưng **bỏ** 4 khoá đó.
  - `OrderApiTest.orderViewHasMovieSnapshotAndSeatType`: giữ `seat(0)` + `seat(1)` (seat 1 là VIP), tạo đơn ⇒ `showtime.format = "2D"`, `language = "SUB"`, `ageRating = "T13"`, `posterUrl = "https://img.example.com/htcc.jpg"`; `seats` theo nhãn: `A1` `type = "NORMAL"`, `A2` `type = "VIP"`. `getOrder` trả cùng giá trị.
  - `OrderApiTest.legacyInventoryWithoutSnapshotStillWorks`: `openShowtimeLegacy`, giữ 1 ghế, tạo đơn ⇒ 201; `showtime.format`, `language`, `ageRating`, `posterUrl` là JSON null; `seats[0].type = "NORMAL"`.
  - `AdminReportApiTest.ordersListMatchesDetailForEachOrder`: 3 đơn đã trả trên 2 suất (`paidOnlineOrder`); `GET /admin/orders` (chủ rạp) ⇒ `total = 3`, `items` xếp mới nhất trước; với mỗi `items[i]`, bằng đúng `GET /admin/orders/{id}` → `order` (so cả node JSON).
- [ ] **Step 4:** `./mvnw -q -pl core-api,booking-service -am test -Dtest='ShowtimeApiTest,OrderApiTest,AdminReportApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL (thiếu trường/cột).
- [ ] **Step 5:** Viết theo Interfaces. Migration chỉ `alter table showtime_state add column …` (4 cột).
- [ ] **Step 6:** Lệnh Step 4 ⇒ PASS. Rồi `./mvnw -q -pl core-api,booking-service -am test` ⇒ xanh.
- [ ] **Step 7:** Commit `OrderView: chụp định dạng, ngôn ngữ, tuổi, poster lúc mở bán + loại ghế; danh sách đơn quản trị nạp theo lô (hết N+1)`.

### Task 2: cinema-be — tạo đơn: `{orderId}` trong `returnUrl`, email không bắt buộc, mã đơn + nội dung cho cổng

**Files:**
- Modify `booking-service/src/main/java/com/cinema/booking/order/OrderService.java` (`createOnline`, `reserve`, record `Reservation`), `order/CustomerInfo.java`, `payment/PaymentRequest.java`, `payment/PaymockGatewayClient.java`
- Test `booking-service/src/test/java/com/cinema/booking/OrderApiTest.java`, `support/BookingTestBase.java`, `payment/PaymockGatewayClientTest.java`

**Interfaces:**
- `POST /api/v1/booking/orders`: `returnUrl` có thể chứa chuỗi `{orderId}` ⇒ thay bằng id đơn trước khi gửi cổng. `ReturnUrlPolicy.check` vẫn chạy trên chuỗi gốc (tiền tố cấu hình không chứa `{orderId}`, nên phần bị thay luôn nằm sau tiền tố).
- `CustomerInfo`: email null, rỗng hoặc toàn khoảng trắng ⇒ lưu null (compact constructor); có giá trị thì vẫn phải khớp regex cũ.
- `PaymentRequest` thêm cuối `String orderCode, String description`. `reserve` trả thêm mã đơn và số ghế; `description = "Vé xem phim · " + n + " ghế"`. `PaymockGatewayClient` gửi thêm `"orderCode"`, `"description"`. Task 3 nhận 2 trường này.
- Helper test `createOrderWith(TenantRef t, TestResponse hold, Map<String, Object> overrides)` — như `createOrder`, đè/bỏ khoá theo `overrides` (giá trị `null` ⇒ bỏ khoá).

- [ ] **Step 1: Test đỏ.**
  - `returnUrlOrderIdPlaceholderIsFilled`: `createOrder(t, hold, "http://" + t.slug() + ".localhost:4200/don/{orderId}/xac-nhan")` ⇒ 201; `gateway.requests().getLast().returnUrl()` = `"http://" + t.slug() + ".localhost:4200/don/" + <id đơn> + "/xac-nhan"`.
  - `emailIsOptional`: `createOrderWith(..., {"email": null})` ⇒ 201, `email` là JSON null; lượt khác `{"email": "   "}` ⇒ 201, `email` null.
  - `invalidEmailRejected`: `{"email": "abc"}` ⇒ 400 `VALIDATION_FAILED`, có `details.fields.email`, không có `details.fields.customerName`/`phone`.
  - `gatewayGetsOrderCodeAndDescription`: giữ 2 ghế, tạo đơn ⇒ `requests().getLast().orderCode()` = `code` của đơn, `description()` = `"Vé xem phim · 2 ghế"`.
  - `PaymockGatewayClientTest.createSendsOrderCodeAndDescription`: server giả ghi body nhận được ⇒ JSON có `orderCode`, `description` đúng giá trị truyền vào.
- [ ] **Step 2:** `./mvnw -q -pl booking-service -am test -Dtest='OrderApiTest,PaymockGatewayClientTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `./mvnw -q -pl booking-service -am test` ⇒ xanh (kể cả `CounterSaleApiTest` dùng chung `CustomerInfo`).
- [ ] **Step 5:** Commit `Tạo đơn: returnUrl nhận {orderId}, email không bắt buộc, gửi mã đơn và nội dung cho cổng thanh toán`.

### Task 3: cinema-be — payment-mock: mã đơn + nội dung, `pay.html` theo `d2-Gateway`; build image, kiểm cổng, PR

**Files:**
- Create `payment-mock/src/main/resources/db/migration/V2__payment_display.sql`
- Create `payment-mock/src/main/resources/static/assets/tokens.css`, `bundle.css`, `flow.css`, `fonts/*.woff2`, `README.md`
- Modify `payment-mock/src/main/java/com/cinema/paymock/payment/PaymentService.java` (`CreateRequest`, `Payment`, `create`, `find`), `payment/PayPageController.java`, `src/main/resources/templates/pay.html`
- Test `payment-mock/src/test/java/com/cinema/paymock/PaymentFlowTest.java`, `support/PaymockTestBase.java`

**Interfaces:**
- Consumes: Task 2 (booking-service gửi `orderCode`, `description`).
- `POST /api/payments` nhận thêm `orderCode` (≤ 32 ký tự), `description` (≤ 200 ký tự), đều không bắt buộc; quá dài ⇒ 400 `VALIDATION_FAILED`. Bảng `payment` thêm cột `order_code`, `description` (`text`, null được). `Payment` thêm `orderCode`, `description`.
- `PayPageController.returnLocation(Payment p): String` = `returnUrl` + (`?`|`&`) + `paymentId=…&status=…&sig=<URL-encoded>`; POST `/pay/{id}/{action}` (303) và liên kết `Quay về trang của rạp` dùng chung.
- Model của `pay.html`: `p`, `amountText`, `expiresAtMillis`, `host` (authority của `paymock.public-base-url`, vd `localhost:18084`), `ref` (= `orderCode`, thiếu thì `orderRef`), `resultText` (theo `status`: `SUCCESS`/`FAILED`/`CANCELLED`/`REFUNDED` ⇒ chữ ở Global Constraints), `returnLocation`.
- Static: chép nguyên `cinema-fe/projects/ui/styles/tokens.css`, `projects/ui/styles/bundle.css`, `projects/booking-web/src/styles/flow.css`, cả thư mục `projects/ui/styles/fonts/` (đường dẫn `./fonts/...` trong `tokens.css` giữ nguyên). `README.md` ghi nguồn + SHA `main` của cinema-fe lúc chép; đây là bản sao, sửa ở cinema-fe trước. Bước 7 (`chaos.html`) dùng lại.
- `pay.html` theo `d2-Gateway.dc.html` (DOM, class, chữ):
  - `<html lang="vi">`, `<title>Cổng thanh toán thử nghiệm</title>`, link `/assets/tokens.css`, `/assets/bundle.css`, `/assets/flow.css`.
  - Gốc `div.fl` `data-theme="light"` + một class trang trong `<style>` đặt lại `--brand: var(--ink)`, `--brand-hover`, `--on-brand`, `--brand-soft`, `--brand-ink`, `--focus-ring`, nền `--surface-sunken` như style của `.dc.html` (chỉ token).
  - Dải `role="status"` cảnh báo (icon `triangle-alert` SVG lucide viết thẳng, chép path từ `projects/ui/src/lib/icon/icons-data.ts`); header `«Tên nền tảng» Pay` + `span.fl-cap` = `host`.
  - `section.fl-card` (max 440px): `h1.fl-micro`, `Thanh toán cho <strong>`, số tiền 36px/44px/800; `dl.fl-dl`: `Mã đơn` (mono) = `ref`, `Nội dung` chỉ khi có `description`, `Giao dịch hết hạn sau` = DOM `cb-timer` chép từ template `projects/seat-map/src/lib/hold-timer.ts` (không nhãn), script đếm theo `expiresAtMillis`, đổi class cảnh báo ở 120 s / 30 s như HoldTimer.
  - `PENDING`: 3 `form method="post"`, mỗi form một `button type="submit"` với DOM/class của `ButtonComponent` (`projects/ui/src/lib/button/button.ts`): primary lg block icon `check` `Thanh toán thành công`; secondary lg block icon `x` `Thanh toán thất bại`; ghost lg block `Hủy và quay về rạp`. Dòng `p.fl-cap` cuối.
  - Đã xong: thay 3 nút bằng `resultText` + liên kết `Quay về trang của rạp` (`href = returnLocation`).

- [ ] **Step 1: Test đỏ** (`PaymockTestBase.createBody(long amount, String orderCode, String description)`; bản cũ `createBody(amount)` giữ nguyên):
  - `payPageFollowsGatewayDesign`: tạo `190000`, `MX-7K3Q9P`, `Vé xem phim · 2 ghế` ⇒ `GET /pay/{id}` 200, HTML chứa `Môi trường thử nghiệm — không trừ tiền thật`, `«Tên nền tảng» Pay`, `Thanh toán cho`, tên merchant, `190.000 ₫`, `MX-7K3Q9P`, `Vé xem phim · 2 ghế`, `Giao dịch hết hạn sau`, `Thanh toán thành công`, `Thanh toán thất bại`, `Hủy và quay về rạp`, `/assets/tokens.css`.
  - `payPageWithoutCodeShowsOrderRef`: `createBody(170000)` ⇒ HTML chứa `orderRef` của body, không chứa `Nội dung`.
  - `endedPaymentShowsResultAndReturnLink`: tạo, `POST /pay/{id}/cancel`, rồi `GET /pay/{id}` ⇒ chứa `Giao dịch đã hủy`, `Quay về trang của rạp`, `status=CANCELLED`, không chứa `Thanh toán thành công`.
  - `displayFieldsTooLongRejected`: `orderCode` 33 ký tự ⇒ 400 `VALIDATION_FAILED`.
  - `staticAssetsServed`: `GET /assets/tokens.css` ⇒ 200, `Content-Type` bắt đầu `text/css`; `GET /assets/fonts/plus-jakarta-sans-vietnamese-400-normal.woff2` ⇒ 200.
  - Sửa `payPageRenders` nếu chữ cũ đổi (giữ `170.000`).
- [ ] **Step 2:** `./mvnw -q -pl payment-mock -am test -Dtest=PaymentFlowTest -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces, chép static.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `./mvnw -q test` (cả repo) ⇒ xanh.
- [ ] **Step 5: Chạy Compose bằng image mới.** `./mvnw -q -DskipTests package jib:dockerBuild` rồi `docker compose --profile apps up -d`; chờ 4 service healthy (`docker compose ps`). Flyway chạy booking V3, paymock V2. Không cần seed lại.
- [ ] **Step 6: Tạo đơn thật bằng curl** (script trong scratchpad, `jq` có sẵn): `X-Tenant: may-xanh`; lấy cụm đầu `GET :18081/api/v1/core/public/cinemas`; suất đầu ngày mai `GET …/public/showtimes?cinemaId&date`; 2 ghế `AVAILABLE` từ `GET :18082/api/v1/booking/showtimes/{id}/seats`; `POST …/holds`; `POST …/orders` (header `X-Hold-Token`, body không có email, `returnUrl` `http://may-xanh.localhost:4200/don/{orderId}/xac-nhan`) ⇒ 201, `payUrl`. Suất này mở trước bản vá nên `showtime.format` null (đúng Review Focus 4).
- [ ] **Step 7: Playwright MCP** mở `payUrl` ở **390×844** và **1440×900**: so `docs/design/screens/payment-mock/cong-thanh-toan.phone.png`, `.desktop.png` (của cinema-fe), sửa chênh lệch. Phông Plus Jakarta Sans tải được (không 404 trong network). Tab qua 3 nút, focus thấy rõ. Tương phản chữ dải cảnh báo, số tiền, nút ⇒ đạt AA. Bấm `Hủy và quay về rạp` ⇒ URL chuyển tới `http://may-xanh.localhost:4200/don/<id đơn>/xac-nhan?paymentId=…&status=CANCELLED&sig=…` (FE chưa chạy thì chỉ kiểm URL). Mở lại `payUrl` ⇒ `Giao dịch đã hủy` + liên kết quay về.
- [ ] **Step 8:** Commit `payment-mock: nhận mã đơn và nội dung; trang cổng thanh toán theo thiết kế d2-Gateway (token, phông, nút của bộ thiết kế)`. Push, mở PR base `main` tiêu đề `Bước 4b: dữ liệu đơn cho màn 4–6 + cổng thanh toán theo thiết kế`; mô tả: bảng So màn với API, 3 commit, test đã thêm, ảnh đã so. Xem CI một lần. Không merge. Ghi số PR vào HANDOFF. Để Compose chạy cho Task 4–9.

### Task 4: cinema-fe — api-client đơn hàng, lưu đơn theo mã, bước theo trạng thái

**Files:**
- Modify `projects/api-client/src/lib/models.ts`, `booking.api.ts`, `api.spec.ts`
- Create `projects/booking-web/src/app/shared/order.store.ts`, `order.store.spec.ts`, `order-step.ts`, `order-step.spec.ts`, `redirect.ts`
- Modify `projects/booking-web/src/app/app.routes.ts`, `app.routes.spec.ts`

**Interfaces:**
- Consumes: JSON `OrderView` của Task 1.
- Produces (`models.ts`):
  - `type OrderStatus = 'PENDING_PAYMENT' | 'PAID' | 'EXPIRED' | 'CANCELLED' | 'PAID_NO_SEAT' | 'REFUNDED'`.
  - `interface OrderShowtime { id: string; movieTitle: string; cinemaName: string; roomName: string; startsAt: string; format: string | null; language: string | null; ageRating: string | null; posterUrl: string | null }`.
  - `interface OrderSeat { seatId: string; label: string; price: number; type: string | null }`; `interface OrderTicket { id: string; seatLabel: string; status: string; qr: string | null }`.
  - `interface OrderView { id: string; code: string; status: OrderStatus; channel: string; cinemaId: string; amount: number; paymentMethod: string | null; paymentId: string | null; payUrl: string | null; paymentExpiresAt: string | null; createdAt: string; paidAt: string | null; customerName: string; phone: string; email: string | null; showtime: OrderShowtime; seats: OrderSeat[]; tickets: OrderTicket[]; qr: string | null }`.
  - `interface CreateOrderRequest { holdId: string; customerName: string; phone: string; email: string | null; returnUrl: string }`.
- Produces (`BookingApi`): `createOrder(req: CreateOrderRequest, holdToken: string): Observable<OrderView>` (`POST /orders`, header `X-Hold-Token`, quá 20 s ⇒ `NETWORK`); `getOrder(orderId: string, holdToken: string): Observable<OrderView>` (`GET /orders/{encodeURIComponent(id)}`, quá 10 s ⇒ `NETWORK`). Lỗi qua `mapApiError` như các hàm khác.
- Produces (`order.store.ts`): `interface StoredOrder { orderId: string; holdId: string; holdToken: string; showtimeId: string; startsAt: string }`; `saveOrder(o: StoredOrder): void`; `loadOrder(orderId: string): StoredOrder | null`; `findOrderByHold(holdId: string): StoredOrder | null` (nhiều bản thì lấy bản lưu sau cùng); `purgeStaleOrders(now = Date.now()): void`. Khoá, hạn xoá theo Global Constraints; không đụng khoá `cb-hold:*`.
- Produces (`order-step.ts`): `type OrderStep = 'wait' | 'ticket' | 'failed'`; `orderStep(status: string): OrderStep` (`PENDING_PAYMENT` và giá trị lạ ⇒ `wait`; `PAID`, `PAID_NO_SEAT`, `REFUNDED` ⇒ `ticket`; `CANCELLED`, `EXPIRED` ⇒ `failed`); `orderLink(id: string, step: OrderStep): string[]` ⇒ `['/don', id, 'xac-nhan' | 've' | 'that-bai']`; `NO_ACCESS = { title, description, action }` (chữ ở Global Constraints).
- Produces (`redirect.ts`): `REDIRECT = new InjectionToken<(url: string) => void>('REDIRECT', { providedIn: 'root', factory: () => (url) => location.assign(url) })` — test thay bằng `vi.fn()`.
- Route: thêm `don/:id/ve` → trang tạm `{ kind: 'todo', title: 'Vé điện tử', step: '4b' }` (Task 8 thay), `don/:id/that-bai` → trang tạm `{ kind: 'todo', title: 'Thanh toán không thành công', step: '4c' }`.

- [ ] **Step 0:** Tạo nhánh FE theo Global Constraints.
- [ ] **Step 1: Test đỏ.**
  - `api.spec.ts`:
    - `'createOrder gửi token và body'`: `POST /api/v1/booking/orders`, header `X-Hold-Token: t1`, body đúng `req`; flush `OrderView` mẫu ⇒ trả về đúng.
    - `'getOrder mã hoá id'`: `getOrder('a/b', 't1')` ⇒ URL `/api/v1/booking/orders/a%2Fb`, header `X-Hold-Token: t1`.
    - `'createOrder treo quá 20 giây thành NETWORK'` (`vi.useFakeTimers()`): không flush, tiến 20 001 ms ⇒ lỗi `ApiError` `code === 'NETWORK'`.
    - `'409 ORDER_PAYMENT_PENDING giữ mã lỗi'`: flush 409 `{code:'ORDER_PAYMENT_PENDING', message:'Đơn đang tạo thanh toán, vui lòng thử lại sau giây lát'}` ⇒ `ApiError.code` và `message` đúng.
  - `order.store.spec.ts` (`localStorage.clear()` mỗi test):
    - `'lưu rồi đọc lại'`; `'JSON hỏng ⇒ null'`; `'findOrderByHold'` (2 đơn khác lượt giữ ⇒ đúng đơn).
    - `'purge theo giờ chiếu'`: `now = 2026-12-13T12:00:00Z`; đơn `startsAt 2026-12-12T23:00:00Z` (13 giờ trước) bị xoá, đơn `2026-12-13T01:00:00Z` (11 giờ trước) còn; khoá `cb-hold:s1` còn nguyên.
    - `'localStorage ném lỗi thì không ném'`: `vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error() })` ⇒ `saveOrder` không ném; `getItem` ném ⇒ `loadOrder` trả `null`.
  - `order-step.spec.ts`: 6 trạng thái + `'LẠ'` ⇒ đúng bước; `orderLink('o1','failed')` ⇒ `['/don','o1','that-bai']`.
  - `app.routes.spec.ts`: `/don/o1/that-bai` và `/don/o1/ve` mở `PlaceholderPage` (đọc `data.step`).
- [ ] **Step 2:** `npx ng test api-client --watch=false && npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết. Export model + hàm qua `public-api.ts` của api-client.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5:** Commit `api-client: tạo/xem đơn; booking-web: lưu đơn theo mã (xoá sau giờ chiếu), bước theo trạng thái đơn, route /don/:id/*`.

### Task 5: ui — mã QR và TicketCard bản điện tử (+ `/_ds`)

**Files:**
- Modify `package.json`, `package-lock.json`, `angular.json` (nếu build cảnh báo CommonJS)
- Create `projects/ui/src/lib/ticket/qr.ts`, `qr.spec.ts`, `ticket-card.ts`, `ticket-card.spec.ts`
- Modify `projects/ui/src/public-api.ts`, `projects/booking-web/src/app/ds/ds.page.html`, `ds.page.ts` (hoặc file `ds-*.ts` cùng khuôn `ds-browse.ts`), `ds.page.spec.ts`

**Interfaces:**
- Produces (`qr.ts`):
  - `qrModules(value: string): boolean[][]` — `qrcode(0, 'M')`, `addData`, `make`; ma trận `n × n`, `true` = ô tối.
  - `qrPath(value: string): { n: number; d: string }` — port `QRCode` của `booking.jsx`: mỗi ô tối thêm `M{c + 2} {r + 2}h1v1h-1z`; viewBox dùng `n + 4`.
  - `QrCodeComponent`, selector `cb-qr-code`, host `display: contents`. Input `value` (bắt buộc), `size = 200`, `label = 'Mã QR vé'`. Vẽ `<svg [attr.viewBox]="'0 0 ' + (n+4) + ' ' + (n+4)" [attr.width] [attr.height] role="img" [attr.aria-label]="label()" shape-rendering="crispEdges"><path [attr.d] fill="currentColor"/></svg>`.
- Produces (`ticket-card.ts`):
  - `interface TicketCardData { cinema: string; cluster?: string; movie: string; rating?: Rating; format?: string; room: string; seats: string[]; date: string; time: string; total: number; code: string; qrValue?: string; page?: number; pages?: number }`.
  - `TicketCardComponent`, selector `cb-ticket-card`, host `class="cb-ticket"`, `role="article"`, `[attr.aria-label]` = `Vé ${movie}, ${seats.join(', ')}` (khuôn host của `MovieCard`). Input giữ tên prop theo `TicketCardData` (mỗi trường một input; `cinema`, `movie`, `room`, `seats`, `date`, `time`, `total`, `code` bắt buộc). Output `save`.
  - DOM = nhánh digital của `TicketCard` trong `booking.jsx`: `cb-ticket__head` (`cb-ticket__meta` `{cinema} · {cluster}`, `h3.cb-ticket__title` + `cb-age-rating`, meta `format`), `cb-ticket__qr` (`cb-qr-code` size 220, nhãn ở Global Constraints, giá trị `qrValue || code`; `span.cb-ticket__code`), `cb-ticket__perf` + 2 notch, `dl.cb-ticket__grid` (`Ghế` có class `cb-ticket__seats`, `Ngày`, `Giờ`, `Phòng`, `Tổng tiền` = `formatVND`), `cb-ticket__dots` khi `pages > 1`, `cb-ticket__foot` (`Mã đơn` + `b.cb-mono`, nút `cbButton` secondary sm icon `download` `Lưu vé`). Bản in (`variant="print"`) làm ở bước 5.
- Khung QR luôn nền trắng (`cb-ticket__qr` của `bundle.css` đã dùng `--qr-ground`/`--qr-ink`); không đổi.

- [ ] **Step 1: Hỏi người dùng** cho cài `qrcode-generator` (MIT, không phụ thuộc, cùng gói bản React tham chiếu dùng). Không đồng ý thì dừng task, báo người dùng (TicketCard cần QR). Đồng ý: `npm install qrcode-generator`; ghi phiên bản vào PROGRESS. Gói không kèm kiểu (không có `types` trong `node_modules/qrcode-generator/package.json`) thì thêm `projects/ui/src/lib/ticket/qrcode-generator.d.ts` khai báo đúng 4 hàm dùng tới.
- [ ] **Step 2: Test đỏ.**
  - `qr.spec.ts`:
    - `'ma trận vuông đúng cỡ QR'`: `m = qrModules('O.MX-7K3Q9P.sig')` ⇒ mọi hàng dài `m.length`; `m.length >= 21` và `(m.length - 21) % 4 === 0`; ô định vị góc trên trái: `m[0].slice(0, 7)` toàn `true`, `m[1][1] === false`.
    - `'qrPath khớp số ô tối'`: số lần xuất hiện `h1v1h-1z` trong `qrPath(v).d` = số `true` trong `qrModules(v)`; `qrPath(v).n === qrModules(v).length`.
    - `'QrCodeComponent'`: `svg[role="img"]` có `aria-label` đúng input, `viewBox` `0 0 ${n+4} ${n+4}`, `width="220"` khi `size = 220`.
  - `ticket-card.spec.ts` (host test, dữ liệu: `Rạp Mây Xanh`, `Mây Xanh Quận 1`, `Hành Tinh Cuối Cùng`, `T13`, `2D · Phụ đề`, `Phòng 3`, `['F7','F8']`, `T7 · 12/12/2026`, `19:30`, `190000`, `MX-7K3Q9P`, `O.x`):
    - `'thẻ vé đủ thông tin'`: host `role="article"`, `aria-label="Vé Hành Tinh Cuối Cùng, F7, F8"`; có `Rạp Mây Xanh · Mây Xanh Quận 1`, `.cb-age-rating` `T13`, `2D · Phụ đề`, `.cb-ticket__seats dd` `F7, F8`, `T7 · 12/12/2026`, `19:30`, `Phòng 3`, `190.000 ₫`, `.cb-ticket__code` `MX-7K3Q9P`; QR `aria-label="Mã QR vé MX-7K3Q9P. Đưa mã này cho nhân viên soát vé."`.
    - `'không có trường phụ thì không lộ undefined'`: bỏ `cluster`, `rating`, `format` ⇒ text không chứa `undefined`, không có `.cb-age-rating`, meta đầu chỉ `Rạp Mây Xanh`.
    - `'chấm khi tách vé'`: không `pages` ⇒ không có `.cb-ticket__dots`; `page 1, pages 2` ⇒ `.cb-ticket__dots[aria-label="Vé 1 trên 2"]`, span đầu `aria-current="true"`, span sau `"false"`.
    - `'Lưu vé'`: bấm nút ⇒ `save` phát 1 lần.
  - `ds.page.spec.ts`: có mục `Vé điện tử` với 2 `cb-ticket-card` (cả đơn; tách vé trang 1/2).
- [ ] **Step 3:** `npx ng test ui --watch=false && npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 4:** Viết; export qua `public-api.ts`; thêm mục `/_ds` (dữ liệu mẫu brief §12).
- [ ] **Step 5:** Lệnh Step 3 ⇒ PASS. `npx ng build booking-web --configuration development`: có cảnh báo CommonJS của `qrcode-generator` thì thêm `"allowedCommonJsDependencies": ["qrcode-generator"]` vào `build.options` của booking-web (cinema-admin thêm ở bước 5 khi dùng).
- [ ] **Step 6:** Commit `ui: mã QR (qrcode-generator, SVG) và TicketCard bản điện tử; trang /_ds thêm vé`.

### Task 6: Màn 4 — Thông tin & thanh toán

**Files:**
- Create `projects/booking-web/src/app/pages/checkout/checkout.model.ts`, `checkout.model.spec.ts`, `checkout.page.ts`, `checkout.page.html`, `checkout.page.css`, `checkout.page.spec.ts`
- Modify `projects/booking-web/src/app/app.routes.ts` (thay trang tạm `suat/:id/thanh-toan`), `app.routes.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 4 (`BookingApi.createOrder/getOrder`, `saveOrder`, `findOrderByHold`, `purgeStaleOrders`, `orderStep`, `orderLink`, `REDIRECT`); 4a (`loadHold`, `clearHold` ở `pages/seats/hold.store.ts`; `BookingApi.getHold/seats`; `CatalogApi.showtime`; `ServerClock.toClientMs`; `createLoader`; `TenantStore`; `mediaSignal`; `formatLabel`); seat-map (`HoldTimerComponent`, `SummaryBarComponent`, `SEAT_TYPES`, `toSeatType`); ui (`FieldComponent`, `FieldInputDirective`, `ButtonComponent`, `DialogComponent`, `PosterComponent`, `AgeRatingComponent`, `EmptyStateComponent`, `ErrorStateComponent`, `SkeletonComponent`, `IconDirective`, `ToastService`, `TodayService`, `formatVND`, `formatTime`, `formatDayLabel`, `toRating`).
- Produces (`checkout.model.ts`):
  - `interface CustomerForm { name: string; phone: string; email: string }`; `type CustomerErrors = Partial<Record<keyof CustomerForm, string>>`.
  - `normalizePhone(s: string): string` — như `PhoneNumbers.normalize` của backend: chỉ giữ chữ số; bắt đầu `84` và đủ 11 chữ số ⇒ `0` + 9 số sau.
  - `validateCustomer(f: CustomerForm): CustomerErrors` — họ tên rỗng sau `trim` hoặc dài hơn 100; SĐT sau `normalizePhone` không khớp `^0\d{9}$`; email có giá trị (sau `trim`) mà không khớp `^[^@\s]+@[^@\s]+\.[^@\s]+$`. Chữ ở Global Constraints.
  - `fieldErrors(e: ApiError): CustomerErrors` — `details.fields` khoá `customerName`/`phone`/`email` ⇒ `name`/`phone`/`email`, dùng chữ FE (không dùng chữ của server).
  - `seatLines(seats: SeatStateDto[], ids: string[]): { label: string; price: number }[]` — `label = 'Ghế ' + seat.label + ' · ' + SEAT_TYPES[toSeatType(seat.type)]`, xếp theo `row` rồi `col`; id không có trong sơ đồ thì bỏ.
  - `returnUrlFor(origin: string): string` ⇒ `origin + '/don/{orderId}/xac-nhan'`.
- Produces `CheckoutPage` (`app-checkout-page`), input `id` (suất).
  - Mở trang: `purgeStaleOrders()`; `saved = loadHold(id)`; không có ⇒ `navigate(['/suat', id, 'chon-ghe'], { replaceUrl: true })`.
  - Tải song song qua `createLoader`: `catalog.showtime(id)`, `booking.seats(id)`, `booking.getHold(saved.holdId, saved.holdToken)`.
  - Theo lượt giữ:
    - `ACTIVE` ⇒ form trống, hạn = `clock.toClientMs(hold.expiresAt)`.
    - `CONVERTED` và `findOrderByHold(holdId)` có ⇒ `getOrder`: bước `wait` ⇒ điền sẵn họ tên/SĐT/email của đơn, hạn = `toClientMs(paymentExpiresAt)`; `ticket`/`failed` ⇒ `navigate(orderLink(orderId, step), { replaceUrl: true })`.
    - Còn lại (hết hạn, `CONVERTED` không có đơn lưu, 403/404) ⇒ `clearHold(id)` + hộp thoại hết giờ.
  - Ghế = `hold.seatIds` qua `seatLines`; tổng = cộng `price`.
  - Đồng hồ: `cb-hold-timer [expiresAt]` ở đầu trang (`(expire)` ⇒ hộp thoại) và một cái nữa chiếu vào `cb-summary-bar` trên điện thoại (`[vibrate]="false"`, không nghe `expire`).
  - Hộp thoại hết giờ `[dismissible]="false"`, chữ màn 3; `Chọn lại` ⇒ `clearHold(id)` + `navigate(['/suat', id, 'chon-ghe'])`.
  - Form: signal `form: CustomerForm`, `touched` theo ô (đặt khi `blur`), `submitted`; lỗi hiện khi ô đã chạm hoặc đã bấm gửi. `<form id="checkout-form" novalidate (submit)="$event.preventDefault(); pay()">`; ô `autocomplete` `name`/`tel`/`email`, SĐT `inputmode="tel"` + `prefixIcon="smartphone"`, email `type="email"`. Nút máy tính `type="submit" form="checkout-form"`; nút thanh tóm tắt dùng output `action` ⇒ `pay()`.
  - `pay()`: đang gửi ⇒ bỏ qua; có lỗi ⇒ focus ô lỗi đầu, dừng; gọi `createOrder({ holdId, customerName: name.trim(), phone: phone.trim(), email: email.trim() || null, returnUrl: returnUrlFor(location.origin) }, holdToken)`.
    - Thành công: `saveOrder({ orderId: o.id, holdId, holdToken, showtimeId: id, startsAt: o.showtime.startsAt })` rồi `redirect(o.payUrl)`; giữ trạng thái đang gửi (không bấm lại được). `payUrl` null ⇒ toast `danger` lỗi chung (`ERROR_KINDS.error.description`).
    - `window` phát `pageshow` có `persisted` (bấm Back từ cổng, trang về từ bfcache) ⇒ bỏ trạng thái đang gửi và tải lại lượt giữ (đi lại nhánh "Theo lượt giữ" ở trên).
    - `HOLD_EXPIRED`, `HOLD_NOT_FOUND`, `HOLD_FORBIDDEN` ⇒ `clearHold(id)` + hộp thoại hết giờ.
    - `VALIDATION_FAILED` ⇒ `fieldErrors`, focus ô lỗi đầu.
    - `SALES_CLOSED` ⇒ trạng thái ngừng bán.
    - Khác (`PAYMENT_GATEWAY_UNAVAILABLE`, `ORDER_PAYMENT_PENDING`, `NETWORK`, …) ⇒ toast `danger` `e.message`, bật lại nút.
  - Trạng thái trang: đang tải ⇒ `cb-skeleton` giữ khung 2 thẻ; suất 400/404 ⇒ `Không tìm thấy suất chiếu`; `salesStatus !== 'ON_SALE'` ⇒ ngừng bán (nút `Xem suất khác` → `/phim/<movieId>?ngay=`); lỗi khác ⇒ `cb-error-state` (`offline` khi `NETWORK`) + Thử lại.
  - Bố cục theo `d2-Checkout.dc.html`: `div.fl` cột dọc, `fl-head` (nút `fl-iconlink` `chevron-left` → `/suat/:id/chon-ghe`, `h1.fl-h2`, `fl-spacer`, đồng hồ); `main.fl-wrap > .fl-cols`: `form.fl-card` (h2 17/24px, 3 ô `size="lg"`, `fieldset` lựa chọn cổng viền `1.5px var(--brand-ink)` nền `--brand-soft` + `input type=radio checked`, ghi chú nền `--info-soft` icon `info`) và `aside.fl-card.fl-first-phone` (poster 56px theo `posterUrl`/tên, tên phim 17/22/700, tuổi + `formatLabel(format, language)`, `hr.fl-rule`, `dl.fl-dl` cụm/phòng/suất, `dl.fl-dl` dòng ghế, `Tổng cộng` 24/30/800, `div.fl-desk` nút primary lg block icon `lock`); `div.fl-phone` `cb-summary-bar` (ghế, tổng, đồng hồ, `actionLabel="Thanh toán"`, `[loading]` khi đang gửi).

- [ ] **Step 1: Test đỏ.**
  - `checkout.model.spec.ts`:
    - `normalizePhone`: `'+84 912 345 678'` ⇒ `'0912345678'`; `'0912.345.678'` ⇒ `'0912345678'`; `'84912345678'` ⇒ `'0912345678'`.
    - `validateCustomer`: rỗng ⇒ `{ name: 'Bạn nhập họ tên nhé', phone: 'Số điện thoại gồm 10 số, bắt đầu bằng 0' }`; tên 101 ký tự ⇒ `name: 'Họ tên tối đa 100 ký tự'`; `'0912 345 678'` hợp lệ; email `''` hợp lệ; email `'abc'` ⇒ `'Email chưa đúng dạng, ví dụ ban@email.com'`.
    - `fieldErrors`: `ApiError(400,'VALIDATION_FAILED','…',{fields:{customerName:'x', email:'y'}})` ⇒ `{ name: 'Bạn nhập họ tên nhé', email: 'Email chưa đúng dạng, ví dụ ban@email.com' }`.
    - `seatLines`: F8 (row 5, col 7) và F7 (row 5, col 6), VIP 95 000 ⇒ `[{label:'Ghế F7 · VIP', price:95000},{label:'Ghế F8 · VIP', …}]`; id lạ bị bỏ.
    - `returnUrlFor('http://may-xanh.localhost:4200')` ⇒ `'http://may-xanh.localhost:4200/don/{orderId}/xac-nhan'`.
  - `checkout.page.spec.ts` (`HttpTestingController`; `REDIRECT` = `vi.fn()`; `Router.navigate` spy; `localStorage.clear()`; `saveHold('s1', {holdId:'h1', holdToken:'t1', expiresAt})` trừ test đầu; giả `Date`):
    - `'không có lượt giữ thì về chọn ghế'` ⇒ `navigate(['/suat','s1','chon-ghe'], { replaceUrl: true })`, không gọi API giữ ghế.
    - `'tóm tắt đơn'`: hold `ACTIVE` `seatIds ['f7','f8']`, sơ đồ có F7/F8 VIP 95 000, suất 19:30 T7 12/12, `2D`/`SUB`, `Mây Xanh Quận 1`, `Phòng 3` ⇒ có `Ghế F7 · VIP`, `Ghế F8 · VIP`, `190.000 ₫`, `Thanh toán 190.000 ₫`, `19:30 · T7 · 12/12`, `2D · Phụ đề`.
    - `'đồng hồ theo giờ server'`: `clock.observe(new Date(Date.now() + 300_000).toUTCString())`; hold `expiresAt` = giờ server + 7 phút ⇒ `.cb-timer` có `07:00`.
    - `'lỗi form'`: bấm `Thanh toán 190.000 ₫` khi form trống ⇒ không có `POST /orders`; có `Bạn nhập họ tên nhé`, `Số điện thoại gồm 10 số, bắt đầu bằng 0`; `document.activeElement` là ô Họ tên; ô có `aria-invalid="true"`.
    - `'tạo đơn rồi chuyển sang cổng'`: nhập `Nguyễn Minh Anh`, `0912 345 678`, email trống, bấm ⇒ `POST /api/v1/booking/orders` header `X-Hold-Token: t1`, body `{ holdId:'h1', customerName:'Nguyễn Minh Anh', phone:'0912 345 678', email:null, returnUrl: location.origin + '/don/{orderId}/xac-nhan' }`; flush đơn `o1` (`payUrl 'http://localhost:18084/pay/PM1'`) ⇒ `redirect` gọi với URL đó; `loadOrder('o1')` có `holdToken 't1'`, `showtimeId 's1'`.
    - `'bấm 2 lần chỉ 1 đơn'`: bấm 2 lần trước khi flush ⇒ `httpMock.match({ method: 'POST', url: '/api/v1/booking/orders' }).length === 1`.
    - `'về từ bfcache thì bấm lại được'`: sau khi tạo đơn + `redirect`, phát `new PageTransitionEvent('pageshow', { persisted: true })` trên `window` ⇒ có lại `GET /holds/h1`; flush `CONVERTED` + đơn `PENDING_PAYMENT` ⇒ nút Thanh toán không `disabled`; bấm ⇒ có `POST /orders` mới.
    - `'Enter trong ô gửi form'`: phát sự kiện `submit` trên `form#checkout-form` (form hợp lệ) ⇒ có `POST /orders`.
    - `'410 thì hộp thoại hết giờ'`: flush 410 `HOLD_EXPIRED` ⇒ dialog `Hết thời gian giữ ghế`, không có nút `Đóng`; `loadHold('s1')` là `null`; bấm `Chọn lại` ⇒ `navigate(['/suat','s1','chon-ghe'])`.
    - `'cổng bận thì toast, bấm lại được'`: flush 502 `PAYMENT_GATEWAY_UNAVAILABLE` message `Cổng thanh toán đang bận, vui lòng thử lại` ⇒ toast đúng chữ; nút không `disabled`.
    - `'server báo sai SĐT'`: flush 400 `VALIDATION_FAILED` `details.fields.phone` ⇒ dưới ô SĐT có `Số điện thoại gồm 10 số, bắt đầu bằng 0`.
    - `'lượt giữ đã thành đơn chờ trả'`: hold `CONVERTED`; `saveOrder({orderId:'o1', holdId:'h1', …})`; `GET /orders/o1` trả `PENDING_PAYMENT`, `customerName 'Nguyễn Minh Anh'`, `phone '0912345678'`, `email null`, `paymentExpiresAt` = +12 phút ⇒ ô Họ tên có giá trị `Nguyễn Minh Anh`, `.cb-timer` có `12:00`.
    - `'lượt giữ đã thành đơn đã trả'`: như trên nhưng `PAID` ⇒ `navigate(['/don','o1','ve'], { replaceUrl: true })`.
    - `'lượt giữ hết hạn'`: hold `EXPIRED` ⇒ dialog hết giờ, `loadHold('s1')` null.
    - `'hết giờ trên trang'`: phát `expire` của `cb-hold-timer` đầu trang ⇒ dialog.
  - `app.routes.spec.ts`: `/suat/s1/thanh-toan` mở `CheckoutPage`.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `npx ng build booking-web --configuration development` không lỗi.
- [ ] **Step 5: Playwright MCP** (`npm run start:booking`, backend Task 3 đang chạy): chọn 2 ghế VIP ở suất còn trống của ngày mai, `Tiếp tục`.
  - **390×844** và **1440×900**: so `04-thanh-toan.phone.png`, `.desktop.png` cả khung (đầu trang + đồng hồ, form, khối cổng, ghi chú, tóm tắt, thanh tóm tắt dính đáy ở điện thoại), sửa chênh lệch.
  - Đồng hồ chạy tiếp từ màn 3 (không về 10:00). `Quay lại chọn ghế` ⇒ màn 3 với 2 ghế vẫn của tôi.
  - Bàn phím: Tab qua nút về → 3 ô → lựa chọn cổng → nút Thanh toán; Enter trong ô SĐT gửi form. Lỗi form đọc được (`aria-describedby`).
  - Tương phản: chữ form, gợi ý, lỗi, tóm tắt, ghi chú ⇒ đạt AA. Không tràn ngang ở 390.
  - Điền hợp lệ, `Thanh toán` ⇒ chuyển sang cổng (`localhost:18084/pay/…`) đúng `Mã đơn` + `Vé xem phim · 2 ghế`. Bấm Back của trình duyệt ⇒ màn 4 (lượt giữ `CONVERTED`): điền sẵn, đồng hồ theo hạn thanh toán; `Thanh toán` lần nữa ⇒ cùng `paymentId`.
  - Dừng dev server.
- [ ] **Step 6:** Tích mục 4 trong `PROGRESS.md`, ghi chênh lệch còn lại; quyết định: route `/suat/:id/thanh-toan`; chữ lỗi form tự đặt.
- [ ] **Step 7:** Commit `Màn 4 Thông tin & thanh toán: tóm tắt từ lượt giữ, form có kiểm, tạo đơn rồi chuyển sang cổng, quay lui từ cổng vẫn trả tiếp`.

### Task 7: Màn 5 — Đang xác nhận

**Files:**
- Create `projects/booking-web/src/app/shared/order-poller.ts`, `order-poller.spec.ts`
- Create `projects/booking-web/src/app/pages/confirm/confirm.page.ts`, `confirm.page.html`, `confirm.page.css`, `confirm.page.spec.ts`
- Modify `projects/booking-web/src/app/app.routes.ts` (thêm `don/:id/xac-nhan`), `app.routes.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 4 (`BookingApi.getOrder`, `loadOrder`, `orderStep`, `orderLink`, `NO_ACCESS`), `TenantStore.tenant`, ui (`CinemaLogoComponent`, `IconDirective`, `ButtonComponent`, `EmptyStateComponent`, `formatVND`, `formatTime`).
- Produces (`order-poller.ts`):
  - `interface PollTiming { poll: number; latePoll: number; late: number }`; `POLL_TIMING = new InjectionToken<PollTiming>('POLL_TIMING', { providedIn: 'root', factory: () => ({ poll: 2000, latePoll: 5000, late: 30_000 }) })`.
  - `class OrderPoller` (class thường, không DI): `constructor(fetch: () => Promise<OrderView>, timing: PollTiming, on: { order(o: OrderView): void; denied(): void; late(): void })`; `start()` — hỏi ngay, hẹn `late` sau `timing.late`; mỗi lần trả về thì gọi `on.order` rồi (nếu chưa `stop`) hẹn lần sau `poll` (trước khi trễ) hoặc `latePoll` (sau); lỗi `ApiError` 403/404 ⇒ `on.denied()` + dừng; lỗi khác ⇒ hẹn lần sau như thường; không bao giờ 2 lời gọi cùng lúc. `pause()` — huỷ hẹn lần sau (lời gọi đang chạy vẫn chạy). `resume()` — không có lời gọi đang chạy và chưa dừng ⇒ hỏi ngay. `stop()` — huỷ mọi hẹn, bỏ qua kết quả về sau.
- Produces `ConfirmPage` (`app-confirm-page`), input `id` (đơn).
  - `loadOrder(id)` không có ⇒ trạng thái không mở được (`NO_ACCESS`, nút → `/tra-cuu`).
  - `OrderPoller` với `fetch = getOrder(id, holdToken)`; `order` ⇒ bước `ticket`/`failed` ⇒ `poller.stop()` + `navigate(orderLink(id, step), { replaceUrl: true })`, bước `wait` ⇒ lưu đơn để hiện; `denied` ⇒ không mở được; `late` ⇒ signal `late`.
  - `document` `visibilitychange`: ẩn ⇒ `pause()`, hiện ⇒ `resume()`. Huỷ màn ⇒ `stop()` + gỡ listener.
  - Bố cục theo `d2-Confirming.dc.html`: `fl-head` có `cb-cinema-logo` (`tenant.name`, `logoUrl`, `size="sm"`); khối 440px giữa; thẻ là `section.fl-card` (không phải link như bản mẫu) `role="status"` `aria-live="polite"`: `span.fl-badge-icon` (thường: nền `--brand-soft`, icon `loader-circle` class `cb-spin`; trễ: nền `--warning-soft`, icon `hourglass`), `h1.fl-h2` 20/26px, `p.fl-p`; `dl.fl-dl` (viền trên `1px dashed var(--line-strong)`) chỉ hiện khi đã có đơn: `Mã đơn` (mono 600, letter-spacing 0.04em), `Phim`, `Ghế` (`seats.map(label).join(', ')`), `Số tiền`. Khi trễ: nút secondary lg block icon `search` `Tra cứu vé bằng mã đơn` → `/tra-cuu` với `queryParams { ma: code }` (khi đã biết mã).

- [ ] **Step 1: Test đỏ.**
  - `order-poller.spec.ts` (`vi.useFakeTimers()`, `fetch` là `vi.fn()` trả promise điều khiển được, timing `{poll: 2000, latePoll: 5000, late: 30000}`):
    - `'hỏi ngay rồi mỗi 2 giây'`: `start()` ⇒ 1 lần; resolve; tiến 1 999 ⇒ vẫn 1; tiến 1 ⇒ 2.
    - `'không chồng lời gọi'`: lời gọi đầu chưa resolve, tiến 20 000 ⇒ vẫn 1 lần.
    - `'sau 30 giây đổi lời và giãn ra 5 giây'`: resolve đều; tiến tới 30 000 ⇒ `late` gọi đúng 1 lần; sau đó khoảng giữa 2 lần gọi là 5 000.
    - `'lỗi mạng hỏi tiếp, 403 dừng'`: reject `ApiError(0,'NETWORK',…)` ⇒ 2 000 sau hỏi lại; reject `ApiError(403,'HOLD_FORBIDDEN',…)` ⇒ `denied` 1 lần, tiến 60 000 không hỏi thêm.
    - `'pause rồi resume'`: `pause()` sau lần 1, tiến 10 000 ⇒ không hỏi; `resume()` ⇒ hỏi ngay.
    - `'stop bỏ kết quả về muộn'`: `stop()` khi đang chờ; resolve ⇒ `order` không được gọi; không hẹn gì thêm.
  - `confirm.page.spec.ts` (timer thật; `POLL_TIMING` mặc định của spec `{poll: 20, latePoll: 20, late: 60_000}`, riêng test `'quá 30 giây'` dùng `{poll: 60_000, latePoll: 60_000, late: 30}` để chỉ có 1 request; `saveOrder({orderId:'o1', holdToken:'t1', …})` trừ test đầu):
    - `'không có đơn đã lưu'` ⇒ chữ `Không mở được đơn trên trình duyệt này`, nút `Tra cứu vé` trỏ `/tra-cuu`; không có request.
    - `'đang chờ'`: request `GET /api/v1/booking/orders/o1` header `X-Hold-Token: t1`; flush `PENDING_PAYMENT` (code `MX-7K3Q9P`, phim `Hành Tinh Cuối Cùng` 19:30, ghế F7, F8, 190 000) ⇒ `Đang xác nhận thanh toán…`, `MX-7K3Q9P`, `Hành Tinh Cuối Cùng · 19:30`, `F7, F8`, `190.000 ₫`; thẻ `role="status"`.
    - `'PAID thì sang vé'` ⇒ `navigate(['/don','o1','ve'], { replaceUrl: true })`; `'CANCELLED thì sang thất bại'` ⇒ `['/don','o1','that-bai']`.
    - `'quá 30 giây'`: flush `PENDING_PAYMENT`, chờ 60 ms ⇒ `Thanh toán đang được xác nhận`, nút `Tra cứu vé bằng mã đơn` có `href` `/tra-cuu?ma=MX-7K3Q9P`.
    - `'403 thì không mở được'` ⇒ chữ `NO_ACCESS.title`, sau đó không còn request.
    - `'tab ẩn thì dừng hỏi'`: flush lần đầu, `Object.defineProperty(document, 'visibilityState', { value: 'hidden', configurable: true })` + phát `visibilitychange` ⇒ trong 100 ms không có request mới; đổi về `visible` + phát ⇒ có request ngay.
  - `app.routes.spec.ts`: `/don/o1/xac-nhan` mở `ConfirmPage`.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Playwright MCP:** đi từ màn 4 tới cổng, bấm `Thanh toán thành công` ⇒ về `/don/<id>/xac-nhan` rồi tự sang `/don/<id>/ve` (trang tạm của Task 4). Để chụp màn 5: tạo đơn mới, `browser_run_code_unsafe` đặt `page.route('**/api/v1/booking/orders/*', …)` trả body đơn thật nhưng `status: 'PENDING_PAYMENT'`, rồi mở `/don/<id>/xac-nhan` ⇒ so `05-dang-xac-nhan.phone.png` (390) và `.desktop.png` (1440); chờ 31 s ⇒ so `05-dang-xac-nhan.qua-30-giay.phone.png`. Gỡ route ⇒ trong ≤ 5 s sang `/ve`. Bấm `Thanh toán thất bại` ở một đơn khác ⇒ sang `/don/<id>/that-bai`. Tương phản chữ thẻ ⇒ đạt AA. Dừng dev server.
- [ ] **Step 6:** Tích mục 5 trong `PROGRESS.md`; ghi: hỏi lặp 2 s → 5 s sau 30 s, dừng khi tab ẩn; ảnh màn 5 chụp bằng route giả vì đơn thật xác nhận gần như ngay.
- [ ] **Step 7:** Commit `Màn 5 Đang xác nhận: hỏi trạng thái đơn (2 giây, giãn 5 giây sau 30 giây, dừng khi tab ẩn), đổi lời khi trễ, chuyển sang vé hoặc thất bại`.

### Task 8: Màn 6 — Vé điện tử (+ tách vé, Lưu vé)

**Files:**
- Create `projects/booking-web/src/app/pages/ticket/ticket.model.ts`, `ticket.model.spec.ts`, `ticket-image.ts`, `ticket-image.spec.ts`, `ticket.page.ts`, `ticket.page.html`, `ticket.page.css`, `ticket.page.spec.ts`
- Modify `projects/booking-web/src/app/app.routes.ts` (thay trang tạm `don/:id/ve`), `app.routes.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 4, Task 5 (`TicketCardComponent`, `TicketCardData`, `qrModules`), `formatLabel` (4a), `TenantStore`, ui (`PosterComponent`, `CinemaLogoComponent`, `ButtonComponent`, `IconDirective`, `EmptyStateComponent`, `ErrorStateComponent`, `SkeletonComponent`, `ToastService`, `toRating`, `formatDayLabel`, `formatDateKey`, `vnDateKey`, `formatTime`, `formatVND`), `PlaceholderPage`.
- Produces (`ticket.model.ts`):
  - `ticketDate(iso: string): string` — giờ VN, luôn thứ viết tắt: `'2026-12-12T12:30:00Z'` ⇒ `'T7 · 12/12/2026'`.
  - `ticketCards(o: OrderView, cinema: string, split: boolean): TicketCardData[]`:
    - Gộp (`split` false hoặc chỉ 1 vé): 1 thẻ `{ cinema, cluster: o.showtime.cinemaName, movie: o.showtime.movieTitle, rating: ageRating ? toRating(ageRating) : undefined, format: format ? formatLabel(format, language ?? '') : undefined, room: roomName, seats: o.seats.map(s => s.label), date: ticketDate(startsAt), time: formatTime(new Date(startsAt)), total: o.amount, code: o.code, qrValue: o.qr ?? undefined }`.
    - Tách: mỗi `o.tickets[i]` một thẻ: `seats: [seatLabel]`, `total` = `price` của ghế cùng nhãn trong `o.seats`, `qrValue: ticket.qr ?? undefined`, `page: i + 1`, `pages: n`; còn lại như gộp.
- Produces (`ticket-image.ts`):
  - `ticketImageLines(d: TicketCardData): string[]` ⇒ `[cinema + (cluster ? ' · ' + cluster : ''), movie + (rating ? ' · ' + rating : ''), format?, 'Ghế ' + seats.join(', '), date + ' · ' + time, room, 'Tổng tiền ' + formatVND(total), 'Mã đơn ' + code]` (bỏ dòng `format` khi không có).
  - `TicketImage` (`providedIn: 'root'`): `save(d: TicketCardData, fileName: string): Promise<void>` — chờ `document.fonts.ready`, vẽ `<canvas>` rộng 720 px nền trắng chữ đen (`Plus Jakarta Sans`): các dòng trên + QR từ `qrModules(d.qrValue ?? d.code)` (lề 2 ô, nền trắng); `toBlob('image/png')` ⇒ `a[download=fileName]` bấm, rồi `URL.revokeObjectURL`. Lỗi ⇒ ném.
- Produces `TicketPage` (`app-ticket-page`), input `id` (đơn).
  - `loadOrder(id)` không có ⇒ không mở được (`NO_ACCESS`). Có ⇒ `getOrder`:
    - `PAID` ⇒ vé. `orderStep` = `wait` ⇒ `navigate(['/don', id, 'xac-nhan'], { replaceUrl: true })`; `failed` ⇒ `['/don', id, 'that-bai']` (replace).
    - `PAID_NO_SEAT`, `REFUNDED` ⇒ `app-placeholder-page kind="todo" title="Không giữ được ghế" step="4c"` (màn 8 ở 4c).
    - 403/404 ⇒ không mở được; `NETWORK` ⇒ `cb-error-state kind="offline"` + Thử lại; lỗi khác ⇒ `kind="error"` + Thử lại.
  - Signal `split` (mặc định false); `cards = ticketCards(order, tenant.name, split)`.
  - `Lưu vé` của thẻ ⇒ `ticketImage.save(card, tên)`, tên `ve-${code}.png` khi gộp, `ve-${code}-${seat}.png` khi tách; lỗi ⇒ toast `danger` (chữ ở Global Constraints).
  - Bố cục theo `d2-Ticket.dc.html`: `section.fl-hero` (`fl-backdrop` `cb-poster` theo `posterUrl`/tên phim, `fl-fade`); `fl-head` (`cb-cinema-logo` sm, `fl-spacer`, `a.fl-link` `Tra cứu vé` → `/tra-cuu`, min-height 44px); `.fl-cols` (padding `16px 0 40px`): cột trái (`fl-badge-icon` nền `--success-soft` icon `circle-check` 30, `h1.fl-display`, các câu theo số ghế, nút tách/gộp là `button type="button"` dáng `fl-link`, nút secondary lg icon `arrow-left` `Về trang chủ rạp` → `/` `queryParams { cum: cinemaId }`), cột phải canh giữa: gộp ⇒ 1 `cb-ticket-card`; tách ⇒ dải cuộn ngang `scroll-snap-type: x mandatory`, `role="region"`, `aria-label="Các vé, lướt ngang để xem"`, `tabindex="0"`, mỗi thẻ `scroll-snap-align: center`.
  - Đang tải ⇒ `cb-skeleton` giữ khung thẻ vé.

- [ ] **Step 1: Test đỏ.**
  - `ticket.model.spec.ts` (đơn mẫu: `MX-7K3Q9P`, `PAID`, 190 000, `qr 'O.x'`, suất `2026-12-12T12:30:00Z` `Mây Xanh Quận 1` `Phòng 3` `2D`/`SUB`/`T13`, ghế F7, F8 VIP 95 000, vé F7 `qr 'T.7'`, F8 `qr 'T.8'`):
    - `ticketDate('2026-12-12T12:30:00Z') === 'T7 · 12/12/2026'`; `ticketDate('2026-12-12T17:15:00Z') === 'CN · 13/12/2026'`.
    - `'gộp'`: 1 thẻ đúng toàn bộ trường (`format '2D · Phụ đề'`, `rating 'T13'`, `seats ['F7','F8']`, `time '19:30'`, `qrValue 'O.x'`, không có `page`).
    - `'tách'`: 2 thẻ; thẻ 2 có `seats ['F8']`, `total 95000`, `qrValue 'T.8'`, `page 2`, `pages 2`.
    - `'thiếu snapshot'`: `format`, `language`, `ageRating`, `posterUrl` null ⇒ `format` và `rating` là `undefined`.
  - `ticket-image.spec.ts`: `ticketImageLines(thẻ gộp)` ⇒ `['Rạp Mây Xanh · Mây Xanh Quận 1', 'Hành Tinh Cuối Cùng · T13', '2D · Phụ đề', 'Ghế F7, F8', 'T7 · 12/12/2026 · 19:30', 'Phòng 3', 'Tổng tiền 190.000 ₫', 'Mã đơn MX-7K3Q9P']`; không có `format` ⇒ mảng 7 phần tử.
  - `ticket.page.spec.ts` (`TicketImage` thay bằng `{ save: vi.fn().mockResolvedValue(undefined) }`; `TenantStore` giả tên `Rạp Mây Xanh`):
    - `'vé đã trả'`: `Đặt vé thành công`, `Một mã dùng cho cả 2 ghế`, nút `Tách thành 2 vé`, đúng 1 `cb-ticket-card`; `Về trang chủ rạp` có `href` `/?cum=<cinemaId>`; `Tra cứu vé` trỏ `/tra-cuu`.
    - `'tách rồi gộp'`: bấm `Tách thành 2 vé` ⇒ 2 `cb-ticket-card`, có `Mỗi vé một mã QR cho từng ghế — lướt ngang để xem từng vé.`, nút `Gộp thành 1 mã`; bấm ⇒ lại 1 thẻ.
    - `'một ghế'`: đơn 1 ghế ⇒ không có `Tách thành`, không có `Một mã dùng cho cả`.
    - `'Lưu vé'`: bấm `Lưu vé` ⇒ `save` gọi với thẻ gộp và `'ve-MX-7K3Q9P.png'`; khi tách, thẻ F8 ⇒ `'ve-MX-7K3Q9P-F8.png'`; `save` reject ⇒ toast `Không lưu được vé. Bạn chụp màn hình vé thay thế nhé.`
    - `'đơn chưa trả thì sang xác nhận'`: `PENDING_PAYMENT` ⇒ `navigate(['/don','o1','xac-nhan'], { replaceUrl: true })`; `EXPIRED` ⇒ `['/don','o1','that-bai']`.
    - `'không giữ được ghế'`: `PAID_NO_SEAT` ⇒ có `Không giữ được ghế`.
    - `'không có đơn đã lưu'` ⇒ `Không mở được đơn trên trình duyệt này`.
    - `'suất cũ không lộ null'`: đơn thiếu snapshot ⇒ `textContent` không chứa `null`, `undefined`.
  - `app.routes.spec.ts`: `/don/o1/ve` mở `TicketPage`.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Playwright MCP** (đơn đã trả ở suất mở **sau** bản vá. Tìm suất: `cd ~/Workspace/cinema-booking/cinema-be && docker compose exec postgres psql -U postgres -d cinema -c "select showtime_id, starts_at from booking.showtime_state where format is not null and starts_at > now() order by starts_at limit 3"`. Rỗng thì `npm run seed:dev` (seed tạo nốt suất còn thiếu của 7 ngày tới) rồi hỏi lại; vẫn rỗng thì dừng, báo người dùng):
  - **390×844** và **1440×900** `/don/<id>/ve`: so `06-ve-dien-tu.phone.png`, `.desktop.png` (hero poster mờ, cột chữ, thẻ vé, QR to nền trắng), sửa chênh lệch.
  - Tách: 2 thẻ lướt ngang (cuộn bằng phím mũi tên khi dải có focus), chấm đúng trang; gộp lại.
  - `Lưu vé`: `browser_run_code_unsafe` chờ `page.waitForEvent('download')` ⇒ tên `ve-<mã>.png`, kích thước > 10 KB, 8 byte đầu là chữ ký PNG; mở ảnh xem bằng `sips -Z 1100` ⇒ đủ dòng chữ + QR.
  - Đơn ở suất mở trước bản vá: không có `null`, poster vẽ theo tên.
  - Tương phản: `.cb-ticket__meta`, `.cb-ticket__grid dt/dd`, chữ cột trái ⇒ đạt AA. Không tràn ngang ở 390. Dừng dev server.
- [ ] **Step 6:** Tích mục 6 trong `PROGRESS.md`; ghi: chữ tự đặt (tách/gộp, lưu lỗi, không mở được đơn); "tăng độ sáng màn hình khi mở vé" web không làm được; giải mã QR thật kiểm ở bước 5 (Soát vé); phiên bản `qrcode-generator`.
- [ ] **Step 7:** Commit `Màn 6 Vé điện tử: một QR cho cả đơn hoặc tách từng vé, Lưu vé thành ảnh PNG, chuyển hướng theo trạng thái đơn`.

### Task 9: Vòng trọn trên trình duyệt, kiểm tổng, PR

**Files:** Modify `PROGRESS.md`

- [ ] **Step 1: Vòng trọn** ở 390×844, `http://may-xanh.localhost:4200`: Trang chủ → phim → suất mở sau bản vá → giữ 2 ghế → `Tiếp tục` → màn 4 → `Thanh toán` → cổng → `Thanh toán thành công` → màn 5 → màn 6. `curl` `GET /api/v1/booking/orders/<id>` (header `X-Tenant`, `X-Hold-Token` đọc từ `localStorage`) ⇒ `PAID`, `qr` có. Tab thứ hai mở màn 3 cùng suất ⇒ 2 ghế thành "đã bán".
- [ ] **Step 2: Ca biên trên trình duyệt:**
  - Cổng `Hủy và quay về rạp` ⇒ màn 5 ⇒ `/that-bai` (trang tạm 4c); quay lại màn 3 ⇒ 2 ghế vẫn của tôi (lượt giữ được trả lại vì còn hạn).
  - Hết giờ ở màn 4: `page.clock.install()`, tải lại màn 4, `page.clock.fastForward('10:01')` ⇒ hộp thoại hết giờ; `Chọn lại` ⇒ màn 3 không còn ghế của tôi.
  - Mở `/don/<id>/ve` trong browser context mới (không có `localStorage`) ⇒ `Không mở được đơn trên trình duyệt này`, `Tra cứu vé` → trang tạm 4c.
  - Rạp Hải Đăng (`hai-dang.localhost:4200`) màn 4 + 6 ở 390 ⇒ `--brand` là `#d93b0c` trên nút và viền lựa chọn cổng.
  - `/_ds` mục Vé điện tử: tương phản đạt AA.
- [ ] **Step 3:** `PROGRESS.md`: ghi vòng trọn + ca biên, các quyết định (`{orderId}` trong `returnUrl`; email không bắt buộc ở backend; chụp thông tin phim lúc mở bán, suất cũ để null; bản sao token/phông trong payment-mock).
- [ ] **Step 4:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh.
- [ ] **Step 5:** Commit `PROGRESS: vòng đặt vé trọn màn 1–6 trên backend thật`. Push nhánh, mở PR base `main` tiêu đề `Bước 4b: booking-web màn 4–6 (thanh toán, xác nhận, vé điện tử)`; mô tả: tóm tắt theo task, kết quả kiểm, bảng So màn với API, dòng **"Phụ thuộc DungTran1504/cinema-be#<số PR Task 3> (merge trước)"**, minor để sau. Không ghi mật khẩu. Xem CI một lần. Không merge.
- [ ] **Step 6:** `docker compose --profile apps stop` trong `cinema-be` (giữ container). Báo người dùng Docker Desktop vẫn mở. Cập nhật HANDOFF mục 5 + mục 7 (việc tiếp theo: kế hoạch 4c — màn 7–10, giới hạn tốc độ tra cứu, cờ bán online).
