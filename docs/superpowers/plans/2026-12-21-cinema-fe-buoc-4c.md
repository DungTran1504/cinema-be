# cinema-fe bước 4c (booking-web màn 7–10, tra cứu, bán online) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Đủ các nhánh rẽ của luồng khách trên backend thật: màn 7 Thanh toán thất bại / đã hủy, màn 8 Không giữ được ghế, màn 9 Tra cứu vé (có giới hạn tốc độ), màn 10 Trạng thái đặc biệt (ngừng bán, hết vé, tạm ngưng bán online, không tìm thấy rạp, lỗi mạng), cùng các chỗ hở còn lại của 4b: khôi phục đơn khi mất `cb-order`, đổi ghế khi đơn đang chờ trả.

**Architecture:**
- `cinema-be` (1 PR, merge trước PR FE): cờ `onlineSalesEnabled` ở cài đặt rạp (core-api → đồng bộ sang booking-service, chỉ chặn giữ ghế + tạo đơn online); khách tự hủy đơn chờ trả (`POST /orders/{id}/cancel`, hủy ở payment-mock trước rồi trả ghế về lượt giữ); giới hạn tra cứu theo IP bằng Redis; `OrderView` thêm `paymentStatus`, `refundedAt`; `HoldResult` thêm `orderId`.
- booking-web: màn 7 ở `/don/:id/that-bai` (đọc `cb-order`, hỏi đơn + lượt giữ); màn 8 là một trạng thái của `/don/:id/ve` (component riêng); màn 9 ở `/tra-cuu` (kết quả để trong `sessionStorage` để mở vé không cần token); màn 10: trang `khong-tim-thay-rap` / `rap-tam-ngung` dựng theo `d2-Special`, guard chặn các màn mua vé khi rạp tắt bán online, hết vé và lỗi mạng hiện trong màn. Phần tính toán là hàm thuần có test.

**Tech Stack:** Angular 21.2 (zoneless, signals), Vitest + jsdom + `HttpTestingController`; Java 21 + Spring Boot + Flyway + Testcontainers + Redis; Docker Compose (Jib build image); Playwright MCP.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.5 (Tra cứu dựng thẳng vé từ kết quả), §5.8, §5.9, §5.10 (dòng "Bật/tắt bán online + màn 10", dòng "Tra cứu vé không giới hạn tốc độ"). Nguồn giao diện (trong `cinema-fe/docs/design/`):
- `screens/SCREENS.md` dòng 7, 8, 9, 10; `screens/source/d2-PayFailed*.dc.html` (props `reason`, `expired`), `d2-PaidNoSeat*.dc.html`, `d2-Lookup*.dc.html`, `d2-Special*.dc.html` (prop `kind`), `flow.css`.
- Ảnh: `screens/booking-web/07-thanh-toan-that-bai.{phone,desktop}.png`, `07-da-huy-het-gio.phone.png`, `08-khong-giu-duoc-ghe.{phone,desktop}.png`, `09-tra-cuu-ve.{phone,desktop}.png`, `10-khong-tim-thay-rap.{phone,desktop}.png`, `10-rap-tam-ngung.phone.png`, `10-suat-ngung-ban.phone.png`, `10-suat-het-ve.phone.png`, `10-loi-mang.phone.png`.
- `INTERACTIONS.md` §4 ("Thất bại: còn thời gian giữ ghế → Thử thanh toán lại; hết → Chọn lại ghế"); brief `reference/specs/2026-12-07-cinema-booking-ui-ux-brief.md` dòng 143–146.

## So màn với API (§5.10)

Đã so 21/12 với code `cinema-be` (main `6020cdf`).

| Màn | Hiển thị | Nguồn (endpoint → trường) | Kết quả |
|---|---|---|---|
| 7 | Mã đơn, `Suất` (phim · giờ), `Số tiền`, ghế `F7, F8` | `GET /booking/orders/{id}` (`X-Hold-Token` từ `cb-order`) → `code, showtime.movieTitle/startsAt, amount, seats[].label` | OK (đơn `CANCELLED`/`EXPIRED` vẫn xem được bằng token) |
| 7 | `reason` thất bại hay khách hủy | Cả hai đều `status = CANCELLED`; lý do chỉ nằm ở `payment.status` / `order_event.note`, không trả ra | **Thiếu nhỏ** ⇒ Task 3: `OrderView.paymentStatus` |
| 7 | Đơn quá hạn thanh toán | `status = EXPIRED` (đối soát hết hạn, lượt giữ `EXPIRED`) | OK. Thiết kế không có biến thể này ⇒ chữ tự đặt |
| 7 | Ghế còn giữ + đồng hồ | `GET /booking/holds/{holdId}` → `status ACTIVE, expiresAt, seatIds` (`OrderFinalizer.cancelToHold` trả lượt giữ về `ACTIVE`, giữ hạn cũ, nếu còn hạn) | OK |
| 7 | `Thử thanh toán lại` | `POST /booking/orders` với lượt giữ `ACTIVE` ⇒ đơn mới (đơn cũ `CANCELLED` không chặn) | OK, đi qua màn 4 |
| 4, 7 | Đơn mới nhất của lượt giữ khi mất `cb-order` (mất phản hồi `createOrder` rồi tải lại) | `HoldResult` không có mã đơn. `POST /orders` lặp lại trả đúng đơn chờ trả, nhưng `CustomerInfo.validate()` chạy trước nên phải gửi lại họ tên + SĐT hợp lệ | **Thiếu nhỏ** ⇒ Task 3: `HoldResult.orderId` (cần chốt, câu 2) |
| 3, 4 | `Quay lại chọn ghế` khi đơn đang chờ trả | Không có API khách hủy đơn; payment-mock không có API hủy cho merchant. Hiện màn 3 thấy lượt giữ `CONVERTED` ⇒ xoá `cb-hold`, ghế hiện "người khác đang giữ" tới khi đơn hết hạn 15 phút | **Thiếu lớn (tính năng mới)** ⇒ Task 2 + Task 10, cần chốt (câu 1) |
| 8 | Lời xin lỗi, ghế, số tiền, mã đơn, `StatusBadge refunded` | `OrderView.status` (`PAID_NO_SEAT` → `REFUNDED` khi hoàn xong), `seats, amount, code` | OK |
| 8 | `Hoàn lúc 19:24 · 12/12/2026` | không có | **Thiếu nhỏ** ⇒ Task 3: `OrderView.refundedAt` (= `orders.updated_at` khi `REFUNDED`, trạng thái cuối) |
| 8 | `Xem suất khác` (→ trang phim) | `OrderView.showtime` không có `movieId`; `showtime_state` cũng không lưu | Không sửa backend: `GET /core/public/showtimes/{id}` → `movie.id` (trả cả suất `CLOSED`); 404 (suất đã hủy) ⇒ về trang chủ theo cụm + ngày |
| 9 | Tra cứu mã đơn + SĐT | `POST /booking/tickets/lookup {code, phone}` → `OrderView` đủ `qr`, `tickets` (mã `trim().toUpperCase()`, SĐT `PhoneNumbers.normalize`) | OK |
| 9 | Thẻ kết quả: poster, tên, tuổi, `cụm · phòng · 2D Phụ đề`, `19:30 · T7 · 12/12/2026`, trạng thái đơn | `OrderView.showtime.*` (snapshot 4b), `status` | OK (suất mở trước 4b thiếu snapshot ⇒ bỏ phần đó) |
| 9 | Dòng ghế `Ghế F7 · VIP · 95.000 ₫` + `Đã soát`/`Chưa soát` | `seats[].label/type/price` + `tickets[].seatLabel/status` (`VALID`/`USED`/`VOID`) | OK |
| 9 | `Mở vé` (QR) | `OrderView.qr`, `tickets[].qr` (chỉ có khi `PAID`) | OK |
| 9 | Giới hạn tốc độ | `TicketLookupController` `permitAll`, không giới hạn | **Thiếu nhỏ, đã chốt ở spec §5.10** ⇒ Task 3 |
| 10 | Rạp tạm ngưng bán online | `TenantInfo`, `SettingsView`, `TenantSyncPayload`, `tenant_ref` không có cờ | **Thiếu nhỏ, đã chốt ở spec §5.10** ⇒ Task 1 |
| 10 | Rạp bị nền tảng khóa | `TenantFilter` trả 403 `TENANT_LOCKED` cho **mọi** lời gọi công khai (kể cả tra cứu) | OK: dùng khung tạm ngưng, bỏ nút Tra cứu |
| 10 | Không tìm thấy rạp | 404 `TENANT_NOT_FOUND`; slug sai dạng ⇒ FE không gọi API | OK |
| 10 | Ngừng bán | `SeatMapSnapshot.salesStatus`, lỗi `SALES_CLOSED` | OK (đã có từ 4a) |
| 10 | Hết vé + `Còn vé hôm nay` | `GET /booking/showtimes/{id}/seats` (không ghế `AVAILABLE`) + `/public/showtimes?cinemaId&date&movieId` + `availability` (màn 3 đã tải cho hàng chip) | OK |
| 10 | Lỗi mạng | `ApiError.code = 'NETWORK'` | OK |

**Cần người dùng chốt trước khi chạy** (đề xuất mặc định đã viết vào các task):
1. **Khách tự hủy đơn để đổi ghế (Task 2, Task 10):** spec §5.10 coi tính năng mới là thiếu lớn, phải hỏi. Đề xuất **làm trong 4c**: không có nó, nút `Quay lại chọn ghế` ở màn 4 (đơn đã tạo) dẫn tới ngõ cụt 15 phút. Không đồng ý ⇒ bỏ Task 2; Task 10 chỉ còn nút `Tiếp tục thanh toán` và câu mô tả thay ở Global Constraints; bỏ Review Focus 5.
2. **Khôi phục khi mất `cb-order` (Task 3, Task 7):** đề xuất **B: `HoldResult.orderId`**, FE tự tìm lại đơn, điền sẵn + khoá ô như đơn đã lưu. Phương án A (không sửa backend): lượt giữ `CONVERTED` mà không có đơn đã lưu ⇒ hiện form trống, bỏ đồng hồ, dòng gợi ý "nhập lại thông tin"; bấm Thanh toán thì `POST /orders` trả đúng đơn cũ (thông tin mới gõ bị bỏ qua). Chọn A ⇒ bỏ phần `orderId` ở Task 3; Task 7 dùng `findOrderByHold` làm nguồn duy nhất.
3. **Phạm vi tạm ngưng bán online (Task 5):** đề xuất thay **cả màn 1–4** bằng trang `Rạp tạm ngưng bán vé online` như `d2-Special`; tra cứu và các màn `/don/:id/*` vẫn mở. Khác: vẫn hiện lịch chiếu, chỉ chặn ở bước giữ ghế.
4. **Mức giới hạn tra cứu (Task 3):** đề xuất 10 lần/phút/IP, Redis lỗi thì cho qua, miễn trừ theo `cinema.ratelimit.exempt-cidrs` (cùng cách `HoldRateLimiter`).

## Global Constraints

- **Nhánh:**
  - `cinema-be` (Task 1–3, 1 PR): `cd ~/Workspace/cinema-booking/cinema-be && git fetch origin && git switch -c feat/buoc-4c-ban-online-tra-cuu --no-track origin/main`. File chưa theo dõi (`docs/design-handoff*`, `docs/experiments/raw/*`): để nguyên, chỉ `git add` đúng file.
  - `cinema-fe` (Task 4–11): chỉ bắt đầu khi PR minor 4b (`fix/buoc-4b-minor`: ô người nhận readonly, kiểm `payUrl`, khung xương khi chuyển màn, `role="img"` chấm vé, tên phim dài trong ảnh Lưu vé, 3 nit) đã merge — kiểm `git log origin/main --oneline -5`; chưa merge thì hỏi người dùng. `cd ~/Workspace/cinema-booking/cinema-fe && git fetch origin && git switch -c feat/buoc-4c-trang-thai-tra-cuu --no-track origin/main`. PR FE ghi "Phụ thuộc DungTran1504/cinema-be#<số> (merge trước)".
  - Java: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`. Dùng `npx ng` (không dùng `ng` toàn cục).
- Git: commit tiếng Việt, kết thúc bằng `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, mô tả kết thúc bằng `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Xem CI một lần. **Không bao giờ merge** (chỉ người dùng nói "duyệt"/"merge"). GitHub trả 500 khi tạo PR thì báo người dùng mở tay bằng link `pull/new/<nhánh>`.
- Comment code tiếng Việt, ít, ngắn. TDD: test đỏ trước. Unit test FE không cần backend (`HttpTestingController`). Test tiền viết `'190.000\u00a0₫'`.
- Màu, chữ, khoảng cách: chỉ token (`var(--…)`). Style viết thẳng trong `.dc.html` chuyển vào CSS của trang; px khớp `--space-*` thì dùng token, kích thước bố cục khác (440px, 460px, 480px, 56px…) chép nguyên. Giữ DOM, class `cb-*`, `fl-*` và chữ của `.dc.html`. Không đặt `data-theme` trên `.fl` (quyết định 4a: che màu rạp).
- **Route** (booking-web): `don/:id/that-bai` → `FailedPage` (7); `don/:id/ve` gồm trạng thái màn 8; `tra-cuu` (`?ma=`) → `LookupPage` (9); `khong-tim-thay-rap`, `rap-tam-ngung` → `SpecialPage` (10, ngoài guard). Các route mua vé (`''`, `phim/:id`, `suat/:id/chon-ghe`, `suat/:id/thanh-toan`) có `data: { sales: true }`. Hết task 9 không còn `PlaceholderPage`.
- **Lưu trữ:** `cb-hold:<suất>`, `cb-order:<đơn>` giữ như 4a/4b. Mới: `sessionStorage['cb-lookup']` = JSON `OrderView` của lần tra cứu cuối (mất khi đóng tab; không có số điện thoại trong URL — chỉ `?ma=`). Storage bị chặn thì chỉ mất tính năng, không ném lỗi.
- **Hằng số:** tra cứu 10 lần/phút/IP (khoá Redis `rl:lookup:<ip>:<phút>`, hết hạn 90 s); `lookup` quá 10 s, `cancelOrder` quá 20 s ⇒ `NETWORK`.
- **Mã lỗi backend mới:** 409 `ONLINE_SALES_PAUSED` `Rạp đang tạm ngưng bán vé online`; 429 `RATE_LIMITED` `Bạn tra cứu quá nhiều lần, vui lòng thử lại sau 1 phút`; 409 `ORDER_NOT_PENDING` `Đơn không còn chờ thanh toán`; 409 `ORDER_ALREADY_PAID` `Đơn đã được thanh toán`. Ghi chú `order_event` khi khách hủy: `Khách hủy đơn để đổi ghế`.
- **Chép đúng từng ký tự các chuỗi:**
  - Màn 7 (`d2-PayFailed`): thất bại `Thanh toán không thành công` / `Cổng thanh toán báo giao dịch không thành công. Bạn chưa bị trừ tiền.`; khách hủy `Bạn đã hủy thanh toán` / `Chưa có khoản tiền nào bị trừ.`; còn giữ `Ghế <strong>F7, F8</strong> vẫn được giữ cho bạn.` + `Thử thanh toán lại` + `Đổi ghế`; hết giờ `Đã hết thời gian giữ ghế. Ghế F7, F8 đã được nhả cho người khác.` + `Chọn lại ghế` + `Về trang chủ rạp`; `Mã đơn`, `Suất` (`Hành Tinh Cuối Cùng · 19:30`), `Số tiền`.
  - Màn 7, đơn `EXPIRED` (tự đặt): `Đơn đã hết hạn thanh toán` / `Đơn quá thời gian thanh toán nên đã tự hủy. Chưa có khoản tiền nào bị trừ.`
  - Màn 8 (`d2-PaidNoSeat`): `Xin lỗi, chúng tôi không giữ được ghế cho bạn`; `Thanh toán của bạn đến sau khi hết thời gian giữ ghế, và ghế F7, F8 đã có người khác mua trước.`; `Chúng tôi đã hoàn tiền tự động`; `Tiền về tài khoản của bạn theo thời gian xử lý của ngân hàng.`; `Mã đơn`, `Trạng thái`, `Hoàn lúc` (`19:24 · 12/12/2026`); `Chọn lại ghế suất này`, `Xem suất khác`. `PAID_NO_SEAT` (tự đặt): `Chúng tôi đang hoàn tiền tự động`, nhãn trạng thái `Đang hoàn tiền`.
  - Màn 9 (`d2-Lookup`): aria-label `Về trang chủ rạp`; `Tra cứu vé`; `Nhập mã đơn và số điện thoại bạn dùng khi đặt vé.`; `Mã đơn`, `Số điện thoại`, `Tra cứu`; `Kết quả · 1 đơn, ${n} vé`; dòng ghế `Ghế F7` + `· VIP · 95.000 ₫`; `Mở vé`. Tự đặt: `Bạn nhập mã đơn nhé`, `Số điện thoại gồm 10 số, bắt đầu bằng 0` (chữ màn 4); `Không tìm thấy vé` / `Kiểm tra lại mã đơn và số điện thoại bạn dùng khi đặt vé nhé.`; `Bạn tra cứu quá nhiều lần` / `Bạn thử lại sau 1 phút nhé.`; nút `Xem chi tiết` (đơn không giữ được ghế).
  - Màn 10 (`d2-Special`): hết vé `Suất ${time} đã hết vé` / `${movie} · ${cinemaName} không còn ghế trống ở suất này.` + `Còn vé hôm nay` (nhóm `aria-label="Suất khác còn vé hôm nay"`); tạm ngưng `Rạp tạm ngưng bán vé online` / `${tenant} đang tạm dừng bán vé trên trang này. Bạn vẫn mua được vé tại quầy của rạp.` + `Tra cứu vé đã mua`; rạp bị khóa (tự đặt) mô tả `Rạp đang tạm dừng bán vé trên trang này. Bạn vẫn mua được vé tại quầy của rạp.`, không nút; không tìm thấy rạp `«Tên nền tảng»` / `Không tìm thấy rạp` / `Địa chỉ này không khớp với rạp nào. Kiểm tra lại tên rạp trong đường dẫn, ví dụ mayxanh.«tên-miền».`; lỗi mạng `Mất kết nối mạng` / `Kiểm tra Wi-Fi hoặc dữ liệu di động rồi thử lại.` + `Thử lại`. Ngừng bán giữ chữ 4a.
  - Hộp thoại đơn chờ trả ở màn 3 (tự đặt): `Bạn đang có đơn chờ thanh toán`; `Ghế ${labels} đang chờ thanh toán ở đơn ${code}. Muốn đổi ghế, bạn hủy đơn này trước.`; `Tiếp tục thanh toán`, `Hủy đơn và chọn lại ghế`; toast `Đã hủy đơn ${code}. Bạn chọn lại ghế nhé.` (Bỏ Task 2 thì mô tả là `Ghế ${labels} đang chờ thanh toán ở đơn ${code}. Muốn đổi ghế, bạn bấm "Hủy và quay về rạp" ở cổng thanh toán.`)
- **Docker — lúc chạy cần hỏi:** Testcontainers (Task 1–3) và Compose cần Docker. `docker info` lỗi ⇒ hỏi người dùng có cho mở Docker Desktop không. `df -h /` dưới 15 GB trống ⇒ dừng, hỏi người dùng (21/12 lúc viết kế hoạch còn ~14 GB ⇒ chắc chắn phải hỏi trước Task 1), không tự dọn cache/image. Không đụng container công việc (mongo, mysql, rabbitmq, redis). Backend Compose đang `stop` (container + seed còn): bật bằng `docker compose --profile apps start`. Cuối kế hoạch: `docker compose --profile apps stop` (không `down`).
- Mật khẩu dev chỉ nằm trong `scripts/seed-dev.example.env` / biến môi trường Compose; không in ra chat, log tóm tắt hay mô tả PR. Script curl đọc mật khẩu từ file env, không gõ thẳng.
- Không để ngữ cảnh bị nén: sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md` mục 5 (dòng `Bước 4c: [x] T1 …`, số PR, id đơn/suất mẫu). Gần 85% ngữ cảnh thì dừng và báo người dùng.
- Playwright MCP ghi file vào `cdp-frontend/.playwright-mcp/`: **không xoá thư mục đó**. Ảnh chụp lưu scratchpad, không commit; đọc ảnh đã thu bằng `sips -Z 1100`. Kiểm ở **390×844** và **1440×900**, rạp `http://may-xanh.localhost:4200` và `http://hai-dang.localhost:4200` (`npm run start:booking`).
- Page spec chỉ giả `Date` (`vi.useFakeTimers({ toFake: ['Date'] })`); spec hàm thuần/class thường được giả hết timer.

## Review Focus

1. **Back (bfcache) về trang thất bại của đơn cũ khi lượt giữ đã có đơn mới:** không cho tạo thêm đơn; đơn mới chờ trả ⇒ về màn 4 (điền sẵn, bấm lại ra cùng `payUrl`), đơn mới xong ⇒ sang màn của nó. Pin ở Task 7 (`'lượt giữ đã có đơn mới chờ trả thì về màn 4'`, `'về từ bfcache thì tải lại'`).
2. **Mất `cb-order` sau khi tạo đơn (mất phản hồi rồi tải lại màn 4), hoặc `cb-order` cũ trỏ đơn đã hủy:** khôi phục đúng đơn chờ trả mới nhất, không hiện hộp thoại hết giờ. Pin ở Task 3 (`getHoldReturnsLatestOrderId`) và Task 7 (`'mất đơn đã lưu vẫn trả tiếp'`, `'đơn mới nhất theo server'`).
3. **Rạp tắt bán online khi khách đang giữ ghế / đang ở màn 4 / đã có đơn chờ trả:** giữ ghế, thêm ghế, tạo đơn mới bị chặn ⇒ trang tạm ngưng; đơn đã tạo vẫn trả được (`POST` lặp trả đơn cũ), webhook, xem vé, tra cứu, bán quầy vẫn chạy. Pin ở Task 1 (`onlineSalesPausedBlocksOnlineHoldsNotCounter`, `pausedStillReturnsExistingOrderAndAppliesWebhook`) và Task 5 (`'rạp tạm ngưng khi giữ ghế'`, `'rạp tạm ngưng khi tạo đơn'`).
4. **Tra cứu với đầu vào thật:** mã gõ thường / có dấu cách, SĐT `+84 912 345 678` hoặc có dấu chấm; quá 10 lần/phút ⇒ chữ riêng, không vỡ trang; SĐT không lên URL; suất mở trước 4b không lộ `null`. Pin ở Task 3 (`lookupCodeIsCaseAndSpaceInsensitive`, `eleventhLookupFromSameIpIs429`) và Task 9 (`'chuẩn hoá mã và SĐT'`, `'quá nhiều lần'`, `'URL chỉ có mã đơn'`, `'suất cũ không lộ null'`).
5. **Hủy đơn để đổi ghế đúng lúc khách vừa trả ở cổng (đua):** cổng báo `SUCCESS` ⇒ 409 `ORDER_ALREADY_PAID`, đơn giữ nguyên; FE sang màn xác nhận. Webhook `CANCELLED` tới sau khi đã hủy không đổi gì. Pin ở Task 2 (`cancelWhenGatewaySaysPaidIs409`, `lateCancelledWebhookAfterCustomerCancelIsStale`) và Task 10 (`'hủy đúng lúc đã trả'`).

---

### Task 1: cinema-be — cờ bán online ở cài đặt rạp, đồng bộ sang booking-service, chặn giữ ghế + tạo đơn online

**Files:**
- Create `core-api/src/main/resources/db/migration/V6__tenant_online_sales.sql`
- Modify `core-api/src/main/java/com/cinema/core/settings/SettingsView.java`, `settings/SettingsController.java`, `publicapi/PublicCatalogController.java` (`TenantInfo`, `tenant()`), `sync/TenantSyncPayload.java`, `tenant/TenantService.java` (`payload`)
- Test `core-api/src/test/java/com/cinema/core/SettingsApiTest.java`, `PublicCatalogApiTest.java`
- Create `booking-service/src/main/resources/db/migration/V4__tenant_online_sales.sql`
- Modify `booking-service/src/main/java/com/cinema/booking/tenant/TenantSyncPayload.java`, `tenant/TenantRef.java`, `tenant/TenantRefRepository.java`, `tenant/InternalTenantController.java`, `hold/HoldService.java` (`lockForSale`), `order/OrderService.java` (`createOnline`, `reserve`)
- Test `booking-service/src/test/java/com/cinema/booking/HoldApiTest.java`, `OrderApiTest.java`, `InternalSyncApiTest.java`, `support/BookingTestBase.java`

**Interfaces:**
- Cột `tenant.online_sales_enabled` (core) và `tenant_ref.online_sales_enabled` (booking): `boolean not null default true`.
- `SettingsView(String logoUrl, String brandColor, Integer holdMinutes, Integer maxSeatsPerHold, Boolean onlineSalesEnabled)`; `PUT` có `onlineSalesEnabled` null ⇒ giữ giá trị cũ (seed-dev và test cũ không gửi).
- `GET /api/v1/core/public/tenant` → `TenantInfo(name, slug, logoUrl, brandColor, maxSeatsPerHold, boolean onlineSalesEnabled)`. Task 4 dùng làm `TenantInfo.onlineSalesEnabled?`.
- core `TenantSyncPayload` thêm cuối `boolean onlineSalesEnabled`; booking `TenantSyncPayload` thêm cuối `Boolean onlineSalesEnabled` (thiếu/null ⇒ `true`, để core cũ vẫn đồng bộ được); `TenantRef` thêm cuối `boolean onlineSalesEnabled`.
- Chặn (409 `ONLINE_SALES_PAUSED`) chỉ khi `!onlineSalesEnabled` và chủ là `HoldOwner.Online`: `HoldService.lockForSale` (phủ `create` + `addSeats`); `OrderService.reserve` **sau** nhánh "đã có đơn chờ trả" (trả đơn cũ) và trước kiểm `ON_SALE` (`createOnline` truyền `TenantRef` vào `reserve`). Không chặn: bán quầy, bỏ ghế, nhả, xem lượt giữ, xem đơn, webhook, đối soát, hoàn tiền, tra cứu, soát vé.
- Helper test `BookingTestBase.setOnlineSales(TenantRef t, boolean on)` — `PUT /internal/tenants/{id}` lại với cờ mới.

- [ ] **Step 1:** `docker info >/dev/null && df -h /` theo Global Constraints (lúc chạy cần hỏi).
- [ ] **Step 2:** Tạo nhánh `cinema-be` theo Global Constraints.
- [ ] **Step 3: Test đỏ.**
  - `SettingsApiTest.onlineSalesFlagSavedSyncedAndPublic`: `GET /admin/settings` ⇒ `onlineSalesEnabled = true`; `PUT` đủ trường + `onlineSalesEnabled false` ⇒ 200, `bookingSync.last().onlineSalesEnabled()` là `false`, `GET /public/tenant` (`X-Tenant`) ⇒ `onlineSalesEnabled = false`; `PUT` lần nữa **không** có khoá đó ⇒ vẫn `false`.
  - `PublicCatalogApiTest.tenantInfoHasOnlineSalesEnabled`: rạp mới ⇒ `true`.
  - `HoldApiTest.onlineSalesPausedBlocksOnlineHoldsNotCounter`: giữ online ghế 0 (trước khi tắt), `setOnlineSales(t, false)`; giữ online ghế 1 ⇒ 409 `ONLINE_SALES_PAUSED`; `addSeats` vào lượt giữ cũ ⇒ 409; `removeSeat` ghế 0 ⇒ 200; `holdAsCashier` ghế 2 ⇒ 201.
  - `OrderApiTest.pausedBlocksNewOnlineOrder`: giữ ghế, tắt, `createOrder` ⇒ 409 `ONLINE_SALES_PAUSED`, không có request tới `gateway`.
  - `OrderApiTest.pausedStillReturnsExistingOrderAndAppliesWebhook`: giữ, `createOrder` (201), tắt; `createOrder` lần nữa ⇒ 200 cùng `id`; `webhook(t, order, "SUCCESS")` ⇒ `getOrder` `PAID`; `POST /tickets/lookup` ⇒ 200.
  - `InternalSyncApiTest.tenantSyncWithoutOnlineSalesDefaultsEnabled`: `PUT /internal/tenants/{id}` body không có `onlineSalesEnabled` ⇒ 204; giữ ghế online ⇒ 201.
- [ ] **Step 4:** `./mvnw -q -pl core-api,booking-service -am test -Dtest='SettingsApiTest,PublicCatalogApiTest,HoldApiTest,OrderApiTest,InternalSyncApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL (thiếu trường/cột).
- [ ] **Step 5:** Viết theo Interfaces. Migration chỉ `alter table … add column online_sales_enabled boolean not null default true`.
- [ ] **Step 6:** Lệnh Step 4 ⇒ PASS. Rồi `./mvnw -q -pl core-api,booking-service -am test` ⇒ xanh.
- [ ] **Step 7:** Commit `Cờ bán online ở cài đặt rạp: đồng bộ sang booking-service, tắt thì chặn giữ ghế và tạo đơn online (đơn đã tạo, quầy, tra cứu vẫn chạy)`.

### Task 2: cinema-be — khách tự hủy đơn chờ trả (payment-mock hủy giao dịch, ghế về lượt giữ) — *cần chốt câu 1*

**Files:**
- Modify `payment-mock/src/main/java/com/cinema/paymock/payment/PaymentApiController.java`, `payment/PaymentService.java`
- Test `payment-mock/src/test/java/com/cinema/paymock/PaymentFlowTest.java`
- Modify `booking-service/src/main/java/com/cinema/booking/payment/PaymentGateway.java`, `payment/PaymockGatewayClient.java`, `order/OrderFinalizer.java`, `order/OrderService.java`, `order/OrderController.java`
- Test `booking-service/src/test/java/com/cinema/booking/OrderApiTest.java`, `payment/PaymockGatewayClientTest.java`, `support/FakePaymentGateway.java`

**Interfaces:**
- payment-mock `POST /api/payments/{id}/cancel` (header `X-Merchant-Code`, `X-Signature` = HMAC(secret, id), như `refund`) → `{ "status": … }`. `PaymentService.cancelSigned(String id, String merchantCode, String signature): String` = `getSigned` rồi `complete(id, "cancel").status()` (đang `PENDING` ⇒ `CANCELLED` + gửi webhook `CANCELLED`; đã xong ⇒ trả trạng thái hiện tại, không đổi).
- `PaymentGateway.cancel(String merchantCode, String secret, String paymentId): String` — trạng thái ở cổng sau khi hủy. `PaymockGatewayClient` gọi API trên; `FakePaymentGateway.cancel` ghi vào `cancels(): List<String>`, trả `SUCCESS` nếu `setStatus(id, "SUCCESS")` trước đó, còn lại đặt và trả `CANCELLED`; `failCancelOnce()` ném lỗi một lần.
- `POST /api/v1/booking/orders/{id}/cancel` (header `X-Hold-Token`) → 200 `OrderView` sau khi hủy. `OrderService.cancelOnline(UUID orderId, String token): OrderView`, 3 bước để không gọi mạng khi giữ khoá:
  1. Giao dịch đọc: kiểm token như `get` (404 `NOT_FOUND`, 403 `HOLD_FORBIDDEN`); đơn khác `PENDING_PAYMENT` ⇒ 409 `ORDER_NOT_PENDING`; chưa có dòng `payment` ⇒ 409 `ORDER_PAYMENT_PENDING` (lỗi cũ).
  2. `gateway.cancel(...)`: ném lỗi ⇒ 502 `PAYMENT_GATEWAY_UNAVAILABLE`; trả `SUCCESS` ⇒ 409 `ORDER_ALREADY_PAID`, không đụng đơn (webhook/đối soát sẽ áp `SUCCESS`).
  3. Giao dịch ghi: `OrderFinalizer.cancelByCustomer(UUID orderId)` — `lockSale` + `lockOrder`; còn `PENDING_PAYMENT` thì `cancelToHold(o, "Khách hủy đơn để đổi ghế")` (còn hạn giữ ⇒ ghế về `HELD`, lượt giữ `ACTIVE`; hết ⇒ nhả); `update payment set status = 'CANCELLED' where provider_payment_id = ? and status = 'PENDING'`. Webhook `CANCELLED` của cổng tới trước hay sau đều ra cùng kết quả.
- Không bị chặn bởi cờ bán online (Task 1).

- [ ] **Step 1: Hỏi người dùng** câu 1 nếu chưa chốt. Không làm ⇒ bỏ qua cả task, ghi vào HANDOFF.
- [ ] **Step 2: Test đỏ.**
  - `PaymentFlowTest.merchantCancelPendingPayment`: tạo, `POST /api/payments/{id}/cancel` (`signed(id)`) ⇒ `status = CANCELLED`; `drain()` ⇒ `receiver.statuses()` là `["CANCELLED"]`; `GET /pay/{id}` chứa `Giao dịch đã hủy`.
  - `PaymentFlowTest.merchantCancelAfterSuccessKeepsSuccess`: `simulate(id, "success")` rồi cancel ⇒ `SUCCESS`. `merchantCancelBadSignatureIs401`.
  - `PaymockGatewayClientTest.cancelSendsSignedRequest`: server giả ghi path `/api/payments/PM1/cancel`, header `X-Merchant-Code`, chữ ký đúng; trả `{"status":"CANCELLED"}` ⇒ hàm trả `CANCELLED`.
  - `OrderApiTest.customerCancelReturnsSeatsToHold`: giữ 2 ghế, tạo đơn, `POST /orders/{id}/cancel` ⇒ 200 `status CANCELLED`; `gateway.cancels()` có `paymentId`; `GET /holds/{holdId}` ⇒ `ACTIVE`, `expiresAt` như lúc giữ, 2 `seatIds`; `statusOf(st, ghế)` là `HELD`; `createOrder` lần nữa ⇒ 201, `id` mới.
  - `OrderApiTest.cancelAfterHoldExpiredFreesSeats`: tạo đơn, `clock` tiến 11 phút (quá hạn giữ, chưa quá 15 phút thanh toán), cancel ⇒ 200; ghế `AVAILABLE`, lượt giữ `EXPIRED`.
  - `OrderApiTest.cancelWhenGatewaySaysPaidIs409`: `gateway.setStatus(paymentId, "SUCCESS")`, cancel ⇒ 409 `ORDER_ALREADY_PAID`; đơn vẫn `PENDING_PAYMENT`.
  - `OrderApiTest.cancelRejections`: token sai ⇒ 403 `HOLD_FORBIDDEN`; đơn đã `PAID` ⇒ 409 `ORDER_NOT_PENDING`; `failCancelOnce()` ⇒ 502 `PAYMENT_GATEWAY_UNAVAILABLE`, đơn vẫn chờ trả.
  - `OrderApiTest.lateCancelledWebhookAfterCustomerCancelIsStale`: cancel rồi `webhook(t, order, "CANCELLED")` ⇒ 200; đơn `CANCELLED`, `order_event` chỉ có 1 dòng `CANCELLED` (note `Khách hủy đơn để đổi ghế`).
- [ ] **Step 3:** `./mvnw -q -pl payment-mock,booking-service -am test -Dtest='PaymentFlowTest,PaymockGatewayClientTest,OrderApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 4:** Viết theo Interfaces.
- [ ] **Step 5:** Lệnh Step 3 ⇒ PASS; `./mvnw -q -pl payment-mock,booking-service -am test` ⇒ xanh.
- [ ] **Step 6:** Commit `Khách tự hủy đơn chờ trả: payment-mock có API hủy giao dịch cho merchant, booking-service hủy ở cổng trước rồi trả ghế về lượt giữ`.

### Task 3: cinema-be — giới hạn tra cứu theo IP; `OrderView.paymentStatus/refundedAt`, `HoldResult.orderId`; chạy Compose, kiểm bằng curl, PR

**Files:**
- Create `booking-service/src/main/java/com/cinema/booking/ticket/LookupRateLimiter.java`
- Modify `booking-service/src/main/java/com/cinema/booking/ticket/TicketLookupController.java`, `order/OrderView.java`, `order/OrderViews.java`, `hold/HoldResult.java`, `hold/HoldService.java` (`get` + các chỗ dựng `HoldResult`)
- Test `booking-service/src/test/java/com/cinema/booking/TicketLookupApiTest.java`, `OrderApiTest.java`, `WebhookApiTest.java`, `HoldApiTest.java`, `AdminReportApiTest.java` (chạy lại)

**Interfaces:**
- `LookupRateLimiter` (`@Component`): `public static final int PER_IP = 10`; `allow(String ip): boolean` — cửa sổ 1 phút, khoá `rl:lookup:<ip>:<millis/60000>`, `expire` 90 s lần đầu; IP trong `cinema.ratelimit.exempt-cidrs` ⇒ `true`; qua `RedisGuard.call(…, true)` (Redis lỗi thì cho qua). Khuôn như `HoldRateLimiter`.
- `TicketLookupController.lookup` nhận thêm `HttpServletRequest`; sau `TenantContext.require()`, trước truy vấn: `limiter.allow(ClientIp.from(req::getHeader, req.getRemoteAddr(), trustedProxies))` sai ⇒ 429 `RATE_LIMITED` (chữ ở Global Constraints).
- `OrderView` thêm cuối `String paymentStatus` (trạng thái dòng `payment` mới nhất: `PENDING|SUCCESS|FAILED|CANCELLED`, không có ⇒ null; lấy thêm cột `status` trong câu `distinct on (order_id)` sẵn có) và `Instant refundedAt` (= `orders.updated_at` khi `status = REFUNDED`, còn lại null). `loadAll` vẫn 4 câu truy vấn.
- `HoldResult` thêm cuối `UUID orderId`: `get` trả đơn mới nhất của lượt giữ (`select id from orders where hold_id = ? order by created_at desc limit 1`, mọi trạng thái), `create/addSeats/removeSeat` trả null. Task 7 và Task 10 dùng. *(Chốt phương án A ở câu 2 thì bỏ mục này.)*

- [ ] **Step 1: Test đỏ.**
  - `TicketLookupApiTest.eleventhLookupFromSameIpIs429`: IP ngẫu nhiên `203.0.113.x` qua `X-Forwarded-For`; 10 lần mã sai ⇒ đều 404; lần 11 (mã đúng) ⇒ 429 `RATE_LIMITED`. IP khác ⇒ 200.
  - `TicketLookupApiTest.lookupCodeIsCaseAndSpaceInsensitive`: `code = "  " + code.toLowerCase() + " "` ⇒ 200 đúng `id`.
  - `TicketLookupApiTest.lookupLimiterAllowsWhenRedisDown`: `new LookupRateLimiter(<redis cổng 1>, List.of(), Clock.systemUTC(), new RedisGuard()).allow("203.0.113.9")` ⇒ `true` (khuôn `HoldRateLimitTest.redisDownDoesNotBlockHolds`).
  - `OrderApiTest.paymentStatusTellsFailedFromCancelled`: đơn mới ⇒ `paymentStatus = "PENDING"`; `webhook(…, "FAILED")` ⇒ `status CANCELLED`, `paymentStatus FAILED`; đơn khác `webhook(…, "CANCELLED")` ⇒ `paymentStatus CANCELLED`.
  - `WebhookApiTest.refundedOrderHasRefundedAt`: dựng như `lateSuccessWithSeatsTakenBecomesRefunded` ⇒ `status REFUNDED`, `refundedAt` = giờ `clock` lúc hoàn; đơn `PAID` (`successWebhookSellsSeatsAndIssuesTickets`) ⇒ `refundedAt` null.
  - `HoldApiTest.getHoldReturnsLatestOrderId`: giữ ⇒ `GET /holds/{id}` `orderId` null; tạo đơn A ⇒ `CONVERTED`, `orderId = A`; `webhook(A, "CANCELLED")` ⇒ `ACTIVE`, `orderId = A`; tạo đơn B ⇒ `orderId = B`.
- [ ] **Step 2:** `./mvnw -q -pl booking-service -am test -Dtest='TicketLookupApiTest,OrderApiTest,WebhookApiTest,HoldApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `./mvnw -q test` (cả repo) ⇒ xanh (kể cả `AdminReportApiTest.ordersListMatchesDetailForEachOrder`, `HoldRateLimitTest`).
- [ ] **Step 5: Chạy Compose bằng image mới.** `df -h /` theo Global Constraints. `./mvnw -q -DskipTests package jib:dockerBuild` rồi `docker compose --profile apps up -d`; chờ 4 service healthy (`docker compose ps`). Flyway chạy core V6, booking V4. Image `<none>` cũ của `cinema/*` thì xoá theo ID; không `prune` toàn máy.
- [ ] **Step 6: Kiểm bằng curl** (script trong scratchpad, `jq`; mật khẩu đọc từ `cinema-fe/scripts/seed-dev.example.env`):
  - `GET :18081/api/v1/core/public/tenant` (`X-Tenant: may-xanh`) ⇒ `"onlineSalesEnabled":true`.
  - Đăng nhập `chu-rap@may-xanh.example.com`; `GET /admin/settings` rồi `PUT` lại **đủ** trường + `onlineSalesEnabled:false` (thiếu `brandColor`/`logoUrl` sẽ xoá màu rạp); `POST :18082/api/v1/booking/holds` ⇒ 409 `ONLINE_SALES_PAUSED`; `PUT` lại `true` ⇒ giữ được.
  - Giữ 2 ghế suất mở sau 4b, `POST /orders` ⇒ 201; `GET /holds/{id}` ⇒ `CONVERTED`, `orderId` = đơn; `POST /orders/{id}/cancel` ⇒ 200 `CANCELLED`, `paymentStatus CANCELLED`; `GET /holds/{id}` ⇒ `ACTIVE`; mở `payUrl` ⇒ `Giao dịch đã hủy`. Nhả lượt giữ.
  - 11 lần `POST /tickets/lookup` mã `AAAAAAAA` ⇒ 10 × `404` rồi `429` (đợi 1 phút trước khi kiểm tra cứu ở FE).
- [ ] **Step 7:** Commit `Tra cứu vé giới hạn 10 lần/phút mỗi IP; OrderView có trạng thái thanh toán và giờ hoàn tiền; GET lượt giữ trả đơn mới nhất`. Push, mở PR base `main` tiêu đề `Bước 4c: cờ bán online, khách hủy đơn để đổi ghế, giới hạn tra cứu, dữ liệu đơn cho màn 7–8`; mô tả: bảng So màn với API, các commit, test đã thêm, kết quả curl. Xem CI một lần. Không merge. Ghi số PR vào HANDOFF. Để Compose chạy cho Task 4–11.

### Task 4: cinema-fe — api-client (tra cứu, hủy đơn, trường mới) + kho kết quả tra cứu

**Files:**
- Modify `projects/api-client/src/lib/models.ts`, `booking.api.ts`, `api.spec.ts`
- Create `projects/booking-web/src/app/shared/lookup.store.ts`, `lookup.store.spec.ts`

**Interfaces:**
- Consumes: JSON của Task 1–3.
- Produces (`models.ts`, trường mới đều tùy chọn như `maxSeatsPerHold`): `TenantInfo.onlineSalesEnabled?: boolean` (thiếu ⇒ coi như `true`); `HoldResult.orderId?: string | null`; `OrderView.paymentStatus?: string | null`, `OrderView.refundedAt?: string | null`.
- Produces (`BookingApi`): `lookup(code: string, phone: string): Observable<OrderView>` (`POST /tickets/lookup` body `{ code, phone }`, không header token, quá 10 s ⇒ `NETWORK`); `cancelOrder(orderId: string, holdToken: string): Observable<OrderView>` (`POST /orders/{encodeURIComponent(id)}/cancel`, `X-Hold-Token`, quá 20 s ⇒ `NETWORK`). Lỗi qua `mapApiError`.
- Produces (`lookup.store.ts`): `saveLookup(o: OrderView): void`; `lastLookup(): OrderView | null` — `sessionStorage['cb-lookup']`; JSON hỏng hoặc thiếu `id`/`code` ⇒ `null`; storage ném lỗi ⇒ im lặng.

- [ ] **Step 0:** Tạo nhánh FE theo Global Constraints (kiểm PR minor 4b đã merge).
- [ ] **Step 1: Test đỏ.**
  - `api.spec.ts`: `'lookup gửi mã và SĐT'` (POST `/api/v1/booking/tickets/lookup`, body đúng, không có `X-Hold-Token`); `'lookup treo quá 10 giây thành NETWORK'` (`vi.useFakeTimers()`, tiến 10 001 ms); `'429 RATE_LIMITED giữ mã lỗi'`; `'cancelOrder gửi token'` (`cancelOrder('a/b','t1')` ⇒ URL `/api/v1/booking/orders/a%2Fb/cancel`, header `X-Hold-Token: t1`).
  - `lookup.store.spec.ts` (`sessionStorage.clear()` mỗi test): `'lưu rồi đọc lại'`; `'JSON hỏng ⇒ null'`; `'sessionStorage ném lỗi thì không ném'` (`vi.spyOn(Storage.prototype, 'setItem'|'getItem')` ném).
- [ ] **Step 2:** `npx ng test api-client --watch=false && npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết; export qua `public-api.ts`.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5:** Commit `api-client: tra cứu vé, hủy đơn, trường bán online/trạng thái thanh toán/giờ hoàn/đơn của lượt giữ; booking-web: lưu kết quả tra cứu trong phiên`.

### Task 5: Màn 10 phần rạp — không tìm thấy rạp, tạm ngưng bán online (cờ + guard), rạp bị khóa

**Files:**
- Create `projects/booking-web/src/app/shared/special-state.ts`, `special-state.spec.ts`
- Create `projects/booking-web/src/app/pages/special/special.page.ts`, `special.page.css`, `special.page.spec.ts`
- Modify `projects/booking-web/src/app/core/tenant.store.ts`, `tenant.store.spec.ts`, `tenant.store.fake.ts`, `tenant.guard.ts`, `tenant.guard.spec.ts`, `app.routes.ts`, `app.routes.spec.ts`
- Modify `projects/booking-web/src/app/pages/seats/seat-selection.ts`, `seat-selection.spec.ts`, `seats.page.ts`, `seats.page.spec.ts`, `pages/checkout/checkout.page.ts`, `checkout.page.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 4 (`TenantInfo.onlineSalesEnabled`); ui (`EmptyStateComponent`, `ErrorStateComponent`, `CinemaLogoComponent`, `ButtonComponent`, `ActionsSlotDirective`).
- Produces (`special-state.ts`):
  - `type SpecialKind = 'soldout' | 'paused' | 'locked' | 'notfound'`.
  - `specialText(kind: SpecialKind, c: { time?: string; movie?: string; cinemaName?: string; tenant?: string }): { icon: IconName; title: string; description: string }` — chữ ở Global Constraints (`paused` thiếu `tenant` ⇒ như `locked`). Icon: `soldout` `ticket`, `paused`/`locked` `store`, `notfound` `map-pin`.
- Produces (`TenantStore`): `onlineSales: Signal<boolean>` (`tenant()?.onlineSalesEnabled !== false`); `pauseOnlineSales(): void` (đặt cờ `false` trong bản đã tải); `showPaused(): Promise<boolean>` = `router.navigate(['/rap-tam-ngung'], { skipLocationChange: true })`.
- `tenantGuard` (dùng làm `canActivateChild`): như cũ, thêm: `ready` + `childRoute.data['sales']` + `!onlineSales()` ⇒ `showPaused()`, trả `false`.
- Produces `SpecialPage` (`app-special-page`), input `kind: 'notfound' | 'paused'` (từ route data). Gọi `TenantStore.ensure()` khi mở. Bố cục theo `d2-Special.dc.html`: `div.fl` (`--fl-min-h: 100dvh`) > `div.fl-wrap > header.fl-head` (`notfound` hoặc rạp `locked`: `span` `«Tên nền tảng»` 15/20/800 letter-spacing -0.01em; `paused`: `cb-cinema-logo` tên + logo rạp, **không** có nút về vì trang chủ cũng đang tạm ngưng) > `main.fl-wrap` (padding 24px/40px) > `div.fl-card` (max 480px, giữa, padding `0 0 8px`): `notfound` ⇒ `cb-error-state kind="notfound"` + chữ `specialText`; `paused` ⇒ `cb-empty-state` + nút `a[cbButton]` secondary lg icon `search` `Tra cứu vé đã mua` → `/tra-cuu`; `TenantStore.state() === 'locked'` ⇒ chữ `locked`, không nút.
- Route: `khong-tim-thay-rap` → `SpecialPage` `{ kind: 'notfound' }`, `rap-tam-ngung` → `{ kind: 'paused' }`; 4 route mua vé thêm `data: { sales: true }`.
- `SeatSelection`: lỗi `ONLINE_SALES_PAUSED` ⇒ hoàn tác ghế (như các lỗi khác), không toast, `paused: Signal<boolean>` = `true`. `SeatsPage`: effect `paused()` ⇒ `pauseOnlineSales()` + `showPaused()`. `CheckoutPage.fail`: `ONLINE_SALES_PAUSED` ⇒ như vậy.

- [ ] **Step 1: Test đỏ.**
  - `special-state.spec.ts`: `specialText('soldout', { time: '19:30', movie: 'Hành Tinh Cuối Cùng', cinemaName: 'Mây Xanh Quận 1' })` ⇒ `title 'Suất 19:30 đã hết vé'`, `description 'Hành Tinh Cuối Cùng · Mây Xanh Quận 1 không còn ghế trống ở suất này.'`; `paused` với `tenant 'Rạp Mây Xanh'` ⇒ mô tả bắt đầu `Rạp Mây Xanh đang tạm dừng`; `paused` không `tenant` = `locked`; `notfound` đúng chữ.
  - `tenant.store.spec.ts`: `'tắt bán online'` (flush `onlineSalesEnabled: false` ⇒ `ready`, `onlineSales() === false`); `'thiếu cờ thì coi như đang bán'`; `'pauseOnlineSales'`.
  - `tenant.guard.spec.ts`: rạp tắt bán online + route `data.sales` ⇒ `false`, `navigate(['/rap-tam-ngung'], { skipLocationChange: true })`; cùng rạp, route `tra-cuu` (không `sales`) ⇒ `true`.
  - `special.page.spec.ts`: `'không tìm thấy rạp'` (có `«Tên nền tảng»`, không `.cb-logo`, đủ chữ); `'tạm ngưng'` (TenantStore giả `Rạp Mây Xanh`, cờ tắt ⇒ `.cb-logo`, `Rạp tạm ngưng bán vé online`, mô tả có tên rạp, link `Tra cứu vé đã mua` `href="/tra-cuu"`, không có `a[aria-label="Về trang chủ rạp"]`); `'rạp bị khóa'` (`state 'locked'` ⇒ mô tả `Rạp đang tạm dừng…`, không có `Tra cứu vé đã mua`).
  - `seat-selection.spec.ts`: `'rạp tạm ngưng bán online'` (flush 409 `ONLINE_SALES_PAUSED` cho `POST /holds` ⇒ `mine` rỗng, `paused() === true`, không toast).
  - `seats.page.spec.ts`: `'rạp tạm ngưng khi giữ ghế'` (đặt `paused` ⇒ `navigate(['/rap-tam-ngung'], { skipLocationChange: true })`, `onlineSales()` false).
  - `checkout.page.spec.ts`: `'rạp tạm ngưng khi tạo đơn'` (flush 409 `ONLINE_SALES_PAUSED` ⇒ điều hướng như trên).
  - `app.routes.spec.ts`: `khong-tim-thay-rap`/`rap-tam-ngung` mở `SpecialPage` với đúng `data.kind`; 4 route mua vé có `data.sales === true`; `tra-cuu`, `don/:id/*` không có.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. `PlaceholderPage` bỏ 2 nhánh `notfound`/`paused` (còn `todo` cho tới Task 9).
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `npx ng build booking-web --configuration development` không lỗi.
- [ ] **Step 5: Playwright MCP:**
  - `http://localhost:4200/` ở 390 và 1440 ⇒ so `10-khong-tim-thay-rap.phone.png`, `.desktop.png`, sửa chênh lệch.
  - Tắt bán online Mây Xanh bằng curl (cách ở Task 3 Step 6), tải lại `http://may-xanh.localhost:4200/` ở 390 ⇒ so `10-rap-tam-ngung.phone.png`; `/phim/<id>`, `/suat/<id>/chon-ghe` cũng ra trang này, địa chỉ giữ nguyên; `Tra cứu vé đã mua` ⇒ `/tra-cuu` (trang tạm, chưa bị chặn). Mở màn 3 khi cờ đang bật, giữ 1 ghế, tắt cờ, bấm ghế thứ hai ⇒ trang tạm ngưng. **Bật lại cờ**, nhả lượt giữ.
  - Tương phản chữ `.cb-state__title, .cb-state__desc, .cb-logo__name` + chữ «Tên nền tảng» ⇒ đạt AA; không tràn ngang ở 390. Dừng dev server.
- [ ] **Step 6:** Tích phần "không tìm thấy rạp, tạm ngưng online" của mục 10 trong `PROGRESS.md`; ghi: chặn màn 1–4 khi tắt bán online (trang giữ địa chỉ), bỏ nút về ở trang tạm ngưng, rạp bị nền tảng khóa dùng chung khung nhưng không có tra cứu (mọi API công khai 403).
- [ ] **Step 7:** Commit `Màn 10: không tìm thấy rạp, rạp tạm ngưng bán online (chặn màn mua vé theo cờ, giữ ghế/tạo đơn bị chặn thì chuyển trang), rạp bị khóa`.

### Task 6: Màn 10 phần suất — hết vé (+ suất khác còn vé), lỗi mạng theo `d2-Special`

**Files:**
- Create `projects/booking-web/src/app/shared/offline-state.ts`, `offline-state.spec.ts`
- Modify `projects/booking-web/src/app/pages/seats/seats.page.ts`, `seats.page.html`, `seats.page.css`, `seats.page.spec.ts`, `pages/checkout/checkout.page.html`, `checkout.page.spec.ts`, `pages/ticket/ticket.page.html`, `ticket.page.ts`, `ticket.page.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 5 (`specialText`), `loadHold` (4a), `ShowtimeChipComponent` (ui).
- Produces `OfflineStateComponent` (`app-offline-state`, host `display: contents`): `cb-error-state kind="offline"` + `button[cbButton] cbActions` primary lg icon `refresh-cw` `Thử lại`; output `retry`. Dùng thay nhánh mất mạng (`code === 'NETWORK'`) ở màn 3, 4, 6 (và màn 7 Task 7); lỗi khác giữ `cb-error-state kind="error" [showRetry]="true"`.
- `SeatsPage`: `View` thêm `{ kind: 'soldout' }`. Tính **một lần** khi REST `seats(id)` về: không có lượt giữ đã lưu (`loadHold(id)` null lúc mở) và không ghế nào `status === 'AVAILABLE'`. `closed` ưu tiên hơn `soldout`. Trong `#stateT`: `cb-empty-state` theo `specialText('soldout', { time, movie, cinemaName })` + (nếu có) `div` `role="group"` `aria-label="Suất khác còn vé hôm nay"` (padding `0 24px 32px`, margin-top `-24px`, cột giữa gap 10px): `span.fl-micro` `Còn vé hôm nay` + chip `a[cbShowtime]` của `chips()` trừ suất hiện tại, chỉ chip còn ghế và chưa ngừng bán. Giữ đầu trang + hàng chip như ngừng bán 4a.

- [ ] **Step 1: Test đỏ.**
  - `offline-state.spec.ts`: có `Mất kết nối mạng`, `Kiểm tra Wi-Fi hoặc dữ liệu di động rồi thử lại.`, nút `.cb-btn--primary.cb-btn--lg` chữ `Thử lại`; bấm ⇒ `retry` phát 1 lần.
  - `seats.page.spec.ts`: `'hết vé'` (REST mọi ghế `SOLD`; suất cùng ngày s2 còn 50 ghế, s3 hết ⇒ chữ `Suất 19:30 đã hết vé`, mô tả đúng, nhóm `Suất khác còn vé hôm nay` chỉ có chip s2, không có `.cb-seatmap`); `'hết vé nhưng còn lượt giữ của mình'` (`saveHold('s1', …)` trước, REST ghế mình `HELD` ⇒ vẫn có `.cb-seatmap`); `'mất mạng'` (REST lỗi `status 0` ⇒ `app-offline-state`, bấm `Thử lại` ⇒ có request `seats` mới).
  - `checkout.page.spec.ts`, `ticket.page.spec.ts`: `'mất mạng'` ⇒ `app-offline-state`; bấm ⇒ gọi lại.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; build development không lỗi.
- [ ] **Step 5: Playwright MCP** (390):
  - Hết vé: tìm suất thật `docker compose exec postgres psql -U postgres -d cinema -c "select s.showtime_id from booking.showtime_state s where s.starts_at > now() and not exists (select 1 from booking.seat_inventory i where i.showtime_id = s.showtime_id and i.status = 'AVAILABLE') limit 1"`; không có thì `browser_run_code_unsafe` đặt `page.route('**/api/v1/booking/showtimes/<id>/seats', …)` đổi mọi ghế thành `SOLD`. So `10-suat-het-ve.phone.png`; bấm chip ở `Còn vé hôm nay` ⇒ sang màn 3 suất đó.
  - Ngừng bán: suất đã qua giờ đóng bán ⇒ so `10-suat-ngung-ban.phone.png` (giữ đầu trang + chip của 4a, ghi chênh lệch).
  - Lỗi mạng: `page.route('**/api/v1/booking/**', r => r.abort())`, tải lại màn 3 ⇒ so `10-loi-mang.phone.png`; gỡ route, `Thử lại` ⇒ sơ đồ hiện.
  - Tương phản chữ trạng thái + chip ⇒ AA; không tràn ngang. Dừng dev server.
- [ ] **Step 6:** Tích phần "ngừng bán, hết vé, lỗi mạng" mục 10 trong `PROGRESS.md`; ghi: hết vé chỉ tính lúc mở trang (không nhảy qua lại theo realtime), ngừng bán/hết vé giữ đầu trang + chip (khác ảnh: ảnh không có đầu trang phim).
- [ ] **Step 7:** Commit `Màn 10: suất hết vé kèm suất khác còn vé, lỗi mạng theo thiết kế (nút Thử lại chính) ở màn chọn ghế, thanh toán, vé`.

### Task 7: Màn 7 — Thanh toán thất bại / đã hủy (+ màn 4 điền sẵn khi thử lại, khôi phục đơn khi mất `cb-order`)

**Files:**
- Create `projects/booking-web/src/app/pages/failed/failed.model.ts`, `failed.model.spec.ts`, `failed.page.ts`, `failed.page.html`, `failed.page.css`, `failed.page.spec.ts`
- Modify `projects/booking-web/src/app/shared/order.store.ts`, `order.store.spec.ts`, `pages/checkout/checkout.page.ts`, `checkout.page.spec.ts`, `app.routes.ts`, `app.routes.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 3 (`paymentStatus`, `HoldResult.orderId`), Task 4, Task 6 (`OfflineStateComponent`); 4b (`loadOrder`, `saveOrder`, `findOrderByHold`, `orderStep`, `orderLink`, `NO_ACCESS`); 4a (`saveHold`, `clearHold`); `ServerClock`, `TenantStore`, seat-map `HoldTimerComponent`; ui (`CinemaLogoComponent`, `ButtonComponent`, `IconDirective`, `EmptyStateComponent`, `SkeletonComponent`, `formatVND`, `formatTime`).
- Produces (`failed.model.ts`):
  - `type FailReason = 'failed' | 'cancelled' | 'expired'`; `failReason(o: { status: string; paymentStatus?: string | null }): FailReason` — `EXPIRED` ⇒ `expired`; `CANCELLED` + `paymentStatus === 'CANCELLED'` ⇒ `cancelled`; còn lại ⇒ `failed`.
  - `FAIL_TEXT: Record<FailReason, { icon: IconName; title: string; description: string; muted: boolean }>` — `failed` icon `circle-x` (nền `--danger-soft`, màu `--danger`); `cancelled` icon `ban`, `expired` icon `hourglass` (cả hai `muted`: nền `--surface-sunken`, màu `--ink-muted`, `box-shadow: inset 0 0 0 1px var(--line)`). Chữ ở Global Constraints.
- Produces (`shared/order.store.ts`): `latestOrderId(h: { orderId?: string | null }, holdId: string): string | null` = `h.orderId ?? findOrderByHold(holdId)?.orderId ?? null` — đơn mới nhất của lượt giữ theo server, `findOrderByHold` (chọn theo `savedAt`) là dự phòng. Task 10 dùng lại.
- Produces `FailedPage` (`app-failed-page`), input `id` (đơn):
  - `loadOrder(id)` không có ⇒ trạng thái không mở được (`NO_ACCESS`, nút → `/tra-cuu`).
  - `getOrder(id, holdToken)`: 403/404 ⇒ không mở được; `NETWORK` ⇒ `app-offline-state`; lỗi khác ⇒ `cb-error-state` + Thử lại. `orderStep !== 'failed'` ⇒ `navigate(orderLink(id, step), { replaceUrl: true })`, giữ khung xương.
  - Rồi `getHold(holdId, holdToken)`:
    - `ACTIVE` ⇒ `saveHold(showtimeId, { holdId, holdToken, expiresAt })` (màn 3/4 tìm thấy lượt giữ), khối "còn giữ", hạn = `clock.toClientMs(expiresAt)`.
    - `CONVERTED` và `latestOrderId` khác `id` ⇒ `getOrder(mới)`, `saveOrder({ orderId: mới, holdId, holdToken, showtimeId, startsAt })`; đơn mới `wait` ⇒ `saveHold` như trên + `navigate(['/suat', showtimeId, 'thanh-toan'], { replaceUrl: true })`; `ticket`/`failed` ⇒ `navigate(orderLink(mới, step), { replaceUrl: true })`.
    - Còn lại (hết hạn, nhả, 403/404) ⇒ `clearHold(showtimeId)`, khối "hết giờ". Lỗi mạng/lỗi khác ⇒ như lỗi `getOrder`, không xoá `cb-hold`.
  - `cb-hold-timer` `(expire)` ⇒ `clearHold` + đổi sang khối "hết giờ". `window` `pageshow` có `persisted` ⇒ tải lại từ đầu.
  - Nút: `Thử thanh toán lại` → `/suat/:sid/thanh-toan`; `Đổi ghế` → `/suat/:sid/chon-ghe`; `Chọn lại ghế` → `/suat/:sid/chon-ghe` (lượt giữ đã xoá); `Về trang chủ rạp` → `/` `queryParams { cum: cinemaId }`. Đều là `a[cbButton]` + `routerLink`.
  - Bố cục theo `d2-PayFailed.dc.html`: `div.fl` > `div.fl-wrap > header.fl-head` (`cb-cinema-logo` sm) > `main.fl-wrap` (padding 24px/40px) > `div.fl-card` (max 440px, giữa, cột, canh giữa chữ, gap 14px, padding `32px 24px 24px`): `span.fl-badge-icon` (icon 30) + `h1.fl-h2` 20/26 + `p.fl-p`; khối còn giữ (nền `--surface-sunken`, `--radius-md`, padding 14px, cột gap 10px: `cb-hold-timer` + `span` 14/20 `Ghế <strong>…</strong> vẫn được giữ cho bạn.`) + 2 nút lg block (primary icon `rotate-ccw`, secondary); khối hết giờ (nền `--warning-soft`, icon `hourglass` 18 màu `--warning`, chữ trái 14/20) + 2 nút lg block (primary, ghost); `dl.fl-dl` (margin-top 6px, padding-top 16px, viền trên `1px dashed var(--line-strong)`, chữ trái): `Mã đơn` (mono 600, letter-spacing 0.04em), `Suất` (`movieTitle · formatTime(startsAt)`), `Số tiền`.
  - Đang tải ⇒ `cb-skeleton` giữ khung thẻ.
- `CheckoutPage.resolveHold` (sửa):
  - `ACTIVE` ⇒ như cũ; thêm: `latestOrderId(h, holdId)` có ⇒ `getOrder` (lỗi thì bỏ qua) — bước `failed` ⇒ điền sẵn họ tên/SĐT/email, **không** khoá ô (đơn mới sẽ tạo lại).
  - `CONVERTED` ⇒ `latestOrderId(h, holdId)` thay cho `findOrderByHold`; không có ⇒ hộp thoại hết giờ như cũ; có ⇒ `getOrder`, `saveOrder(...)` (khôi phục khi mất `cb-order`), rồi như cũ (chờ trả ⇒ điền sẵn + khoá ô + hạn theo `paymentExpiresAt`; xong ⇒ sang màn của đơn).
- Route `don/:id/that-bai` → `FailedPage`.

- [ ] **Step 1: Test đỏ.**
  - `failed.model.spec.ts`: `failReason({status:'CANCELLED', paymentStatus:'FAILED'}) === 'failed'`; `paymentStatus: 'CANCELLED'` ⇒ `cancelled`; `paymentStatus` null ⇒ `failed`; `EXPIRED` ⇒ `expired`.
  - `order.store.spec.ts`: `'latestOrderId'` — `{ orderId: 'o2' }` ⇒ `'o2'` dù có đơn lưu khác; `orderId` null + `saveOrder` 2 đơn cùng lượt giữ (giả `Date` tăng dần) ⇒ đơn lưu sau; không có gì ⇒ `null`.
  - `failed.page.spec.ts` (`HttpTestingController`; `saveOrder({orderId:'o1', holdId:'h1', holdToken:'t1', showtimeId:'s1', …})` trừ test đầu; đơn mẫu `MX-7K3Q9P`, `Hành Tinh Cuối Cùng` 19:30, F7 + F8, 190 000, `cinemaId 'c1'`; giả `Date`; `Router.navigate` spy):
    - `'không có đơn đã lưu'` ⇒ `Không mở được đơn trên trình duyệt này`, link `Tra cứu vé` → `/tra-cuu`, không request.
    - `'thất bại, ghế còn giữ'`: đơn `CANCELLED` `paymentStatus FAILED`; `GET /holds/h1` header `X-Hold-Token: t1` ⇒ `ACTIVE`, hạn = giờ server + 6:10 ⇒ `Thanh toán không thành công`, mô tả đúng, `.cb-timer` `06:10`, `Ghế F7, F8 vẫn được giữ cho bạn.`, `Thử thanh toán lại` `href="/suat/s1/thanh-toan"`, `Đổi ghế` `href="/suat/s1/chon-ghe"`, dl `MX-7K3Q9P` / `Hành Tinh Cuối Cùng · 19:30` / `190.000\u00a0₫`; `loadHold('s1')?.holdId === 'h1'`.
    - `'đã hủy, hết giờ giữ ghế'`: `paymentStatus CANCELLED`, hold `EXPIRED` ⇒ `Bạn đã hủy thanh toán`, `Chưa có khoản tiền nào bị trừ.`, `Đã hết thời gian giữ ghế. Ghế F7, F8 đã được nhả cho người khác.`, `Chọn lại ghế` `href="/suat/s1/chon-ghe"`, `Về trang chủ rạp` `href="/?cum=c1"`; không có `Thử thanh toán lại`; `loadHold('s1')` null.
    - `'đơn hết hạn thanh toán'`: `EXPIRED` ⇒ `Đơn đã hết hạn thanh toán`.
    - `'đơn chưa thất bại thì chuyển'`: `PAID` ⇒ `navigate(['/don','o1','ve'], { replaceUrl: true })`; `PENDING_PAYMENT` ⇒ `['/don','o1','xac-nhan']`.
    - `'lượt giữ đã có đơn mới chờ trả thì về màn 4'`: hold `CONVERTED` `orderId 'o2'`; `GET /orders/o2` ⇒ `PENDING_PAYMENT` ⇒ `navigate(['/suat','s1','thanh-toan'], { replaceUrl: true })`; `loadOrder('o2')` có; `loadHold('s1')` có.
    - `'lượt giữ đã có đơn mới đã trả'` ⇒ `['/don','o2','ve']`.
    - `'hết giờ ngay trên trang'`: phát `expire` của `cb-hold-timer` ⇒ khối hết giờ; `loadHold('s1')` null.
    - `'về từ bfcache thì tải lại'`: phát `new PageTransitionEvent('pageshow', { persisted: true })` ⇒ có lại `GET /orders/o1`.
    - `'403 thì không mở được'`; `'mất mạng'` ⇒ `app-offline-state`, Thử lại ⇒ gọi lại.
  - `checkout.page.spec.ts` thêm:
    - `'thử lại sau thất bại thì điền sẵn người nhận'`: hold `ACTIVE` `orderId 'o1'`; `GET /orders/o1` ⇒ `CANCELLED`, `Nguyễn Minh Anh` ⇒ ô Họ tên có giá trị đó, `readOnly === false`; bấm Thanh toán ⇒ `POST /orders` mới.
    - `'mất đơn đã lưu vẫn trả tiếp'`: không `saveOrder`; hold `CONVERTED` `orderId 'o1'`; `GET /orders/o1` (header `t1`) ⇒ `PENDING_PAYMENT`, `paymentExpiresAt` +12 phút ⇒ ô khoá, `.cb-timer` `12:00`, không có dialog; `loadOrder('o1')` có.
    - `'đơn mới nhất theo server'`: `saveOrder` đơn `o-cu`; hold `CONVERTED` `orderId 'o2'` ⇒ request `GET /orders/o2`, không có `GET /orders/o-cu`.
    - Giữ nguyên `'lượt giữ hết hạn'`; thêm `'đã thành đơn nhưng không biết đơn nào'` (`CONVERTED`, `orderId` null, không đơn lưu) ⇒ dialog hết giờ.
  - `app.routes.spec.ts`: `/don/o1/that-bai` mở `FailedPage` (thay test trang tạm).
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; build development không lỗi.
- [ ] **Step 5: Playwright MCP** (`npm run start:booking`): giữ 2 ghế suất mở sau 4b, màn 4, Thanh toán ⇒ cổng `Thanh toán thất bại` ⇒ màn 5 ⇒ `/that-bai`.
  - **390×844** và **1440×900**: so `07-thanh-toan-that-bai.phone.png`, `.desktop.png`, sửa chênh lệch. Đồng hồ chạy tiếp theo hạn giữ (không về 10:00).
  - `Thử thanh toán lại` ⇒ màn 4 điền sẵn, sửa được; Thanh toán ⇒ cổng `paymentId` mới. Bấm Back 2 lần về `/that-bai` của đơn cũ ⇒ tự về màn 4 (đơn mới, ô khoá); Thanh toán ⇒ cùng `paymentId` của đơn mới. `Hủy và quay về rạp` ⇒ `/that-bai` đơn mới, chữ `Bạn đã hủy thanh toán`.
  - Hết giờ: `page.route('**/api/v1/booking/holds/*', …)` trả body thật nhưng `status: 'EXPIRED'`, tải lại ⇒ so `07-da-huy-het-gio.phone.png`; gỡ route. `page.clock.install()` + tải lại + `fastForward` quá hạn ⇒ khối hết giờ hiện ngay trên trang.
  - Mất `cb-order`: tạo đơn, xoá khoá `cb-order:<id>` trong `localStorage`, Back về màn 4 ⇒ điền sẵn + khoá + đồng hồ theo hạn thanh toán (không có hộp thoại hết giờ).
  - Bàn phím: Tab tới 2 nút, Enter đi đúng. Tương phản chữ thẻ (cả khối cảnh báo vàng) ⇒ AA. Không tràn ngang ở 390. Nhả lượt giữ đã tạo. Dừng dev server.
- [ ] **Step 6:** Tích mục 7 trong `PROGRESS.md`; ghi: lý do thất bại/hủy theo `paymentStatus`; đơn hết hạn chữ tự đặt; `Thử thanh toán lại` đi qua màn 4 (điền sẵn) thay vì thẳng cổng như link bản mẫu; đơn mới nhất của lượt giữ theo `HoldResult.orderId`, dự phòng `findOrderByHold`.
- [ ] **Step 7:** Commit `Màn 7 Thanh toán thất bại / đã hủy: còn giữ ghế thì thử lại qua màn 4 (điền sẵn), hết giờ thì chọn lại; màn 4 khôi phục đơn khi mất bản lưu`.

### Task 8: Màn 8 — Không giữ được ghế (trạng thái của `/don/:id/ve`)

**Files:**
- Create `projects/booking-web/src/app/pages/ticket/no-seat.ts`, `no-seat.css`, `no-seat.spec.ts`
- Modify `projects/booking-web/src/app/pages/ticket/ticket.page.ts`, `ticket.page.html`, `ticket.page.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 3 (`refundedAt`), Task 4; `CatalogApi.showtime`; `clearHold`; `TenantStore`; ui (`CinemaLogoComponent`, `StatusBadgeComponent`, `ButtonComponent`, `IconDirective`, `formatVND`, `formatTime`, `formatDateKey`, `vnDateKey`).
- Produces (`no-seat.ts`):
  - `refundedText(iso: string): string` ⇒ `formatTime(d) + ' · ' + formatDateKey(vnDateKey(d))` — `'2026-12-12T12:24:00Z'` ⇒ `'19:24 · 12/12/2026'`.
  - `NoSeatComponent` (`app-no-seat`), input `order: OrderView` (bắt buộc). Vẽ cả trang theo `d2-PaidNoSeat.dc.html`: `div.fl` > `fl-head` (`cb-cinema-logo` sm) > `main.fl-wrap` (24px/40px) > `div.fl-card` (max 460px, cột giữa, gap 14px, padding `32px 24px 24px`): `fl-badge-icon` (`--danger-soft`/`--danger`, icon `triangle-alert` 30); `h1.fl-h2` 20/26 `text-wrap: balance`; `p.fl-p` (ghế `seats.map(label).join(', ')`); khối hoàn tiền (`REFUNDED`: nền `--success-soft`, dòng `--success` 14/20/700 icon `circle-check` 18 + `Chúng tôi đã hoàn tiền tự động`; `PAID_NO_SEAT`: nền `--warning-soft`, `--warning`, icon `clock`, `Chúng tôi đang hoàn tiền tự động`), số tiền 30/36/800 tabular, chú thích 13/18; `dl.fl-dl` (`Mã đơn` mono, `Trạng thái` = `cb-status-badge status="refunded"` hoặc `<cb-status-badge tone="warning" icon="clock">Đang hoàn tiền</cb-status-badge>`, `Hoàn lúc` chỉ khi có `refundedAt`); 2 nút lg block: primary `Chọn lại ghế suất này` (`a[cbButton]` → `/suat/:sid/chon-ghe`, `(click)` ⇒ `clearHold(sid)`), secondary `Xem suất khác`.
  - Khi mở: `catalog.showtime(showtime.id)` ⇒ `Xem suất khác` → `/phim/<movie.id>` `?ngay=vnDateKey(startsAt)`; lỗi 404/400 ⇒ ẩn `Chọn lại ghế suất này` (suất đã hủy), `Xem suất khác` → `/` `?cum=<cinemaId>&ngay=`; chưa về / lỗi khác ⇒ dùng link trang chủ đó.
- `TicketPage`: `PAID_NO_SEAT`/`REFUNDED` ⇒ chỉ vẽ `app-no-seat [order]` (không có hero vé); bỏ `PlaceholderPage` khỏi `imports`.

- [ ] **Step 1: Test đỏ.**
  - `no-seat.spec.ts` (đơn `REFUNDED`, `refundedAt '2026-12-12T12:24:00Z'`, suất `s1` `2026-12-12T12:30:00Z`, `cinemaId 'c1'`; `provideRouter([])`, `HttpTestingController`):
    - `'đã hoàn tiền'`: đủ chữ Global Constraints (ghế `F7, F8`), `190.000\u00a0₫`, `MX-7K3Q9P`, badge `Đã hoàn tiền`, `Hoàn lúc` + `19:24 · 12/12/2026`; flush `GET /api/v1/core/public/showtimes/s1` (`movie.id 'm1'`) ⇒ `Xem suất khác` `href="/phim/m1?ngay=2026-12-12"`; `Chọn lại ghế suất này` `href="/suat/s1/chon-ghe"`, bấm ⇒ `loadHold('s1')` null.
    - `'đang hoàn tiền'`: `PAID_NO_SEAT`, `refundedAt` null ⇒ `Chúng tôi đang hoàn tiền tự động`, `Đang hoàn tiền`, không có `Hoàn lúc`.
    - `'suất đã hủy'`: showtime 404 ⇒ không có `Chọn lại ghế suất này`; `Xem suất khác` `href="/?cum=c1&ngay=2026-12-12"`.
    - `refundedText` đúng ví dụ trên.
  - `ticket.page.spec.ts`: sửa `'không giữ được ghế'` ⇒ có `app-no-seat` và `Xin lỗi, chúng tôi không giữ được ghế cho bạn`, không có `Màn này làm ở bước`; `REFUNDED` cũng vậy.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; build development không lỗi.
- [ ] **Step 5: Playwright MCP:** đơn `PAID_NO_SEAT` thật cần webhook về sau 15 phút ⇒ dựng ảnh bằng route giả: lấy một đơn đã trả có `cb-order`, `page.route('**/api/v1/booking/orders/<id>', …)` trả body thật nhưng `status: 'REFUNDED'`, `refundedAt` = giờ hiện tại, rồi mở `/don/<id>/ve`. So `08-khong-giu-duoc-ghe.phone.png` (390) và `.desktop.png` (1440); đổi `PAID_NO_SEAT` ⇒ khối "đang hoàn". `Xem suất khác` ⇒ trang phim đúng ngày; `Chọn lại ghế suất này` ⇒ màn 3. Tương phản (cả khối xanh/vàng) ⇒ AA; không tràn ngang. (Luồng thật đã có test backend `WebhookApiTest`.) Dừng dev server.
- [ ] **Step 6:** Tích mục 8 trong `PROGRESS.md`; ghi: chữ "đang hoàn" tự đặt; `Xem suất khác` lấy phim qua `/public/showtimes/{id}`; suất bị hủy cũng rơi vào màn này nhưng giữ câu của thiết kế (chỉ ẩn nút chọn lại ghế); ảnh chụp bằng route giả.
- [ ] **Step 7:** Commit `Màn 8 Không giữ được ghế: xin lỗi, hoàn tiền tự động (đã hoàn / đang hoàn, giờ hoàn), chọn lại ghế hoặc xem suất khác`.

### Task 9: Màn 9 — Tra cứu vé (+ mở vé từ kết quả, bỏ trang tạm)

**Files:**
- Create `projects/booking-web/src/app/pages/lookup/lookup.model.ts`, `lookup.model.spec.ts`, `lookup.page.ts`, `lookup.page.html`, `lookup.page.css`, `lookup.page.spec.ts`
- Modify `projects/booking-web/src/app/pages/ticket/ticket.page.ts`, `ticket.page.spec.ts`, `app.routes.ts`, `app.routes.spec.ts`, `PROGRESS.md`
- Delete `projects/booking-web/src/app/pages/placeholder.page.ts` (và spec nếu có)

**Interfaces:**
- Consumes: Task 4 (`BookingApi.lookup`, `saveLookup`, `lastLookup`), `normalizePhone` (`pages/checkout/checkout.model.ts`), `ticketDate` (`pages/ticket/ticket.model.ts`), `formatLabel` (4a), seat-map `SEAT_TYPES` + `toSeatType`, ui (`FieldComponent`, `FieldInputDirective`, `ButtonComponent`, `PosterComponent`, `AgeRatingComponent`, `StatusBadgeComponent`, `CinemaLogoComponent`, `EmptyStateComponent`, `ErrorStateComponent`, `IconDirective`, `toRating`, `formatVND`, `formatTime`).
- Produces (`lookup.model.ts`):
  - `interface LookupForm { code: string; phone: string }`; `normalizeCode(s: string): string` = bỏ mọi khoảng trắng + chữ hoa.
  - `validateLookup(f: LookupForm): Partial<Record<keyof LookupForm, string>>` — mã rỗng sau `normalizeCode`; SĐT sau `normalizePhone` không khớp `^0\d{9}$`. Chữ ở Global Constraints.
  - `lookupSeatLines(o: OrderView): { label: string; meta: string; badge: string | null }[]` — theo `o.seats`: `label 'Ghế ' + seat.label`, `meta '· ' + (type ? SEAT_TYPES[toSeatType(type)] + ' · ' : '') + formatVND(price)`; `badge` theo vé cùng nhãn: `VALID` ⇒ `not_checked`, `USED` ⇒ `checked_in`, `VOID` ⇒ `cancelled`, không có vé ⇒ `null`.
  - `resultMeta(o: OrderView): { heading: string; place: string; when: string; status: string; open: 'ticket' | 'noseat' | null }` — `heading 'Kết quả · 1 đơn, ' + seats.length + ' vé'`; `place` = `cinemaName · roomName` + (`format` ? ` · ${formatLabel(format, language ?? '', ' ')}` : ''); `when` = `formatTime(startsAt) + ' · ' + ticketDate(startsAt)`; `status` = `o.status.toLowerCase()` (khoá `STATUSES`); `open`: `PAID` ⇒ `ticket`, `PAID_NO_SEAT`/`REFUNDED` ⇒ `noseat`, khác ⇒ `null`.
- Produces `LookupPage` (`app-lookup-page`), input `ma?` (query):
  - Mở trang: `ma` ⇒ điền ô Mã đơn (`normalizeCode`), focus ô SĐT; `lastLookup()?.code === normalizeCode(ma)` ⇒ hiện lại kết quả đó (không gọi API).
  - Gửi (`form novalidate (submit)`, Enter trong ô): lỗi ⇒ hiện dưới ô + focus ô lỗi đầu; đang gửi ⇒ bỏ qua; `lookup(normalizeCode(code), phone.trim())` ⇒ kết quả; `router.navigate([], { queryParams: { ma: code }, replaceUrl: true })` (**không** đưa SĐT lên URL).
  - Lỗi: 404 ⇒ `cb-empty-state icon="search"` `Không tìm thấy vé`; `RATE_LIMITED` ⇒ `cb-empty-state icon="clock"` `Bạn tra cứu quá nhiều lần`; `NETWORK` ⇒ `cb-error-state kind="offline" [compact]="true"`; khác ⇒ `kind="error"` compact. Đều nằm ở cột kết quả, `role` sẵn của component.
  - `Mở vé` / `Xem chi tiết` ⇒ `saveLookup(o)` + `navigate(['/don', o.id, 've'])`.
  - Bố cục theo `d2-Lookup.dc.html`: `div.fl` > `fl-head` (`a.fl-iconlink` `aria-label="Về trang chủ rạp"` icon `chevron-left` 22 → `/`; `cb-cinema-logo` sm) > `main.fl-wrap` (padding 12px/40px) > `div.fl-cols.fl-cols--side`: `form` (cột gap 16px, `aria-labelledby="tcv"`; `h1#tcv.fl-display` 26/32, `p.fl-p`; `cb-text-field` `Mã đơn` lg `prefixIcon="ticket"` + `input cbInput [mono]="true" autocomplete="off"`; `Số điện thoại` lg `prefixIcon="smartphone"` + `input type="tel" inputmode="tel" autocomplete="tel"`; `button[cbButton] type="submit"` primary lg block icon `search` `Tra cứu`, `[loading]` khi gửi) + `section aria-labelledby="kq"` (chỉ khi có kết quả/lỗi; `h2#kq.fl-micro`; `article.fl-card` padding 16px gap 14px: poster 56px + cột (h3 16/22/700 + `cb-age-rating` nếu có, `span.fl-cap` `place`, `span` 14/20/600 tabular `when`, `cb-status-badge`), `ul` (viền trên `1px solid var(--line)`, mỗi `li` padding 12px 0 viền dưới: `span` 15/20/600 `label` + `span.fl-cap` `meta`, badge nếu có), chân (mã mono 13/20 `--ink-muted` + nút secondary icon `qr-code` `Mở vé` hoặc `Xem chi tiết`)).
- `TicketPage.load`: `loadOrder(id)` có ⇒ hỏi API như cũ; không có mà `lastLookup()?.id === id` ⇒ dùng đơn đó (không gọi API, cùng nhánh trạng thái); còn lại ⇒ không mở được.
- Route `tra-cuu` → `LookupPage`; xoá `PlaceholderPage` (không còn route `todo`).

- [ ] **Step 1: Test đỏ.**
  - `lookup.model.spec.ts`: `normalizeCode(' mx 7k3q9p ') === 'MX7K3Q9P'`; `validateLookup({code:'', phone:''})` ⇒ 2 lỗi đúng chữ; `'+84 912.345.678'` hợp lệ; `lookupSeatLines` (F7 VIP 95 000 vé `VALID`, F8 vé `USED`, ghế `type null`) ⇒ `{label:'Ghế F7', meta:'· VIP · 95.000\u00a0₫', badge:'not_checked'}`, F8 `checked_in`, ghế không loại ⇒ `meta '· 95.000\u00a0₫'`; `resultMeta` ⇒ `heading 'Kết quả · 1 đơn, 2 vé'`, `place 'Mây Xanh Quận 1 · Phòng 3 · 2D Phụ đề'`, `when '19:30 · T7 · 12/12/2026'`, `open` theo 3 nhóm trạng thái; suất thiếu snapshot ⇒ `place` không chứa `null`.
  - `lookup.page.spec.ts` (`HttpTestingController`, `Router.navigate` spy, `sessionStorage.clear()`, TenantStore giả):
    - `'chuẩn hoá mã và SĐT'`: nhập `' mx7k3q9p '`, `'+84 912 345 678'`, bấm `Tra cứu` ⇒ `POST /api/v1/booking/tickets/lookup` body `{code:'MX7K3Q9P', phone:'+84 912 345 678'}`.
    - `'lỗi form'`: trống ⇒ không request, 2 lỗi, focus ô Mã đơn.
    - `'kết quả đã trả'`: flush đơn `PAID` ⇒ `Kết quả · 1 đơn, 2 vé`, `Ghế F7`, `Chưa soát`, `Đã thanh toán`, `MX7K3Q9P`, nút `Mở vé`; bấm ⇒ `lastLookup().id === 'o1'`, `navigate(['/don','o1','ve'])`.
    - `'URL chỉ có mã đơn'`: sau khi có kết quả ⇒ `navigate([], { queryParams: { ma: 'MX7K3Q9P' }, replaceUrl: true })`; không lời gọi nào có SĐT trong `queryParams`.
    - `'không tìm thấy'` (404) ⇒ `Không tìm thấy vé`; `'quá nhiều lần'` (429 `RATE_LIMITED`) ⇒ `Bạn tra cứu quá nhiều lần`, `Bạn thử lại sau 1 phút nhé.`; `'mất mạng'` ⇒ `Mất kết nối mạng`.
    - `'nhận ?ma='`: `setInput('ma','mx7k3q9p')` ⇒ ô Mã đơn `MX7K3Q9P`, `document.activeElement` là ô SĐT; có `saveLookup` đơn cùng mã trước ⇒ kết quả hiện ngay, không request.
    - `'đơn chưa trả không có nút mở vé'` (`CANCELLED` ⇒ badge `Đã hủy`, không `Mở vé`); `'không giữ được ghế'` (`REFUNDED` ⇒ nút `Xem chi tiết`).
    - `'suất cũ không lộ null'`: đơn thiếu snapshot ⇒ `textContent` không có `null`/`undefined`.
  - `ticket.page.spec.ts`: `'mở vé từ tra cứu'`: không `saveOrder`, `saveLookup(đơn PAID 'o1')` ⇒ có `cb-ticket-card`, không request; `'tra cứu đơn khác'`: `lastLookup` là `o2` ⇒ `Không mở được đơn trên trình duyệt này`.
  - `app.routes.spec.ts`: `/tra-cuu` mở `LookupPage`; không route nào còn `data.kind === 'todo'`.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces; xoá `placeholder.page.ts`.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; build development không lỗi.
- [ ] **Step 5: Playwright MCP** (đơn thật đã trả, ghi mã + SĐT lúc tạo):
  - **390×844** và **1440×900** `/tra-cuu`: nhập mã chữ thường + SĐT có dấu cách, `Tra cứu` ⇒ so `09-tra-cuu-ve.phone.png`, `.desktop.png`, sửa chênh lệch. URL chỉ có `?ma=`.
  - `Mở vé` ⇒ vé điện tử (QR); tải lại ⇒ vẫn hiện; Back ⇒ kết quả còn. Browser context mới, mở `/tra-cuu?ma=<mã>` ⇒ ô mã điền sẵn, focus ô SĐT; tra ⇒ `Mở vé` được dù không có `cb-order`.
  - Màn 5 quá 30 giây `Tra cứu vé bằng mã đơn` và `Tra cứu vé` của màn 6 ⇒ tới đây.
  - Quá giới hạn: tra sai 11 lần trong 1 phút ⇒ `Bạn tra cứu quá nhiều lần`; đợi 1 phút.
  - Bàn phím: Tab nút về → Mã đơn → SĐT → `Tra cứu` → `Mở vé`; Enter trong ô SĐT gửi form; lỗi đọc được (`aria-describedby`). Tương phản `.fl-cap`, badge, mã mono ⇒ AA. Không tràn ngang ở 390. Dừng dev server.
- [ ] **Step 6:** Tích mục 9 trong `PROGRESS.md`; ghi: kết quả tra cứu giữ trong `sessionStorage` để mở vé không cần token (spec §5.5); chữ lỗi/không tìm thấy/quá giới hạn tự đặt; đơn chưa trả không có nút mở vé; trạng thái trước khi tra (thiết kế không có): chỉ có form.
- [ ] **Step 7:** Commit `Màn 9 Tra cứu vé: mã đơn + SĐT, kết quả kèm vé đã soát/chưa soát, mở vé từ kết quả không cần token, báo quá giới hạn; bỏ trang tạm`.

### Task 10: Màn 3 — đơn chờ trả của lượt giữ: tiếp tục thanh toán hoặc hủy đơn để đổi ghế

**Files:**
- Modify `projects/booking-web/src/app/pages/seats/seat-selection.ts`, `seat-selection.spec.ts`, `seats.page.ts`, `seats.page.html`, `seats.page.spec.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 2 (`POST /orders/{id}/cancel`), Task 3 (`HoldResult.orderId`), Task 4 (`BookingApi.cancelOrder`), Task 7 (`latestOrderId` ở `shared/order.store.ts`), 4b (`saveOrder`, `orderLink`, `orderStep`); ui `DialogComponent`, `ToastService`.
- Produces (`SeatSelection`):
  - `interface PendingOrder { orderId: string; code: string; labels: string[] }`; `pendingOrder: Signal<PendingOrder | undefined>`.
  - `reconcileStoredHold`: `getHold` trả `CONVERTED` ⇒ `latestOrderId(r, holdId)` ⇒ `getOrder`; đơn `PENDING_PAYMENT` ⇒ `saveOrder(...)`, **giữ** `cb-hold`, đặt `pendingOrder`, trả `false`; đơn khác hoặc không có ⇒ `clearHold` như cũ.
  - `apply` (bấm ghế khi chưa có lượt giữ, đối soát bản lưu) gặp `pendingOrder` ⇒ hoàn tác ghế vừa bấm, **không** tạo lượt giữ mới.
  - `cancelPending(): Promise<'cancelled' | 'paid' | 'failed'>` — `cancelOrder(orderId, holdToken)`: thành công ⇒ xoá `pendingOrder`, toast `success` (chữ ở Global Constraints), khôi phục lại lượt giữ (ACTIVE ⇒ ghế của tôi + đồng hồ); `ORDER_ALREADY_PAID` ⇒ `'paid'`; `ORDER_NOT_PENDING` ⇒ khôi phục lại (lượt giữ đã đổi trạng thái); lỗi khác ⇒ toast `danger` `e.message`, `'failed'`.
- `SeatsPage`: `cb-dialog` mở khi `pendingOrder()`, `[dismissible]="false"`, chữ ở Global Constraints (ghế `labels.join(', ')`): primary `Tiếp tục thanh toán` → `navigate(['/suat', id, 'thanh-toan'])`; secondary `Hủy đơn và chọn lại ghế` (`[loading]` khi chờ) ⇒ `cancelPending()`, `'paid'` ⇒ `navigate(['/don', orderId, 'xac-nhan'])`. Màn 4 không đổi: nút `Quay lại chọn ghế` vẫn về màn 3, hộp thoại lo phần còn lại.
- *(Bỏ Task 2 ⇒ không có `cancelPending` và nút thứ hai; mô tả thay theo Global Constraints.)*

- [ ] **Step 1: Test đỏ.**
  - `seat-selection.spec.ts`:
    - `'lượt giữ có đơn chờ trả'`: `saveHold('s1', {holdId:'h1', holdToken:'t1', …})`; `init` ⇒ `GET /holds/h1` flush `CONVERTED` `orderId 'o1'`; `GET /orders/o1` ⇒ `PENDING_PAYMENT` `MX-7K3Q9P` F7, F8 ⇒ `pendingOrder()` = `{orderId:'o1', code:'MX-7K3Q9P', labels:['F7','F8']}`; `loadHold('s1')` vẫn có; `mine` rỗng.
    - `'đơn của lượt giữ đã xong'`: `GET /orders/o1` ⇒ `PAID` ⇒ `pendingOrder()` undefined, `loadHold('s1')` null.
    - `'có đơn chờ trả thì bấm ghế không tạo lượt giữ'`: sau test đầu, `toggle(A1, true)` ⇒ không có `POST /holds`, `mine` rỗng.
    - `'hủy đơn rồi giữ lại ghế'`: sau test đầu, `cancelPending()` ⇒ `POST /orders/o1/cancel` header `X-Hold-Token: t1`; flush `CANCELLED` ⇒ `GET /holds/h1` flush `ACTIVE` ⇒ `mine` = F7, F8, có `expiresAt`, toast `Đã hủy đơn MX-7K3Q9P. Bạn chọn lại ghế nhé.`, trả `'cancelled'`.
    - `'hủy đúng lúc đã trả'`: flush 409 `ORDER_ALREADY_PAID` ⇒ trả `'paid'`, `pendingOrder()` vẫn có.
    - `'cổng bận khi hủy'`: 502 ⇒ toast `danger`, trả `'failed'`.
  - `seats.page.spec.ts`: `'hộp thoại đơn chờ trả'` (đặt `pendingOrder` ⇒ dialog `Bạn đang có đơn chờ thanh toán`, chữ ghế + mã, không có nút `Đóng`; `Tiếp tục thanh toán` ⇒ `navigate(['/suat','s1','thanh-toan'])`); `'đã trả thì sang xác nhận'` (`cancelPending` trả `'paid'` ⇒ `navigate(['/don','o1','xac-nhan'])`).
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; build development không lỗi.
- [ ] **Step 5: Playwright MCP** (390 và 1440): giữ 2 ghế, màn 4, Thanh toán ⇒ cổng; Back ⇒ màn 4 (ô khoá); `Quay lại chọn ghế` ⇒ màn 3 có hộp thoại. `Tiếp tục thanh toán` ⇒ màn 4. Quay lại, `Hủy đơn và chọn lại ghế` ⇒ hộp thoại đóng, 2 ghế "bạn đang chọn", đồng hồ chạy tiếp, toast; đổi 1 ghế, `Tiếp tục` ⇒ màn 4 điền sẵn (đơn cũ đã hủy) ⇒ Thanh toán ⇒ cổng mới. Mở lại `payUrl` cũ ⇒ `Giao dịch đã hủy`. Đua: `page.route('**/orders/*/cancel', …)` trả 409 `ORDER_ALREADY_PAID` ⇒ sang `/don/<id>/xac-nhan`. Esc không đóng hộp thoại; focus vào nút đầu. Tương phản ⇒ AA. Nhả lượt giữ. Dừng dev server.
- [ ] **Step 6:** `PROGRESS.md` mục 3 thêm dòng: lượt giữ đã thành đơn chờ trả ⇒ hộp thoại tiếp tục/hủy (chữ tự đặt), hủy ở cổng trước rồi ghế về lượt giữ.
- [ ] **Step 7:** Commit `Chọn ghế: lượt giữ đang có đơn chờ trả thì hỏi tiếp tục thanh toán hay hủy đơn để đổi ghế (ghế về lại lượt giữ)`.

### Task 11: Vòng trọn trên trình duyệt, kiểm tổng, PR

**Files:** Modify `PROGRESS.md`

- [ ] **Step 1: Vòng trọn** ở 390×844, `http://may-xanh.localhost:4200`, suất mở sau 4b:
  - Giữ 2 ghế → màn 4 → cổng `Thanh toán thất bại` → màn 5 → màn 7 (còn giữ) → `Thử thanh toán lại` → màn 4 điền sẵn → cổng `Thanh toán thành công` → màn 5 → màn 6. `curl GET /orders/<id mới>` ⇒ `PAID`; đơn cũ ⇒ `CANCELLED`, `paymentStatus FAILED`.
  - `Tra cứu vé` ở màn 6 → tra bằng mã + SĐT → `Mở vé` ⇒ cùng QR với màn 6.
- [ ] **Step 2: Ca biên trên trình duyệt:**
  - Rạp tắt bán online (curl) khi đang ở màn 4 với lượt giữ `ACTIVE` ⇒ bấm Thanh toán ⇒ trang tạm ngưng; đơn đã tạo trước đó (cổng mở ở tab khác) vẫn trả được và hiện vé. Bật lại cờ.
  - Hải Đăng (`hai-dang.localhost:4200`) màn 7, 9, trang tạm ngưng ở 390 ⇒ `--brand` `#d93b0c` trên nút chính.
  - `http://localhost:4200/tra-cuu` ⇒ không tìm thấy rạp (slug null, không gọi API).
  - Console không có lỗi ngoài các 404/409/429 cố ý.
- [ ] **Step 3:** `PROGRESS.md`: tích mục 10, ghi vòng trọn + ca biên, các quyết định (cờ bán online ở cài đặt rạp, chặn màn 1–4; khách tự hủy đơn để đổi ghế; giới hạn tra cứu 10 lần/phút/IP; `paymentStatus`/`refundedAt`/`HoldResult.orderId`; kết quả tra cứu trong `sessionStorage`), chênh lệch còn lại so với ảnh, minor để sau.
- [ ] **Step 4:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh.
- [ ] **Step 5:** Commit `PROGRESS: bước 4 xong — màn 7–10, tra cứu, bán online trên backend thật`. Push nhánh, mở PR base `main` tiêu đề `Bước 4c: booking-web màn 7–10 (thất bại, không giữ được ghế, tra cứu, trạng thái đặc biệt)`; mô tả: tóm tắt theo task, kết quả kiểm, bảng So màn với API, dòng **"Phụ thuộc DungTran1504/cinema-be#<số PR Task 3> (merge trước)"**, minor để sau. Không ghi mật khẩu. Xem CI một lần. Không merge.
- [ ] **Step 6:** `docker compose --profile apps stop` trong `cinema-be` (giữ container). Báo người dùng Docker Desktop vẫn mở. Cập nhật HANDOFF mục 5 + mục 7 (việc tiếp theo: bước 5 — Quầy, vé in 80 mm, Soát vé).
