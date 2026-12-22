# cinema-fe bước 5 (Bán tại quầy, vé in 80 mm, Soát vé) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Thu ngân đăng nhập, bán vé tại quầy (tiền mặt, thẻ) trên cùng sơ đồ ghế trực tiếp với khách online và in vé 80 mm; nhân viên soát vé quét QR hoặc nhập mã tay ở cửa phòng chiếu. Tất cả trên backend thật.

**Architecture:**
- `cinema-be` (1 PR, merge trước PR FE): bán quầy gọi lại không tạo đơn thứ hai và không mất vé; quầy giữ tối đa 20 ghế mỗi đơn; `availability` có số ghế đã bán/đang giữ; soát vé nhận mã in trên vé và danh sách suất được phép, kết quả đủ dữ liệu để hiện lý do.
- `cinema-admin`: lần đầu có đăng nhập (kéo màn Đăng nhập từ bước 6 lên), `SessionStore` + interceptor Bearer tự làm mới token, guard theo vai trò. `/quay` gồm hàm thuần (`pos.model`), `CounterCart` (lượt giữ của thu ngân, gọi API nối đuôi) và trang; `/soat-ve` gồm `QrScanner` (camera + jsQR), `GateSession` (luồng quét → kết quả 1,5 giây) và trang.
- Lib: `ui` thêm `cb-occupancy-bar`, `cb-ticket-print`; `api-client` thêm API nhân viên; vài hàm của booking-web chuyển lên lib để dùng chung.

**Tech Stack:** Angular 21.2 (zoneless, signals), Vitest + jsdom + `HttpTestingController`; `jsqr` 1.4.0 (gói mới, Apache-2.0, chỉ cài khi người dùng đã đồng ý); Java 21 + Spring Boot + Testcontainers; Docker Compose (Jib build image); Playwright MCP.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.3 (theme), §5.5 (Đăng nhập nhân viên), §5.6 (OccupancyBar hỏi 15 giây/lần), §5.8 (soát vé: bỏ qua mã đọc lặp, kiểm camera), §5.9 (bước 5), §5.10. Hệ thống: `2026-12-06-cinema-booking-design.md` §8.4, §8.5, §11. Nguồn giao diện (trong `cinema-fe/docs/design/`):
- `screens/SCREENS.md` mục "Tại quầy và cửa phòng chiếu" + dòng Đăng nhập; `screens/source/d3-Pos*.dc.html`, `pos.css`, `d3-Print.dc.html`, `d3-Gate*.dc.html`, `gate.css`, `d4-Login.dc.html`, `d5-State.dc.html` (`kind=session`), `admin.css`.
- Ảnh `screens/cinema-admin/`: `ban-tai-quay.1366.png`, `.da-thanh-toan.1366.png`, `.the.1920.png`, `ve-in-80mm.png`, `soat-ve.{dang-quet,hop-le,ve-da-dung,sai-suat,ve-rap-khac,ve-da-huy,nhap-ma-tay}.phone.png`, `dang-nhap.png`, `trang-thai.het-phien.png`.
- `INTERACTIONS.md` §1, §2, §5, §6, §8; brief `reference/specs/2026-12-07-cinema-booking-ui-ux-brief.md` §8.8–8.10; `reference/react/booking.jsx` (`TicketCard` `variant="print"`), `reference/react/admin.jsx` (`OccupancyBar`).

## So màn với API (§5.10)

Đã so 22/12 với code `cinema-be` (main `84e844b`) và `cinema-fe` (main `38d9f98`).

| Màn | Hiển thị | Nguồn (endpoint → trường) | Kết quả |
|---|---|---|---|
| Đăng nhập | Email, mật khẩu, vào màn theo vai trò | `POST /core/auth/login` → `accessToken, refreshToken, expiresIn, user{name, roles, tenantId, cinemaIds}`; `refresh` xoay vòng; 401 `INVALID_CREDENTIALS`, 429 `TOO_MANY_ATTEMPTS` | Backend OK. FE **chưa có gì** (app trống, không route, không interceptor) ⇒ Task 3, 4 (câu 1) |
| Đăng nhập | `Quên mật khẩu?` | không có API, không có email (brief §13) | Bỏ link (không để link chết) |
| Quầy | Tên rạp, logo, màu | `GET /core/public/tenant` với Bearer (rạp lấy từ claim `tid`, không cần `X-Tenant`) | OK |
| Quầy | Cụm đang làm, địa chỉ in trên vé | `GET /core/admin/cinemas` → `id, name, address` (đã lọc theo `cinemaIds`) | OK. Thiết kế không có ô chọn cụm, nhân viên có thể thuộc nhiều cụm ⇒ FE thêm ô chọn khi > 1 cụm |
| Quầy, Soát vé | `Quầy 2`, `Cửa 1` | không có khái niệm quầy/cửa | **Thiếu lớn** ⇒ bỏ phần này khỏi chữ (câu 3) |
| Quầy | Suất hôm nay: giờ, phim, phòng, định dạng, giá | `GET /core/admin/showtimes?cinemaId&date` (gồm cả nháp/hủy ⇒ lọc `ON_SALE`) | OK |
| Quầy | Phân loại tuổi, giờ hết phim `19:30 – 21:38` | `ShowtimeView` không có tuổi; `endsAt` gồm 15 phút dọn phòng (21:53) | Không sửa backend: ghép `GET /core/admin/movies` theo `movieId`, giờ hết = `startsAt + durationMinutes` |
| Quầy | OccupancyBar: đã bán / đang giữ / sức chứa | `availability` chỉ có `available, total` | **Thiếu nhỏ** ⇒ Task 1: thêm `sold`, `held` |
| Quầy | Sơ đồ thu ngân, online giữ / quầy khác giữ | `GET /booking/showtimes/{id}/seats` + `/ws` → `heldBy ONLINE/COUNTER` | OK (`/ws` không cần đăng nhập) |
| Quầy | Giữ nhiều ghế một lần, bỏ ghế, bỏ hết, đồng hồ | `/booking/holds…` với Bearer ⇒ chủ là thu ngân, không có `holdToken`, không giới hạn tốc độ | OK |
| Quầy | `maxSeats: 20` | `HoldService` dùng chung `maxSeatsPerHold` (tối đa 10, mặc định 8) cho cả quầy | **Thiếu nhỏ** ⇒ Task 1 (câu 2) |
| Quầy | Tiền mặt / Thẻ ⇒ đơn đã trả + vé | `POST /booking/counter/orders {holdId, paymentMethod: CASH\|CARD}` → `OrderView` (`tickets[].qr` dạng `T.…`) | OK |
| Quầy | Bấm lại sau khi mất phản hồi | Lượt giữ đã `CONVERTED` ⇒ 410 `HOLD_EXPIRED`: tiền đã thu, ghế đã bán, **không có vé để in** | **Thiếu nhỏ** ⇒ Task 1: trả lại đơn đã tạo |
| Quầy | Khách đưa, tiền thối | không lưu ở backend | OK: chỉ tính ở FE |
| Vé in | Mã từng vé `Q2-0418-1` | `TicketView` chỉ có `id` (UUID) | **Thiếu nhỏ** ⇒ Task 2: `code` = `<mã đơn>-<thứ tự>` (câu 4) |
| Vé in | Rạp, cụm, địa chỉ, phim, tuổi, định dạng, giá từng ghế, QR | `OrderView.showtime.*`, `seats[].price`, `tickets[].qr` + rạp/cụm ở trên | OK |
| Soát vé | Quét QR | `POST /booking/checkin {qr, showtimeId}` → `result, seatLabels, roomName, startsAt, usedAt` | OK |
| Soát vé | Nhập mã tay | chỉ nhận chuỗi QR đã ký | **Thiếu nhỏ** ⇒ Task 2: nhận `code` (câu 4) |
| Soát vé | `Tất cả suất hôm nay` | bỏ `showtimeId` ⇒ nhận vé của **mọi ngày**, vé ngày mai bị đánh dấu đã dùng | **Thiếu nhỏ** ⇒ Task 2: `showtimeIds` (đúng các suất trong ô chọn) |
| Soát vé | Phim, `2 khách` (ghế đôi tính 2), mã đơn, cụm | `CheckinResult` không có | **Thiếu nhỏ** ⇒ Task 2 |
| Soát vé | `Đã vào 86 / 120`, còn 34 khách | `GET /booking/checkin/stats?showtimeId` → `checkedIn, sold` (đếm vé, một suất) | **Thiếu nhỏ** ⇒ Task 2: nhiều suất + đếm khách |
| Soát vé | `đã quét ở Cửa 1` | không lưu ai/ở đâu | Bỏ (cùng câu 3) |
| Soát vé | `Vé đã bị hủy` | `VOID` có trong kết quả, nhưng **không luồng nào tạo vé `VOID`** (hủy suất bị chặn khi đã có vé, không có API hủy vé/hoàn tiền) | **Thiếu lớn (tính năng mới)** ⇒ vẫn dựng kết quả này, kiểm bằng SQL trên DB local; hủy vé không làm ở bước 5 (câu 6) |

## Cần người dùng chốt

Các task viết theo đề xuất; đổi ý thì sửa theo dòng "Không đồng ý".

1. **Kéo màn Đăng nhập từ bước 6 lên bước 5 (Task 4).** Quầy và Soát vé đều cần JWT nhân viên; bước 6 mới có màn Đăng nhập. Đề xuất **làm luôn màn Đăng nhập thật** theo `d4-Login` cùng phiên, guard và hộp thoại hết phiên; khung thanh bên, Tổng quan và luồng "Đổi mật khẩu" vẫn để bước 6. Không đồng ý ⇒ Task 4 chỉ làm form tối giản, bước 6 dựng lại.
2. **Quầy giữ tối đa bao nhiêu ghế mỗi đơn (Task 1).** Thiết kế ghi 20, backend đang dùng chung mức online (8). Đề xuất **20 ghế cho quầy** (`max(20, mức của rạp)`), online giữ nguyên. Không đồng ý ⇒ bỏ phần đó ở Task 1, FE dùng `TenantInfo.maxSeatsPerHold`.
3. **"Quầy 2", "Cửa 1".** Backend không có quầy/cửa. Đề xuất **bỏ khỏi chữ** (`Mây Xanh Quận 1`, `Đơn mới`, `Đã gửi 2 vé tới máy in`, `Soát vé`). Khác: đặt tên máy, lưu trên trình duyệt (thêm một ô cài đặt, không có trong thiết kế).
4. **Mã vé (Task 2).** Đề xuất `<mã đơn>-<số thứ tự>`, ví dụ `9PUUA8UA-1`: suy ra từ thứ tự ghế trong đơn, không cần migration. Nhập tay nhận cả mã đơn (cả nhóm vào) lẫn mã vé (một ghế).
5. **Cài `jsqr` 1.4.0 (Task 9)** để đọc QR từ camera (280 KB trước nén, chỉ tải ở màn Soát vé). Lý do: Safari iOS không có `BarcodeDetector`; các gói thay thế cần WASM. Đề xuất **cài**; kiểm bằng camera giả, **chưa** thử điện thoại thật trong bước này (cần HTTPS trong mạng LAN: mkcert hoặc tunnel).
6. **Hủy vé / hoàn tiền tại quầy.** Chưa có trong backend và không có màn trong thiết kế. Đề xuất **không làm ở bước 5**, ghi vào PROGRESS để quyết khi làm màn Đơn hàng (bước 6).

## Global Constraints

- **Trước khi bắt đầu:** người dùng đã duyệt kế hoạch này và trả lời 6 câu trên.
- **Nhánh:**
  - `cinema-be` (Task 1–2, 1 PR): `cd ~/Workspace/cinema-booking/cinema-be && git fetch origin && git switch -c feat/buoc-5-quay-soat-ve --no-track origin/main`. File chưa theo dõi (`docs/design-handoff*`, `docs/experiments/raw/*`): để nguyên, chỉ `git add` đúng file.
  - `cinema-fe` (Task 3–11, 1 PR): `cd ~/Workspace/cinema-booking/cinema-fe && git fetch origin && git switch -c feat/buoc-5-quay-soat-ve --no-track origin/main`. Dựng trên backend local chạy từ nhánh vá, không chờ PR backend merge. PR FE ghi "Phụ thuộc DungTran1504/cinema-be#<số> (merge trước)".
  - Java: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`. Dùng `npx ng` (không dùng `ng` toàn cục).
- Git: commit tiếng Việt, kết thúc bằng `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, mô tả kết thúc bằng `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Xem CI một lần. **Không bao giờ merge** (chỉ khi người dùng nói "duyệt"/"merge").
- Comment code tiếng Việt, ít, ngắn. TDD: test đỏ trước. Unit test FE không cần backend, camera hay máy in. Test tiền viết `'190.000\u00a0₫'`. Page spec chỉ giả `Date` (`vi.useFakeTimers({ toFake: ['Date'] })`); spec hàm thuần/class thường được giả hết timer.
- Màu, chữ, khoảng cách: chỉ token (`var(--…)`). `admin.css`, `pos.css`, `gate.css` chép nguyên vào `projects/cinema-admin/src/styles/` và khai **toàn cục** trong `angular.json` (như `flow.css`; để trong component sẽ vượt budget 8 kB). Style viết thẳng trong `.dc.html` chuyển vào CSS của trang; kích thước bố cục chép nguyên. Giữ DOM, class `pos-*`, `gt-*`, `ad-*`, `cb-*` và chữ của nguồn, trừ các chỗ kế hoạch ghi khác.
- **Theme:** không đặt `data-theme` trên `.pos`/`.gt` (đặt lại thì `tokens.css` khai lại `--brand`, che màu rạp — quyết định 4a). Soát vé đổi `data-theme` của `<html>` sang `dark` và `applyBrand(màu, 'dark')`; rời trang trả về `light`.
- **Route** (`cinema-admin`, cổng 4201): `/dang-nhap` (`?tiep=<đường dẫn>`), `/quay` (`?suat=<id>`), `/soat-ve`; `''` và `**` về màn theo vai trò. Quyền: `/quay` = `CASHIER, CINEMA_MANAGER, TENANT_OWNER`; `/soat-ve` = `TICKET_CHECKER, CINEMA_MANAGER, TENANT_OWNER` (khớp `StaffAccess.SELLERS/CHECKERS`).
- **Lưu trữ:** `cb-admin-refresh` (refresh token: `localStorage` khi bật "Ghi nhớ trên máy này", tắt thì `sessionStorage`); access token chỉ trong bộ nhớ. `localStorage['cb-admin-cinema']` = id cụm. `sessionStorage['cb-pos-hold']` = `{ showtimeId, holdId }`. Storage bị chặn thì chỉ mất tính năng, không ném lỗi. Không ghi token, mật khẩu ra console.
- **Hằng số:** `COUNTER_MAX_SEATS = 20`; hỏi `availability` và số khách đã vào mỗi 15 giây, tab ẩn thì dừng, hiện lại hỏi ngay; làm mới access token trước hạn 30 giây; kết quả soát vé 1 500 ms; bỏ qua mã vừa quét tới khi không thấy nó trong 3 000 ms; quét mỗi 120 ms; Enter ở màn đã thanh toán bị bỏ qua trong 600 ms đầu; `POST /counter/orders` quá 20 s, `POST /checkin` quá 10 s ⇒ `NETWORK`.
- **Chép đúng từng ký tự:**
  - Quầy (`d3-Pos`): `Tìm phim hoặc giờ…`, `Hôm nay · sắp chiếu trước`, `sau ${n} phút`, `Bấm ghế hoặc kéo chuột để chọn cả vùng`, `Tìm suất`, `Bỏ chọn`, `Còn ${free} / ${cap} ghế`, `Đơn mới`, `Chưa có ghế`, `${n} ghế đã chọn`, `Chưa chọn ghế` / `Bấm ghế trên sơ đồ, hoặc kéo chuột để chọn nhiều ghế liền nhau.`, `Tổng tiền`, `Tiền mặt`, `Thẻ tại quầy`, `Khách đưa`, `100.000`, `200.000`, `500.000`, `Đủ tiền`, `Tiền thối`, `Còn thiếu`, `Khách quẹt hoặc chạm thẻ trên máy POS. Khi máy báo <b>thành công</b>, bấm Xác nhận để in vé.`, `Xác nhận & In vé`, `Bỏ chọn tất cả`; sau thanh toán `Đơn ${mã}`, `Đã thanh toán · Tiền mặt|Thẻ tại quầy`, `Tiền thối cho khách`, `Khách đưa ${x} · Tổng ${y}`, `Đã thu bằng thẻ`, `${n} ghế · G9, G10`, `Đã gửi ${n} vé tới máy in`, `Đơn mới`, `In lại`.
  - Quầy, tự đặt: suất đã chiếu `đã chiếu ${n} phút`; không còn suất `Hôm nay không còn suất đang bán`; tìm không thấy `Không có suất nào khớp`; mất phản hồi khi thu tiền `Chưa biết đơn đã ghi nhận hay chưa. Bấm Xác nhận lại để kiểm tra, đừng thu tiền lần hai.`; hết giờ dùng chữ màn 3 (`Hết thời gian giữ ghế`, nút `Chọn lại`).
  - Vé in (`TicketCard print`): `Giá vé`, `In lúc ${giờ} · Vui lòng giữ vé đến hết suất chiếu`.
  - Soát vé (`d3-Gate`): `Soát vé`, `Tất cả suất hôm nay`, `Đã vào`, `/ ${n}`, `còn ${n} khách`, `Camera đang bật`, `Đưa mã QR vào khung` / `Máy tự quét, không cần bấm`, `Nhập mã tay`, `10 lượt quét gần nhất`; hợp lệ `Hợp lệ`, `Phòng 3 · 19:30`, `Ghế F7, F8`, `${phim} · 2 khách`; không hợp lệ `Không hợp lệ`, `Vé đã dùng lúc 19:12`, `Sai suất chiếu — vé suất 21:45`, `Mời khách quay lại lúc 21:30.`, `Vé không thuộc rạp này`, `Mã vé không có trong hệ thống của ${rạp}.`, `Vé đã bị hủy`; chân `Đã phát âm báo và rung`, `Đã phát âm báo lỗi và rung 2 lần`, `Tự quay lại quét sau 1,5 giây`; nhập tay `Nhập mã vé`, `Dùng khi mã QR bị mờ, rách hoặc màn hình điện thoại khách quá tối.`, `Mã vé`, `Kiểm tra vé`, gợi ý `In ngay dưới mã QR, ví dụ 9PUUA8UA-1` (đổi ví dụ theo câu 4).
  - Soát vé, tự đặt: QR lạ `Mã QR không phải vé xem phim`; khác cụm `Sai cụm rạp — vé ở ${cụm}`; vé hủy, dòng phụ `Đơn ${mã} đã hủy.`; mã còn trong khung `Vé này vừa quét xong`; mất mạng `Chưa kiểm được vé. Quét lại nhé.`; vé đã dùng ngay sau lần mất mạng thêm `Lần quét trước của máy này bị mất mạng, vé có thể vừa được ghi nhận lúc đó.`; camera `Chưa được phép dùng camera. Bật quyền camera cho trang này rồi chạm để thử lại.`, `Không tìm thấy camera. Bạn nhập mã tay nhé.`, `Trình duyệt chỉ mở camera khi trang chạy qua HTTPS. Bạn nhập mã tay nhé.`; `Chạm để bật âm báo`.
  - Đăng nhập (`d4-Login`): chép nguyên, trừ `Quên mật khẩu?`. Tự đặt: `Bạn nhập email nhé`, `Bạn nhập mật khẩu nhé`, `Tài khoản này không thuộc rạp nào. Bạn đăng nhập ở trang quản trị nền tảng nhé.`; lỗi 401/429 dùng lời của server. Hết phiên (`d5-State`): `Phiên đăng nhập đã hết hạn` / `Vì an toàn, bạn cần đăng nhập lại. Bộ lọc và trang đang xem được giữ nguyên.` / `Đăng nhập lại`.
- **Docker — lúc chạy cần hỏi:** Testcontainers (Task 1–2) và Compose cần Docker (22/12 lúc viết kế hoạch: Docker đang tắt, ổ còn ~17 GB). `docker info` lỗi ⇒ hỏi người dùng có cho mở Docker Desktop không. `df -h /` dưới 15 GB trống ⇒ dừng, hỏi. **Không xoá container, image, cache**; không đụng container công việc (mongo, mysql, rabbitmq, redis). Bật lại backend: `docker compose --profile apps start`. Cuối kế hoạch: `docker compose --profile apps stop` (không `down`).
- Mật khẩu dev đọc từ `cinema-fe/scripts/seed-dev.example.env`; không in ra chat, log tóm tắt hay mô tả PR. Playwright điền mật khẩu bằng giá trị đọc từ file. Sai mật khẩu 5 lần/15 phút bị khóa: đừng thử bừa.
- Dữ liệu: suất mẫu nằm trong 7 ngày từ lần seed; trước khi kiểm chạy lại `npm run seed:dev` để hôm nay có suất. Suất cuối bắt đầu khoảng 22:30, nên kiểm quầy và soát vé trước 22:00.
- Không để ngữ cảnh bị nén: sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md` mục 5 (`Bước 5: [x] T1 …`, số PR, id suất/đơn mẫu). Gần 85% ngữ cảnh thì dừng và báo người dùng.
- Playwright MCP ghi file vào `cdp-frontend/.playwright-mcp/`: **không xoá thư mục đó**. Ảnh chụp lưu scratchpad, không commit. Khung kiểm: quầy **1366×768** và **1920×1080**, soát vé **390×844**, đăng nhập **1440×900** và **390×844**; app `http://localhost:4201` (`npm run start:admin`).

## Review Focus

1. **Mất phản hồi khi thu tiền rồi bấm lại (hoặc tải lại trang):** không thu tiền hai lần, không mất vé. Bấm lại ra đúng đơn cũ và in được vé; trong lúc chưa rõ kết quả không cho bỏ ghế/đổi suất. Pin ở Task 1 (`repeatConfirmReturnsSameOrder`), Task 6 (`'mất phản hồi thì khoá giỏ, bấm lại cùng lượt giữ'`, `'tải lại sau khi đơn đã tạo'`).
2. **Enter khi focus còn nằm trên ghế hoặc nút tiền vừa bấm bằng chuột, giữ phím Enter, bấm Enter đúp:** Enter là xác nhận, không bỏ chọn ghế; phím lặp hoặc cú Enter thứ hai không nhảy sang `Đơn mới` làm mất số tiền thối. Người dùng bàn phím vẫn chọn ghế bằng Enter được. Pin ở Task 8 (`enterAction`).
3. **Hai người quét cùng lúc, khách giữ điện thoại trước camera lâu:** một vé chỉ một lần hợp lệ, màn không tự chuyển từ xanh sang đỏ vì đọc lại chính mã đó. Pin ở Task 9 (`'giữ mã trong khung không gửi lại'`, `'mã khác được nhận ngay'`).
4. **Vé suất ngày mai khi chọn "Tất cả suất hôm nay"; vé cụm khác; suất qua nửa đêm:** báo đúng lý do, không đánh dấu đã dùng. Pin ở Task 2 (`showtimeListRejectsOtherDays`), Task 5 (`'sau nửa đêm vẫn thấy suất chưa hết'`), Task 9 (`'khác cụm'`).
5. **Phiên hết hạn giữa chừng (access 15 phút, hai tab cùng làm mới, mất mạng lúc làm mới):** thu ngân không bị đá ra khi token cũ hết hạn; mất mạng không bị coi là hết phiên; hết phiên thật thì đăng nhập lại về đúng màn, ghế đang giữ còn nguyên. Pin ở Task 3 (`'401 thì làm mới một lần rồi gửi lại'`), Task 4 (`'mất mạng khi làm mới không đăng xuất'`, `'tab khác vừa đổi token'`), Task 6 (`'khôi phục lượt giữ'`).

---

### Task 1: cinema-be — bán quầy gọi lại an toàn, 20 ghế mỗi đơn quầy, `availability` có đã bán/đang giữ

**Files:**
- Modify `booking-service/src/main/java/com/cinema/booking/counter/CounterSaleService.java`, `hold/HoldService.java`, `seatmap/Availability.java`, `seatmap/SeatMapQuery.java`
- Test `booking-service/src/test/java/com/cinema/booking/CounterSaleApiTest.java`, `HoldApiTest.java`, `SeatMapApiTest.java`

**Interfaces:**
- `CounterSaleService.confirm`: sau khi khóa suất + khóa lượt giữ + kiểm chủ lần hai, **trước** khi kiểm `ON_SALE`: lượt giữ `CONVERTED` và có đơn `channel = 'COUNTER'`, `status = 'PAID'` theo `hold_id` ⇒ trả `views.load(orderId)` (bỏ qua `paymentMethod` mới, vẫn HTTP 201). Người khác gọi vẫn 403 như cũ.
- `HoldService.COUNTER_MAX_SEATS = 20` (`public static final int`); mức áp dụng: `HoldOwner.Counter` ⇒ `max(20, tenant.maxSeatsPerHold())`, `Online` ⇒ như cũ. Dùng ở `create`, `addSeats` và `maxExceeded` (chữ + `details.max` theo mức áp dụng).
- `Availability(UUID showtimeId, long available, long total, long sold, long held)`: `sold` = `SOLD`; `held` = `PENDING_PAYMENT` hoặc `HELD` còn hạn; `available + sold + held = total`.

- [ ] **Step 1:** Kiểm Docker + ổ theo Global Constraints (lúc chạy cần hỏi). Tạo nhánh `cinema-be`.
- [ ] **Step 2: Test đỏ.**
  - `CounterSaleApiTest.repeatConfirmReturnsSameOrder`: giữ 2 ghế, `counterOrder(CASH)` ⇒ 201; gọi lại cùng `holdId` với `CARD` ⇒ 201, cùng `id`, `paymentMethod = "CASH"`, 2 vé; `count(*) from orders where hold_id = ?` là 1.
  - `CounterSaleApiTest.repeatConfirmWorksAfterSalesClosed`: bán xong, `update showtime_state set sales_status = 'CLOSED'`, gọi lại ⇒ 201 cùng `id`.
  - `CounterSaleApiTest.concurrentConfirmCreatesOneOrder`: 2 luồng cùng `holdId` ⇒ cả hai 201, cùng `id`.
  - `CounterSaleApiTest.anotherCashierCannotReadConvertedHold`: thu ngân khác gọi lại ⇒ 403 `HOLD_FORBIDDEN`.
  - `HoldApiTest.counterMayHoldTwentySeats`: suất 25 ghế; `holdAsCashier` 20 ghế ⇒ 201; thêm 1 ghế (Bearer cùng thu ngân) ⇒ 422 `MAX_SEATS_EXCEEDED`, `details.max = 20`; online giữ 9 ghế ⇒ vẫn 422 với `max = 8`.
  - `SeatMapApiTest.availabilitySplitsSoldAndHeld`: 20 ghế, 1 khóa; bán quầy 2, giữ online 3 ⇒ `sold 2, held 3, available 14, total 19`; `clock` tiến 11 phút ⇒ `held 0, available 17`.
- [ ] **Step 3:** `./mvnw -q -pl booking-service -am test -Dtest='CounterSaleApiTest,HoldApiTest,SeatMapApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL (410 khi gọi lại, 422 ở 20 ghế, thiếu `sold`).
- [ ] **Step 4:** Viết theo Interfaces.
- [ ] **Step 5:** Lệnh Step 3 ⇒ PASS; `./mvnw -q -pl booking-service -am test` ⇒ xanh.
- [ ] **Step 6:** Commit `Bán quầy: gọi lại trả đúng đơn đã tạo, giữ tối đa 20 ghế; availability tách ghế đã bán và đang giữ`.

### Task 2: cinema-be — soát vé bằng mã in, giới hạn theo danh sách suất, kết quả đủ lý do; Compose, curl, PR

**Files:**
- Modify `booking-service/src/main/java/com/cinema/booking/checkin/{CheckinController,CheckinService,CheckinResult,CheckinStats}.java`, `order/OrderView.java`, `order/OrderViews.java`
- Test `booking-service/src/test/java/com/cinema/booking/CheckinApiTest.java`, `CounterSaleApiTest.java`, `AdminReportApiTest.java` (chạy lại)

**Interfaces:**
- `TicketView(UUID id, String seatLabel, String status, String qr, String code)`; `code = <orders.code>-<n>`, `n` từ 1 theo `order by seat_label` (thứ tự `OrderViews` đang dùng).
- `CheckinRequest(String qr, String code, UUID showtimeId, List<UUID> showtimeIds)`. Có `qr` thì dùng `qr`; không thì `code`: bỏ mọi khoảng trắng, viết hoa, khớp `^([A-Z0-9]{8})(?:-(\d{1,3}))?$`. Không số ⇒ cả đơn; có số ⇒ vé thứ `n` theo cùng thứ tự. Sai dạng, không có đơn, không có vé hoặc `n` ngoài khoảng ⇒ `INVALID`.
- Suất được phép = hợp của `showtimeId` và `showtimeIds`; cả hai null ⇒ không giới hạn (như cũ; `scripts/smoke.sh` gọi kiểu này); `showtimeIds` rỗng ⇒ không suất nào.
- `CheckinResult` thêm cuối `UUID cinemaId, String cinemaName, String movieTitle, String orderCode, int guests` (null/0 với `INVALID`, `WRONG_TENANT`). `guests` = tổng khách của các ghế trong `seatLabels`: ghế `COUPLE` tính 2 (join `seat_inventory` theo `showtime_id, seat_id`).
- `GET /checkin/stats?showtimeId=a,b,c` (`@RequestParam List<UUID> showtimeId`, một id vẫn chạy) → `CheckinStats(long checkedIn, long sold, long guestsIn, long guests)`, cộng các suất. Có id không tồn tại ⇒ 404; có suất ngoài cụm được phép ⇒ 403.

- [ ] **Step 1: Test đỏ.**
  - `CheckinApiTest.orderCodeChecksInWholeOrder`: đơn 2 ghế, `code = " " + mã.toLowerCase() + " "` ⇒ `VALID`, 2 ghế; lần nữa ⇒ `ALREADY_USED`, có `usedAt`.
  - `CheckinApiTest.ticketCodeChecksInOneSeat`: `tickets[1].code` là `<mã đơn>-2`; gửi mã đó ⇒ `VALID`, `seatLabels` = đúng ghế của `tickets[1]`.
  - `CheckinApiTest.unknownCodesAreInvalid`: `"ABCD"`, `"ZZZZZZZZ"`, `<mã>-9`, `<mã>-0`, mã đơn chưa trả, mã đơn của rạp khác ⇒ đều 200 `INVALID`.
  - `CheckinApiTest.showtimeListRejectsOtherDays`: suất A, B; vé của B với `showtimeIds = [A]` ⇒ `WRONG_SHOWTIME`, vé vẫn `VALID` trong DB; `[A, B]` ⇒ `VALID`; `[]` ⇒ `WRONG_SHOWTIME`.
  - `CheckinApiTest.resultCarriesMovieOrderAndGuests`: đổi ghế 1 thành `COUPLE` bằng `OwnerSql`; đơn ghế 1 + 2 ⇒ `movieTitle = "Hành Tinh Cuối Cùng"`, `cinemaName = "Cụm 1"`, `cinemaId`, `orderCode` đúng, `guests = 3`.
  - `CheckinApiTest.statsSumShowtimesAndGuests`: suất A bán ghế 1 (`COUPLE`) + 2, vào cả hai; suất B bán 1 ghế ⇒ `showtimeId=A,B` cho `checkedIn 2, sold 3, guestsIn 3, guests 4`; thêm một UUID lạ ⇒ 404. Test cũ `statsCountCheckedInAgainstSold`, `statsOfShowtimeInOtherCinemaForbidden` giữ nguyên.
  - `CounterSaleApiTest.ticketsHavePrintableCodes`: 2 ghế ⇒ `code` là `<mã đơn>-1`, `<mã đơn>-2`.
- [ ] **Step 2:** `./mvnw -q -pl booking-service -am test -Dtest='CheckinApiTest,CounterSaleApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. Câu `update … where status = 'VALID' returning` giữ nguyên.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `./mvnw -q test` (cả repo) ⇒ xanh.
- [ ] **Step 5: Chạy Compose bằng image mới.** Kiểm ổ. `./mvnw -q -DskipTests package jib:dockerBuild && docker compose --profile apps up -d`; chờ `localhost:1808{1,2,3}/actuator/health/readiness` đều `UP`. Trong `cinema-fe`: `npm run seed:dev`.
- [ ] **Step 6: Kiểm bằng curl** (script trong scratchpad, mật khẩu đọc từ file env): đăng nhập `thu-ngan@may-xanh.example.com`; giữ 2 ghế một suất hôm nay ⇒ `POST /counter/orders` hai lần ⇒ cùng `id`; `availability` của suất có `sold` tăng 2. Đăng nhập `soat-ve@…`: `checkin {code: "<mã>-1", showtimeIds: [suất]}` ⇒ `VALID`; lặp lại ⇒ `ALREADY_USED`; `stats` ⇒ `guestsIn` ≥ 1. Không chạy `scripts/smoke.sh` trên DB dev: mỗi lần chạy tạo thêm một rạp `may-xanh-<số>`.
- [ ] **Step 7:** Commit `Soát vé: nhận mã đơn/mã vé nhập tay, giới hạn theo danh sách suất, kết quả có phim, cụm, số khách; vé có mã in`. Push, mở PR base `main` tiêu đề `Bước 5: bán quầy gọi lại an toàn, soát vé bằng mã in và theo danh sách suất`; mô tả: bảng So màn với API, test đã thêm, kết quả curl. Xem CI một lần. Không merge. Ghi số PR vào HANDOFF. Để Compose chạy cho Task 3–11.

### Task 3: cinema-fe — api-client cho nhân viên, chuyển hàm dùng chung lên lib

**Files:**
- Modify `projects/api-client/src/lib/models.ts`, `projects/api-client/src/public-api.ts`, `projects/ui/src/lib/format/format.ts`, `format.spec.ts`, `projects/seat-map/src/public-api.ts`
- Create `projects/api-client/src/lib/{auth.api,staff.api,counter.api,checkin.api,staff-auth}.ts`, `staff.spec.ts`
- Move (`git mv`, kèm spec, sửa import ở booking-web): `booking-web/src/app/shared/loader.ts` → `api-client/src/lib/loader.ts`; `booking-web/src/app/pages/seats/seat-state.ts` → `seat-map/src/lib/seat-state.ts`; hàm `formatLabel` (từ `shared/showtimes.ts`) và `ticketDate` (từ `pages/ticket/ticket.model.ts`) → `ui/src/lib/format/format.ts`

**Interfaces:**
- `seat-state.ts` không import `@cinema/realtime` (tránh lib phụ thuộc chéo): khai `type LiveSeats = Record<string, { status: string; heldBy: string | null }>` trong seat-map, cùng cấu trúc với `SeatsLive`. Tên hàm giữ nguyên: `liveFromSnapshot`, `seatState`, `shownConnection`, `pricesOf`.
- `models.ts`: `type StaffRole = 'PLATFORM_ADMIN' | 'TENANT_OWNER' | 'CINEMA_MANAGER' | 'CASHIER' | 'TICKET_CHECKER'`; `StaffUser { id, email, name, roles: StaffRole[], tenantId: string | null, cinemaIds: string[] }`; `TokenResponse { accessToken, refreshToken, expiresIn: number, user: StaffUser }`; `Availability` thêm `sold?`, `held?`; `OrderTicket` thêm `code?: string`; `type CounterMethod = 'CASH' | 'CARD'`; `CheckinRequest { qr?: string; code?: string; showtimeIds: string[] }`; `CheckinResult { result: 'VALID' | 'ALREADY_USED' | 'WRONG_SHOWTIME' | 'WRONG_TENANT' | 'VOID' | 'INVALID'; seatLabels: string[]; roomName, startsAt, usedAt, cinemaId, cinemaName, movieTitle, orderCode: string | null; guests: number }`; `CheckinStats { checkedIn, sold, guestsIn, guests: number }`.
- `AuthApi`: `login(email, password)`, `refresh(refreshToken): Observable<TokenResponse>`, `logout(refreshToken): Observable<void>` — `/api/v1/core/auth/*`, quá 10 s ⇒ `NETWORK`.
- `StaffApi`: `cinemas()`, `movies()`, `showtimes({ cinemaId, date })` — `/api/v1/core/admin/*`.
- `CounterApi`: `createHold(showtimeId, seatIds)`, `addSeats(holdId, seatIds)`, `removeSeat(holdId, seatId)`, `releaseHold(holdId)`, `getHold(holdId)` (cùng đường dẫn, cùng hạn 15 s với `BookingApi`, **không** gửi `X-Hold-Token`); `confirm(holdId, method): Observable<OrderView>` (20 s); `order(id): Observable<OrderView>` = `GET /booking/admin/orders/{id}` lấy `.order`.
- `CheckinApi`: `check(req): Observable<CheckinResult>` (10 s); `stats(showtimeIds: string[]): Observable<CheckinStats>` (danh sách rỗng ⇒ `of` toàn số 0, không gọi mạng).
- `staff-auth.ts`: `interface AuthSession { accessToken(): string | null; refresh(): Promise<string> }`; `AUTH_SESSION: InjectionToken<AuthSession>`; `staffAuthInterceptor: HttpInterceptorFn`:
  - Chỉ đụng URL bắt đầu `/api/v1/`, trừ `/api/v1/core/auth/`.
  - `accessToken()` null ⇒ `refresh()` trước khi gửi. Gắn `Authorization: Bearer`.
  - 401 ⇒ `refresh()` đúng một lần rồi gửi lại; lần hai vẫn 401 ⇒ trả lỗi. `refresh()` ném `ApiError` ⇒ ném nguyên lỗi đó (`mapApiError` giữ mã).

- [ ] **Step 0:** Tạo nhánh FE theo Global Constraints.
- [ ] **Step 1: Test đỏ.** `staff.spec.ts`:
  - `'gắn Bearer, bỏ qua /auth/'`; `'chưa có access token thì làm mới trước khi gửi'` (không có request nào mang token rỗng).
  - `'401 thì làm mới một lần rồi gửi lại'`: flush 401 ⇒ `refresh` gọi 1 lần ⇒ request thứ hai có token mới, thân POST giống hệt; flush 401 lần nữa ⇒ lỗi `status 401`, `refresh` vẫn 1 lần.
  - `'làm mới lỗi mạng thì trả NETWORK'`.
  - `'confirm gửi holdId và cách trả'`, `'giữ ghế quầy không có X-Hold-Token'`, `'order bóc .order'`, `'checkin treo quá 10 giây thành NETWORK'`, `'stats nối id bằng dấu phẩy'`, `'stats rỗng không gọi mạng'`.
  - `format.spec.ts`: ca của `formatLabel`, `ticketDate` chuyển theo hàm.
- [ ] **Step 2:** `npx ng test api-client --watch=false; npx ng test ui --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết và chuyển file. Không để file chuyển tiếp ở chỗ cũ.
- [ ] **Step 4:** `npm test` ⇒ PASS cả 7 project (booking-web không giảm số test trừ các spec đã chuyển); `npx ng build booking-web --configuration development` không lỗi.
- [ ] **Step 5:** Commit `api-client: đăng nhập nhân viên, bán quầy, soát vé, interceptor Bearer tự làm mới; chuyển loader, trạng thái ghế, định dạng vé lên lib dùng chung`.

### Task 4: cinema-admin — phiên đăng nhập, guard theo vai trò, màn Đăng nhập, hộp thoại hết phiên — *câu 1*

**Files:**
- Create `projects/cinema-admin/src/styles/{admin,pos,gate}.css` (chép nguyên từ `docs/design/screens/source/`)
- Modify `angular.json` (`cinema-admin` → `styles`), `projects/cinema-admin/src/app/{app.config,app.routes,app,app.spec}.ts`, `app.html`
- Create `projects/cinema-admin/src/app/core/{session.store,staff.guard,rap.store,session-expired}.ts` + `session.store.spec.ts`, `staff.guard.spec.ts`, `rap.store.spec.ts`
- Create `projects/cinema-admin/src/app/pages/login/login.page.{ts,html,css,spec.ts}`

**Interfaces:**
- Consumes: Task 3 (`AuthApi`, `StaffApi`, `AUTH_SESSION`, `staffAuthInterceptor`), `CatalogApi.tenant()`.
- `SessionStore` (root, cung cấp cho `AUTH_SESSION`): `state: Signal<'unknown' | 'in' | 'out' | 'expired' | 'error'>`; `user: Signal<StaffUser | null>`; `login(email, password, remember): Promise<void>` (ném `ApiError`; `tenantId` null ⇒ gọi `logout`, ném `ApiError(403, 'NOT_STAFF', <chữ>)`); `ensure(): Promise<state>` (có refresh token đã lưu thì làm mới để lấy `user`); `accessToken()` (null khi còn dưới 30 giây); `refresh(): Promise<string>`; `logout(): Promise<void>` (xoá trước, gọi API sau, lỗi thì bỏ qua).
  - `refresh()`: các lời gọi đồng thời dùng chung một promise; chạy trong `navigator.locks.request('cb-admin-refresh', …)` nếu có, **đọc lại token đã lưu bên trong khóa** (tab khác có thể vừa xoay). 401 ⇒ token đã lưu khác token vừa gửi thì thử lại một lần, còn lại ⇒ xoá token, `state = 'expired'`, ném `ApiError(401, 'SESSION_EXPIRED', 'Phiên đăng nhập đã hết hạn')`. Không có token đã lưu ⇒ như 401, không gọi mạng. Lỗi mạng ⇒ ném `NETWORK`, giữ token, không đổi sang `expired`.
- `homeOf(roles: StaffRole[]): string` — có quyền bán ⇒ `/quay`; chỉ `TICKET_CHECKER` ⇒ `/soat-ve`. Chủ rạp, quản lý tạm về `/quay` tới khi có Tổng quan (bước 6).
- `staffGuard: CanActivateFn` (route `data.roles`): `ensure()` ra `out` ⇒ `/dang-nhap?tiep=<url>`; `error` ⇒ chặn, `App` hiện `cb-error-state kind="offline"` + `Thử lại` (điều hướng lại đúng URL); sai vai trò ⇒ `cb-error-state kind="forbidden"` + nút về `homeOf`.
- `RapStore` (root): `tenant`, `cinemas`, `cinema: Signal<CinemaView | undefined>` (đã lưu mà không còn quyền thì lấy cụm đầu), `selectCinema(id)`, `load(): Promise<void>` (theo `user.id`, đổi người thì tải lại), `theme(mode: 'light' | 'dark')` (đặt `data-theme` của `<html>` + `applyBrand`).
- `SessionExpiredComponent` (`app-session-expired`, đặt trong `App`): `state() === 'expired'` ⇒ `cb-dialog` icon `log-out` `[dismissible]="false"`; `Đăng nhập lại` ⇒ `/dang-nhap?tiep=<url hiện tại>`.
- `LoginPage`: form `cb-text-field`, `autocomplete="username"` / `"current-password"`, nút hiện mật khẩu (`eye`/`eye-off`, `aria-pressed`), `button[cbSwitch]` ghi nhớ (mặc định bật), nút `[loading]`. Xong ⇒ `navigateByUrl(tiep)` khi `tiep` bắt đầu bằng đúng một dấu `/`, không thì `homeOf(roles)`. Danh sách vai trò giữ chữ, không để link. Dưới 960px ẩn cột trái (nhân viên soát vé đăng nhập bằng điện thoại, thiết kế không có khung này).
- `app.config`: `provideHttpClient(withInterceptors([staffAuthInterceptor, serverTimeInterceptor]))`, `withComponentInputBinding()`; không dùng `tenantInterceptor`. Route `/quay`, `/soat-ve` tạm trỏ một component trống trong `app.routes.ts` tới Task 7, 10.

- [ ] **Step 1: Test đỏ.**
  - `session.store.spec.ts`: `'đăng nhập nhớ máy'` (token ở `localStorage`, không có trong `sessionStorage`; tắt nhớ thì ngược lại); `'access token không nằm trong storage'`; `'tải lại thì khôi phục bằng refresh'`; `'gọi làm mới đồng thời chỉ một request'`; `'tab khác vừa đổi token'` (401 với token cũ, storage đã có token mới ⇒ gửi lại với token mới ⇒ `in`); `'mất mạng khi làm mới không đăng xuất'` (`state` không phải `expired`, token còn); `'refresh bị từ chối ⇒ expired'`; `'tài khoản nền tảng bị từ chối'`; `'storage bị chặn vẫn đăng nhập được'`.
  - `staff.guard.spec.ts`: chưa đăng nhập vào `/quay?suat=s1` ⇒ `/dang-nhap?tiep=%2Fquay%3Fsuat%3Ds1`; `TICKET_CHECKER` vào `/quay` ⇒ chữ `Bạn không có quyền xem trang này`; `homeOf(['TICKET_CHECKER','CASHIER']) === '/quay'`.
  - `rap.store.spec.ts`: cụm đã lưu hợp lệ / không còn quyền; `theme('dark')` đổi `data-theme` và `--brand`.
  - `login.page.spec.ts`: `'trống thì báo lỗi, focus email'`; `'sai mật khẩu hiện lời server'` (`role="alert"`); `'về đúng trang cũ'`; `'tiep lạ thì về màn theo vai trò'` (`https://x.y`, `//x.y`); `'không có link Quên mật khẩu'`.
  - `app.spec.ts`: `'hết phiên hiện hộp thoại không đóng được'`.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `npx ng build cinema-admin` không lỗi, không vượt budget.
- [ ] **Step 5: Playwright MCP** (`npm run start:admin`): 1440×900 so `dang-nhap.png`; 390×844 không tràn ngang. Đăng nhập `thu-ngan@may-xanh…` ⇒ `/quay`; `soat-ve@…` ⇒ `/soat-ve`; tải lại vẫn đăng nhập. Xoá `cb-admin-refresh` rồi route giả trả 401 ⇒ hộp thoại hết phiên, so `trang-thai.het-phien.png` (chỉ hộp thoại); `Đăng nhập lại` ⇒ quay về đúng trang. Tab đi Email → Mật khẩu → hiện mật khẩu → ghi nhớ → Đăng nhập; Enter gửi form. Tương phản AA. Dừng dev server.
- [ ] **Step 6:** `PROGRESS.md`: tích "Đăng nhập" ở bước 6 (ghi: làm sớm ở bước 5; bỏ `Quên mật khẩu?`; chủ rạp/quản lý tạm vào `/quay`; đổi mật khẩu tạm để bước 6).
- [ ] **Step 7:** Commit `cinema-admin: đăng nhập nhân viên, phiên tự làm mới token, chặn trang theo vai trò, hộp thoại hết phiên`.

### Task 5: Component dùng cho quầy (OccupancyBar, vé in) và danh sách suất trong ngày

**Files:**
- Create `projects/ui/src/lib/occupancy/occupancy-bar.ts`, `occupancy-bar.spec.ts`, `projects/ui/src/lib/ticket/ticket-print.ts`, `ticket-print.spec.ts`; Modify `projects/ui/src/public-api.ts`, `projects/booking-web/src/app/ds/ds-ticket.ts`
- Create `projects/cinema-admin/src/app/shared/{day-shows,poll}.ts` + spec

**Interfaces:**
- `OccupancyBarComponent` (`cb-occupancy-bar`): input `sold`, `held = 0`, `capacity`, `size: 'md' | 'lg' = 'md'`, `showText = true`; DOM, `aria-label`, chữ như `admin.jsx`. `capacity` 0 ⇒ `0%`, không `NaN`.
- `TicketPrintComponent` (`cb-ticket-print`, host `class="cb-ticket cb-ticket--print"`, `aria-label="Vé in ${code}"`): input `ticket: PrintTicket`. `interface PrintTicket { cinema; cluster; address: string | null; movie; rating?: Rating; format?: string; room; seats: string[]; date; time; total: number; code; qrValue: string; printedAt: string }`. DOM như nhánh `variant === 'print'` của `booking.jsx`; `cb-qr-code` cỡ 180.
- `day-shows.ts`:
  - `interface DayShow { id; cinemaId; startMs; endMs; closeMs: number; time; endTime; title; rating: Rating; room; format; language: string; prices: Prices }`; `endMs = startMs + durationMinutes` (không có phim trong danh sách ⇒ `endsAt` trừ 15 phút).
  - `toDayShows(list: ShowtimeView[], movies: MovieView[]): DayShow[]` — bỏ `DRAFT`, `CANCELLED`; xếp theo giờ.
  - `DayShowsLoader` (`@Injectable`): `load(cinemaId, nowMs): Promise<DayShow[]>` — hôm nay theo giờ VN; giờ VN dưới 4 thì lấy thêm hôm qua, chỉ giữ suất `endMs > nowMs`.
- `pollWhileVisible(fn: () => void, ms: number): () => void` — gọi theo nhịp, tab ẩn thì dừng, hiện lại gọi ngay; hàm trả về để dừng. Không gọi lần đầu.

- [ ] **Step 1: Test đỏ.**
  - `occupancy-bar.spec.ts`: `sold 99, held 8, capacity 207` ⇒ chữ `48% · 99/207`, `8 đang giữ`, `aria-label` `Đã bán 99, đang giữ 8, còn trống 100 trên 207 ghế`; `held 0` ⇒ không có "đang giữ"; `capacity 0` ⇒ `0%`.
  - `ticket-print.spec.ts`: đủ rạp, cụm, địa chỉ, `T13`, `G9`, `95.000\u00a0₫`, `9PUUA8UA-1`, `In lúc 19:13 · Vui lòng giữ vé đến hết suất chiếu`; QR vẽ từ `qrValue`, không phải `code`; không địa chỉ/không định dạng ⇒ không có `null`.
  - `day-shows.spec.ts`: `'giờ hết không gồm 15 phút dọn'` (19:30 + 128 phút ⇒ `21:38`); `'bỏ suất nháp và hủy'`; `'phim ngừng chiếu vẫn có tuổi'`; `'sau nửa đêm vẫn thấy suất chưa hết'` (giờ VN 00:10, suất 22:30 hôm qua dài 128 phút ⇒ còn; suất 20:00 ⇒ bỏ); ban ngày chỉ gọi một ngày.
  - `poll.spec.ts`: nhịp, ẩn/hiện, dừng.
- [ ] **Step 2:** `npx ng test ui --watch=false; npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. `/_ds` thêm vé in 2 tờ và OccupancyBar cạnh mục Vé điện tử.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Playwright MCP:** `/_ds` (`npm run start:booking`) ⇒ phần vé in so `ve-in-80mm.png` (rộng 302px, đen trắng, ghế 40px). Dừng dev server.
- [ ] **Step 6:** Commit `ui: thanh lấp đầy, vé in 80 mm; cinema-admin: danh sách suất trong ngày (giờ hết phim, suất qua nửa đêm), hỏi lặp khi tab hiện`.

### Task 6: Logic quầy — tiền thối, tìm suất, giỏ giữ ghế của thu ngân

**Files:** Create `projects/cinema-admin/src/app/pages/pos/pos.model.ts`, `pos.model.spec.ts`, `counter-cart.ts`, `counter-cart.spec.ts`

**Interfaces:**
- `pos.model.ts` (hàm thuần):
  - `posShows(shows: DayShow[], nowMs, query): PosShow[]` — bỏ suất `closeMs <= nowMs`; `PosShow = DayShow & { soon: boolean; meta: string }`; `soon` = suất chưa chiếu gần nhất. `meta`: `soon` và còn ≤ 60 phút ⇒ `Phòng 3 · sau 18 phút`; đã chiếu ⇒ `Phòng 3 · đã chiếu 5 phút`; còn lại ⇒ `Phòng 3 · 2D`. `query` so không dấu, không hoa thường (`đ` = `d`) với tên phim, hoặc khớp đầu giờ (`19:4`, `194`, `19h45`).
  - `parseMoney(text): number | null` (chỉ lấy chữ số, tối đa 9 chữ số, trống ⇒ null); `changeOf(given: number | null, total): { ok: boolean; label: 'Tiền thối' | 'Còn thiếu'; amount: number }`; `QUICK = [100000, 200000, 500000]`.
  - `printTickets(o: OrderView, ctx: { tenant: string; address: string | null; printedAt: Date }): PrintTicket[]` — mỗi vé một tờ; giá theo ghế; `code = t.code ?? o.code`.
- `CounterCart` (`@Injectable`, cung cấp ở trang):
  - Signal: `mine`, `taken: ReadonlySet<string>`; `expiresAt: number | undefined` (giờ máy, qua `ServerClock`); `expired`, `salesClosed`, `busy`, `confirming`, `unsure: boolean`; `shake`.
  - `init(showtimeId, resync): Promise<OrderView | null>` — `cb-pos-hold` đúng suất ⇒ `getHold`: `ACTIVE` ⇒ nhận lại; `CONVERTED` + `orderId` ⇒ `order(orderId)`, trả đơn để trang hiện "đã thanh toán"; khác, 403, 404 ⇒ xoá bản lưu; lỗi mạng ⇒ giữ bản lưu, toast.
  - `select(seats: { id; label }[]): Promise<void>` — cập nhật ngay, gọi nối đuôi, một lời gọi cho cả vùng. 409 ⇒ ghế trong `details.seatIds` vào `taken`, rung ghế đầu, toast `Ghế A1, A2 vừa có người khác chọn`, `resync()`; phần còn lại gửi lại **một** lần.
  - `unselect(id)`; `clear()` (nhả cả lượt giữ, đặt `expired = false`); `leave()` (đổi suất/rời trang: như `clear`, không chờ). Bỏ ghế cuối = nhả lượt giữ. Khi `unsure` hoặc `confirming`: `select`, `unselect`, `clear`, `leave` không làm gì.
  - `confirm(method): Promise<OrderView | null>` — chờ hàng đợi giữ ghế chạy xong, không còn ghế thì trả null. `NETWORK`/5xx ⇒ `unsure = true`, trả null; gọi lại dùng cùng `holdId`. Thành công ⇒ xoá `cb-pos-hold`, `unsure = false`. `HOLD_EXPIRED` ⇒ `expired`; `SALES_CLOSED` ⇒ `salesClosed` + toast; `SEAT_UNAVAILABLE` ⇒ toast + `clear`.
  - `expire()` — bỏ qua khi `unsure`/`confirming` (server mới biết đơn đã tạo chưa); `restart()` — về giỏ trống.

- [ ] **Step 1: Test đỏ.**
  - `pos.model.spec.ts`: 3 dạng `meta`; `'suất đã đóng bán không còn'`; `'tìm không dấu'` (`hanh tinh`, `bong dem`); `'tìm theo giờ'` (3 cách gõ); `parseMoney('200.000') === 200000`, `parseMoney('') === null`; `changeOf(200000, 190000)` ⇒ `{ok:true,label:'Tiền thối',amount:10000}`; `changeOf(null, 190000)` ⇒ `{ok:false,label:'Còn thiếu',amount:190000}`; `printTickets` 2 ghế khác giá ⇒ 2 tờ đúng giá, đúng `code`, đúng `qrValue`.
  - `counter-cart.spec.ts` (`HttpTestingController`):
    - `'kéo vùng gửi một lời gọi'` (4 ghế ⇒ 1 `POST /holds` với 4 id; thêm vùng nữa ⇒ 1 `POST /holds/h1/seats`).
    - `'vùng có ghế vừa mất'` (409 `seatIds [a2]` ⇒ gửi lại đúng một lần với phần còn lại; `mine` không có a2; `taken` có a2).
    - `'bỏ ghế cuối thì nhả lượt giữ'`; `'bấm nhanh hai ghế chỉ tạo một lượt giữ'`; `'quá 20 ghế thì báo mức của server'`.
    - `'xác nhận chờ giữ ghế xong'` (gọi `confirm` khi `POST /holds` chưa về ⇒ chưa có `POST /counter/orders`; flush ⇒ mới gửi).
    - `'mất phản hồi thì khoá giỏ, bấm lại cùng lượt giữ'` (lỗi `status 0` ⇒ `unsure`; `clear()`, `unselect()` không có request; `confirm` lại cùng `holdId` ⇒ trả đơn, `unsure` false).
    - `'hết giờ khi chưa rõ kết quả không mở hộp thoại'`.
    - `'khôi phục lượt giữ'`; `'tải lại sau khi đơn đã tạo'` (`CONVERTED` + `orderId` ⇒ `GET /admin/orders/o1`, trả đơn); `'lượt giữ của người khác thì bỏ'` (403).
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. Tham khảo `booking-web/.../seat-selection.ts` (hàng đợi, phiên theo suất) nhưng không dùng chung: quầy không có `holdToken`, đơn chờ trả hay cờ bán online.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5:** Commit `Quầy: tính tiền thối, tìm suất, giỏ giữ ghế của thu ngân (kéo vùng, mất phản hồi thì bấm lại an toàn, khôi phục sau tải lại)`.

### Task 7: Màn Bán tại quầy — suất hôm nay và sơ đồ ghế

**Files:** Create `projects/cinema-admin/src/app/pages/pos/pos.page.{ts,html,css,spec.ts}`; Modify `app.routes.ts`

**Interfaces:**
- Consumes: Task 5 (`DayShowsLoader`, `pollWhileVisible`, `OccupancyBarComponent`), Task 6, Task 4 (`RapStore`, `SessionStore`), `SeatSocket.watch`, `BookingApi.seats/availability`, seat-map (`SeatMapComponent mode="cashier"`, `SeatLegendComponent`, `HoldTimerComponent`, `roomFromSnapshot`, `seatState`, `shownConnection`).
- `PosPage` (`app-pos-page`), input `suat` (query). DOM theo `d3-Pos.dc.html`, `--pos-h: 100dvh`.
  - **Đầu trang:** logo sm, `sub` = tên cụm; nhiều cụm thì thêm `cb-select` sm `aria-label="Cụm rạp"` trước đồng hồ; đồng hồ `19:12 · T7 · 12/12` theo giờ server; avatar 2 chữ, tên, vai trò (`Thu ngân`, `Quản lý cụm`, `Chủ rạp`); quản lý/chủ rạp có thêm nút `scan-line` `Soát vé`; chỗ nút "Về trang quản trị" là nút `log-out` `Đăng xuất` tới khi có Tổng quan.
  - **Trái:** nút suất `aria-pressed`; `cb-age-rating [tooltip]="false"` (nằm trong `button`, không lồng điều khiển); OccupancyBar từ `availability` hỏi 15 giây/lần, suất đang chọn tính theo sơ đồ sống. Không có suất / tìm không thấy ⇒ chữ tự đặt.
  - **Suất chọn:** `?suat=` nếu còn bán, không thì `soon`, không thì suất đầu; đổi suất ⇒ `cart.leave()`, ghi `?suat=` (`replaceUrl`). `cart.unsure()` ⇒ không đổi được suất, cụm; đăng xuất cũng bị chặn, kèm toast chữ mất phản hồi.
  - **Giữa:** REST trước, WebSocket sau, ân hạn 5 giây như màn 3. `[maxSeats]="COUNTER_MAX_SEATS"`, `[legend]="false"`, hai `cb-seat-legend` như nguồn. Chiều cao sơ đồ = chiều cao trong của `.pos-map` − 28px đo bằng `ResizeObserver` (tối thiểu 320) thay cho 512/790 cố định: trình duyệt trên màn 1366×768 thật chỉ còn khoảng 650px.
  - **Phải (task này):** đầu giỏ + đồng hồ, trạng thái chưa chọn ghế, danh sách ghế, tổng tiền, `Bỏ chọn tất cả`; hết giờ ⇒ `cb-dialog` như màn 3, `Chọn lại` ⇒ `clear()`. Phần trả tiền ở Task 8.
  - Trạng thái: đang tải (khung xương 3 cột), lỗi/mất mạng (`cb-error-state` + Thử lại) trong cột tương ứng.

- [ ] **Step 1: Test đỏ.** `pos.page.spec.ts` (`HttpTestingController`, WebSocket giả qua `WEB_SOCKET_FACTORY`, giả `Date` 19:12 ngày 12/12/2026):
  - `'danh sách suất'` (thứ tự, `sau 18 phút`, OccupancyBar `99/207`, tuổi không phải nút lồng nút).
  - `'mặc định chọn suất sắp chiếu'`; `'theo ?suat='`; `'suat đã đóng bán thì về mặc định'`.
  - `'đầu suất'` ⇒ `Phòng 3 · 19:30 – 21:38 · 2D Phụ đề`.
  - `'chọn ghế hiện trong giỏ'` ⇒ `1 ghế đã chọn`, `G9`, `VIP`, `95.000\u00a0₫`, có `.cb-timer`; nút `Bỏ ghế G9` ⇒ `Chưa có ghế`.
  - `'đổi suất nhả lượt giữ'`; `'chưa rõ kết quả thì không đổi suất'`.
  - `'một cụm không có ô chọn cụm'`, `'nhiều cụm đổi được cụm'`; `'hết giờ'`; `'mất mạng khi tải suất'`.
  - `'tab ẩn thì ngừng hỏi availability'`.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; build development không lỗi.
- [ ] **Step 5: Playwright MCP** (thu ngân Mây Xanh): 1366×768 so `ban-tai-quay.1366.png` (cột trái, giữa), 1920×1080 so `ban-tai-quay.the.1920.png`; thêm 1366×650 ⇒ sơ đồ và chân giỏ không bị cắt. Kéo vùng 4 ghế ⇒ 1 lời gọi. Mở booking-web ở context khác giữ 1 ghế cùng suất ⇒ quầy thấy quả địa cầu trong ~1 giây; thu ngân thứ hai (tài khoản quản lý) giữ ⇒ biểu tượng cửa hàng; ghế quầy giữ hiện "đang giữ" ở trang khách. Tải lại ⇒ ghế và đồng hồ còn. Tương phản `.pos-show__meta, .pos-line__type, .ad-cap, .cb-occ__text` ⇒ AA. Nhả lượt giữ, dừng dev server.
- [ ] **Step 6:** Commit `Màn Bán tại quầy: suất hôm nay kèm thanh lấp đầy, sơ đồ ghế thu ngân trực tiếp, giỏ giữ ghế có đồng hồ`.

### Task 8: Quầy — tiền mặt/thẻ, phím tắt, đã thanh toán, in vé 80 mm

**Files:**
- Create `projects/cinema-admin/src/app/pages/pos/{pos-keys,print.service}.ts` + spec
- Modify `pos.page.{ts,html,css,spec.ts}`, `projects/cinema-admin/src/styles.css`, `PROGRESS.md`

**Interfaces:**
- `enterAction(c: { repeat: boolean; dialog: boolean; view: 'selling' | 'done'; sinceDoneMs: number; target: 'money' | 'search' | 'control' | 'none'; byKeyboard: boolean; hasQuery: boolean; payable: boolean }): 'confirm' | 'newOrder' | 'pickFirst' | 'native' | 'ignore'`, xét theo thứ tự:
  1. `dialog` ⇒ `native`; `repeat` ⇒ `ignore`.
  2. `target 'control'` và `byKeyboard` ⇒ `native` (người dùng bàn phím đang đứng trên ghế/nút).
  3. `view 'done'` ⇒ `sinceDoneMs < 600` thì `ignore`, còn lại `newOrder`.
  4. `target 'search'` và `hasQuery` ⇒ `pickFirst`.
  5. `payable` ⇒ `confirm`, không thì `ignore`.
- `PosPage` nghe `document:keydown`, chỉ khi trang này mở; hành động khác `native` ⇒ `preventDefault()`. `byKeyboard` = phím điều hướng (`Tab`, mũi tên, `Home`, `End`) là thao tác cuối, `pointerdown` đặt lại `false`. `F2` ⇒ focus + chọn hết ô tìm (`preventDefault`). `Esc`: ô tìm có chữ ⇒ xoá chữ; không thì `cart.clear()`; hộp thoại mở, `done`, `unsure` ⇒ không làm gì.
- Trả tiền: `method` mặc định `CASH`, `given` mặc định null (không điền sẵn 200.000 như dữ liệu mẫu); ô `Khách đưa` hiện số có dấu chấm, `inputmode="numeric"`. `payable` = có ghế, không `confirming`, và (`CARD` hoặc `unsure` hoặc `changeOf().ok`). Xác nhận xong giữ bản chụp `{ order, method, given, total }`; đơn khôi phục sau tải lại không biết `given` ⇒ bỏ dòng `Khách đưa…`, số to là tổng tiền, nhãn `Đã thanh toán`.
- `unsure` ⇒ `ad-banner ad-banner--danger` `role="alert"` trong giỏ; khoá nút xoá ghế, đổi cách trả, `Bỏ chọn tất cả`.
- `PrintService.print(tickets: PrintTicket[]): Promise<void>` — dựng `div.print-area` (con trực tiếp của `body`, mỗi vé một `cb-ticket-print`), chờ `document.fonts.ready` (nếu có), đo vé cao nhất, chèn `<style>` `@page { size: 80mm <cao>mm; margin: 0 }` với `cao = ceil(px × 25.4 / 96) + 2`, rồi `window.print()`; gỡ khi `afterprint` hoặc ở lần in sau. **Không dùng `size: 80mm auto`** như SCREENS.md: cú pháp đó không hợp lệ, trình duyệt bỏ qua cả dòng và in khổ A4.
- `styles.css`: màn hình ẩn `.print-area`; `@media print` ẩn mọi con khác của `body`, mỗi `cb-ticket-print` `break-after: page` (trừ tờ cuối), nền trắng.
- Sau xác nhận: vẽ màn đã thanh toán trước (`afterNextRender`), rồi mới in (hộp thoại in của Chrome chặn luồng chính). `In lại` in lại cả đơn. Xem trước 2 vé đầu trong `.pos-paper`.

- [ ] **Step 1: Test đỏ.**
  - `pos-keys.spec.ts`: mỗi quy tắc một ca; thêm `'vừa bấm ghế bằng chuột rồi Enter là xác nhận'` (`target 'control'`, `byKeyboard false`, `payable`) và `'đi bằng mũi tên rồi Enter là chọn ghế'`.
  - `print.service.spec.ts` (`window.print` spy): 2 vé ⇒ 2 `cb-ticket-print` lúc `print` được gọi; `<style>` có `size: 80mm` và không có `auto`; phát `afterprint` ⇒ gỡ hết; gọi hai lần liền ⇒ chỉ còn một `.print-area`.
  - `pos.page.spec.ts` thêm:
    - `'tiền mặt đủ'`: 190.000, bấm `200.000` ⇒ `Tiền thối` `10.000\u00a0₫`; bấm `100.000` ⇒ `Còn thiếu` `90.000\u00a0₫`, nút xác nhận khoá.
    - `'Enter xác nhận'` ⇒ `POST /counter/orders {holdId, paymentMethod:'CASH'}`; flush ⇒ `Tiền thối cho khách`, `10.000\u00a0₫`, `Khách đưa 200.000\u00a0₫ · Tổng 190.000\u00a0₫`, `Đã gửi 2 vé tới máy in`; `PrintService.print` nhận 2 vé.
    - `'thẻ'` ⇒ không có ô `Khách đưa`; `paymentMethod:'CARD'`; `Đã thu bằng thẻ`.
    - `'đơn mới'` ⇒ giỏ trống, cách trả về tiền mặt, `given` trống, vẫn ở suất đó.
    - `'mất phản hồi'` ⇒ chữ cảnh báo, Esc không có request; Enter ⇒ gửi lại cùng `holdId`.
    - `'F2 focus ô tìm'`; `'Enter trong ô tìm chọn suất đầu'`; `'Esc xoá chữ tìm trước, rồi mới bỏ ghế'`; `'rời trang thì phím tắt không còn tác dụng'`.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; build development không lỗi.
- [ ] **Step 5: Playwright MCP** (đặt `window.print` giả bằng `addInitScript` để không treo hộp thoại):
  - 1366×768: chọn 2 ghế VIP bằng chuột, bấm `200.000`, Enter ⇒ so `ban-tai-quay.1366.png` (trước) và `.da-thanh-toan.1366.png` (sau). 1920×1080, thẻ ⇒ so `.the.1920.png`. Đếm thao tác sau khi chọn ghế: ≤ 3.
  - Giữ Enter 1 giây ⇒ vẫn ở màn đã thanh toán.
  - Mất phản hồi: `page.route` cho request `counter/orders` tới server rồi `abort` ⇒ cảnh báo; gỡ route, Enter ⇒ cùng mã đơn, in được. Lặp lại, tải trang thay vì bấm lại ⇒ hiện màn đã thanh toán.
  - Khổ in: `page.context().newCDPSession(page)` → `Page.printToPDF { preferCSSPageSize: true, printBackground: true }` ⇒ PDF rộng 80 mm (~227 pt), số trang = số vé, không trang trắng. Trình duyệt không cho in PDF ⇒ `emulateMedia({ media: 'print' })`, đo `.print-area`, ghi rõ là chưa kiểm PDF.
  - Bàn phím trọn: F2 → gõ `hanh` → Enter → Tab tới sơ đồ → mũi tên → Enter chọn ghế → Tab tới `Đủ tiền` → Space → Tab tới nút xác nhận → Enter. Tương phản ⇒ AA. Dừng dev server.
- [ ] **Step 6:** `PROGRESS.md`: tích "Bán tại quầy", "Vé in 80 mm"; ghi khác nguồn: bỏ "Quầy 2", không điền sẵn tiền khách đưa, sơ đồ đo theo khung, `@page` theo chiều cao đo được, nút Đăng xuất thay "Về trang quản trị", ô chọn cụm; ghi chú vận hành: Chrome `--kiosk-printing` để in không hỏi, "Đã gửi tới máy in" chỉ nghĩa là đã mở lệnh in; chưa thử máy in nhiệt thật.
- [ ] **Step 7:** Commit `Quầy: thu tiền mặt/thẻ, tiền thối, phím tắt F2/Enter/Esc, màn đã thanh toán và in vé 80 mm`.

### Task 9: Logic soát vé — đọc QR từ camera, luồng quét → kết quả — *câu 5*

**Files:**
- Modify `package.json`, `package-lock.json` (`npm i jsqr@1.4.0`, chỉ khi câu 5 đã đồng ý), `angular.json` (`cinema-admin` → `allowedCommonJsDependencies: ["jsqr"]`)
- Create `projects/cinema-admin/src/app/pages/gate/{gate.model,qr-scanner,gate-session,feedback}.ts` + spec

**Interfaces:**
- `gate.model.ts` (hàm thuần):
  - `interface GateView { ok: boolean; main: string; seat?: string; sub: string; log: string }`.
  - `gateView(r: CheckinResult, c: { now: Date; cinemaId: string; tenant: string; manual: boolean; lostBefore: boolean }): GateView`. `VALID` ⇒ `Phòng 3 · 19:30` / `Ghế F7, F8` / `${phim} · 2 khách`. `ALREADY_USED` ⇒ `Vé đã dùng lúc 19:12` (khác ngày thì thêm ` · 11/12`), sub `Ghế H4 · Phòng 3 · suất 19:30`. `WRONG_SHOWTIME` khác `cinemaId` ⇒ `Sai cụm rạp — vé ở …`; cùng cụm ⇒ `Sai suất chiếu — vé suất 21:45` (khác ngày thì thêm ` · T4 · 23/12`), sub `${phim} · ${phòng} · Ghế …`, thêm `. Mời khách quay lại lúc ${giờ chiếu − 15 phút}.` khi mốc đó còn ở phía trước trong hôm nay. `WRONG_TENANT`, hoặc `INVALID` khi `manual` ⇒ `Vé không thuộc rạp này`. `INVALID` khi quét ⇒ `Mã QR không phải vé xem phim`. `VOID` ⇒ `Vé đã bị hủy`.
  - `log` (dòng 10 lượt gần nhất): hợp lệ `Ghế F7, F8 · Phòng 3 · 2 khách` (1 khách thì bỏ đuôi); đã dùng `Vé đã dùng lúc 19:12 · Ghế H4`; còn lại = `main`.
  - `defaultShow(shows: DayShow[], nowMs): string` — suất chưa hết có giờ chiếu gần `now` nhất; không có ⇒ `'all'`.
- `QrScanner` (`@Injectable`): `state: Signal<'starting' | 'on' | 'denied' | 'none' | 'insecure' | 'error'>`; `start(video, onSeen: (text: string) => void): Promise<void>`; `stop(): void`. `getUserMedia({ video: { facingMode: { ideal: 'environment' } }, audio: false })`; mỗi 120 ms vẽ hình vuông giữa khung vào canvas 480×480, gọi `QR_DECODER(data, w, h): string | null` (token; mặc định `import('jsqr')`, `inversionAttempts: 'dontInvert'`). Tab ẩn ⇒ tắt camera, hiện lại ⇒ bật lại. `stop()` tắt mọi track, kể cả khi `getUserMedia` về sau lúc đã `stop`.
- `feedback.ts`: `GateFeedback.unlock()` (trong cú chạm đầu), `play(ok: boolean): { sound: boolean; vibrate: boolean }` — Web Audio, không thêm file âm thanh; hợp lệ 1 tiếng cao, lỗi 2 tiếng trầm; rung `[80]` / `[120, 80, 120]`. `feedbackText(ok, r): string | null` — chỉ nói điều đã làm được (`Đã phát âm báo` khi máy không rung; cả hai không được ⇒ null).
- `GateSession` (`@Injectable`, cung cấp ở trang): `phase: Signal<'scanning' | 'checking' | 'result'>`, `view: Signal<GateView | null>`, `recent: Signal<{ ok; time; text }[]>` (tối đa 10, mới nhất trước), `problem: Signal<string | null>`, `justSeen: Signal<boolean>`; `seen(text)`, `submitCode(code): Promise<void>`, `configure(c: { showtimeIds: string[]; cinemaId: string; tenant: string })`, output callback `onChecked(ok)`.
  - `seen`: ngoài `scanning` ⇒ chỉ cập nhật mốc "vừa thấy". Mã trùng mã vừa gửi mà chưa vắng 3 000 ms ⇒ không gửi, `justSeen = true`. Mã khác ⇒ gửi ngay.
  - Kết quả hiện 1 500 ms rồi về `scanning`. Lỗi `NETWORK`/5xx ⇒ **không** hiện màn đỏ, `problem` = chữ mất mạng, quên mã vừa gửi để quét lại được ngay, nhớ mã đó cho `lostBefore`.
  - Lỗi 401/403 ⇒ `problem` = `e.message`.

- [ ] **Step 1: Test đỏ.**
  - `gate.model.spec.ts`: 6 kết quả + biến thể khác ngày, `'khác cụm'`, `'giờ mời quay lại đã qua thì bỏ câu mời'`, `'nhập tay không thấy'`, `'từng mất mạng'`; không chuỗi nào có `null`; `defaultShow` (đang giờ vào cửa, giữa hai suất, hết suất).
  - `gate-session.spec.ts` (giả timer): `'quét hợp lệ rồi tự về'` (body `{qr, showtimeIds}`; 1 499 ms còn, 1 500 ms về `scanning`); `'giữ mã trong khung không gửi lại'` (`seen` mỗi 120 ms trong 10 giây ⇒ 1 request); `'vắng 3 giây rồi quét lại thì gửi'`; `'mã khác được nhận ngay'`; `'đang kiểm thì bỏ qua mã khác'`; `'mất mạng không báo vé sai'` + `'quét lại ngay sau mất mạng'`; `'10 lượt gần nhất'`; `'nhập tay gửi code'`.
  - `qr-scanner.spec.ts` (`getUserMedia` giả, `QR_DECODER` giả): từ chối quyền ⇒ `denied`; `NotFoundError` ⇒ `none`; không có `mediaDevices` ⇒ `insecure`; `stop()` trước khi `getUserMedia` xong ⇒ track vẫn bị tắt; tab ẩn ⇒ tắt.
  - `jsqr.spec.ts`: ảnh dựng từ `qrModules(<chuỗi QR dài như thật: 'T.' + 2 UUID + chữ ký 43 ký tự>)`, 6 điểm mỗi ô + lề 4 ô ⇒ giải mã ra đúng chuỗi (xác nhận QR trên vé đọc được, việc 4b để lại).
  - `feedback.spec.ts`: 4 tổ hợp chữ; không có `AudioContext`/`vibrate` thì không ném lỗi.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `npx ng build cinema-admin` ⇒ `jsqr` nằm ở chunk lazy, không vào `initial`.
- [ ] **Step 5:** Commit `Soát vé: đọc QR bằng camera, bỏ qua mã đọc lặp, diễn giải kết quả và lý do không hợp lệ`.

### Task 10: Màn Soát vé

**Files:** Create `projects/cinema-admin/src/app/pages/gate/gate.page.{ts,html,css,spec.ts}`; Modify `app.routes.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: Task 9; Task 5 (`DayShowsLoader`, `pollWhileVisible`); Task 4 (`RapStore.theme`, `SessionStore`); `CheckinApi.stats`; ui `BottomSheetComponent`, `cb-select`, `cb-text-field`.
- `GatePage` (`app-gate-page`), DOM theo `d3-Gate.dc.html`, `min-height: 100dvh`, trang cuộn được; lớp kết quả `position: fixed` phủ đúng màn hình (nguồn dùng `absolute` trên khung 844px, ở trang dài sẽ lệch).
  - Vào trang `rap.theme('dark')`, rời trang `rap.theme('light')`.
  - Nút trái: có quyền bán ⇒ link `/quay` `aria-label="Về Bán tại quầy"`; chỉ soát vé ⇒ nút `log-out` `Đăng xuất`. Avatar 2 chữ. Nhiều cụm ⇒ ô chọn cụm phía trên ô chọn suất.
  - Ô suất: `19:30 · Hành Tinh Cuối Cùng · Phòng 3`, cuối là `Tất cả suất hôm nay`; mặc định `defaultShow`. `showtimeIds` = suất đang chọn, hoặc mọi suất trong danh sách khi chọn tất cả. Danh sách tải lại khi đổi ngày và mỗi lần tab hiện lại.
  - Bộ đếm từ `stats` (`guestsIn`, `guests`): tải khi đổi suất, sau mỗi lượt hợp lệ, và mỗi 15 giây (cửa khác cũng soát). `guests` 0 ⇒ thanh 0%, không `NaN`.
  - Khung camera là `button.gt-cam` chứa `video` (`playsinline`, `muted`) dưới lớp khung; chạm = mở khoá âm báo + thử lại camera khi lỗi. Nhãn `Camera đang bật` chỉ khi `state 'on'`; các trạng thái khác dùng chữ tự đặt, `Nhập mã tay` luôn dùng được.
  - Kết quả `role="alert"`; thời gian 1,5 giây giữ nguyên khi `prefers-reduced-motion`.
  - Nhập tay: `cb-bottom-sheet`, ô mono, `autocapitalize="characters"`, `autocomplete="off"`; trống ⇒ nút khoá; Enter gửi; gửi xong đóng bảng, hiện kết quả. Bảng mở thì tạm ngừng nhận mã từ camera.

- [ ] **Step 1: Test đỏ.** `gate.page.spec.ts` (`QrScanner`, `GateFeedback` giả): `'đầu trang và bộ đếm'` (`Đã vào`, `86`, `/ 120`, `còn 34 khách`); `'mặc định suất gần giờ nhất'`; `'tất cả suất gửi danh sách id'`; `'quét hợp lệ'` (`.gt-result--ok`, `Phòng 3 · 19:30`, `Ghế F7, F8`, tải lại `stats`); `'vé đã dùng'` (`.gt-result--bad`); `'mất mạng hiện dải báo, không phủ đỏ'`; `'nhập mã tay'` (trống thì khoá; ` 9puua8ua-1 ` ⇒ gửi `code`; bảng đóng); `'camera bị từ chối'`; `'theme tối rồi trả lại'`; `'người soát vé không có link quầy'`.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; build không lỗi.
- [ ] **Step 5: Playwright MCP** 390×844, tài khoản `soat-ve@may-xanh…`. Camera giả: `addInitScript` thay `navigator.mediaDevices.getUserMedia` bằng `canvas.captureStream(15)` và hàm `window.__qr(modules)` vẽ ma trận QR (tính bằng `node` + `qrcode-generator` từ `tickets[].qr` / `order.qr` của đơn thật). Dùng cách này vì Playwright MCP không nhận cờ `--use-file-for-fake-video-capture` như spec §5.8; giải mã vẫn chạy thật.
  - So `soat-ve.dang-quet`, `.hop-le`, `.ve-da-dung`, `.sai-suat`, `.ve-rap-khac` (vé Hải Đăng), `.ve-da-huy` (`update ticket set status = 'VOID'` cho một vé thử trên DB Compose), `.nhap-ma-tay`.
  - Để nguyên QR trong khung 10 giây ⇒ một lần xanh, không đỏ. Hai context quét cùng vé ⇒ một xanh một đỏ; bộ đếm context kia cập nhật trong 15 giây.
  - Vé suất ngày mai với `Tất cả suất hôm nay` ⇒ `Sai suất chiếu`, `GET /admin/orders/{id}` cho thấy vé vẫn `VALID`.
  - Từ chối camera (hàm giả ném `NotAllowedError`) ⇒ chữ hướng dẫn, nhập tay chạy. Tương phản mọi chữ trên 2 nền kết quả ⇒ AA; ảnh chuyển xám vẫn phân biệt được hai kết quả. Không tràn ngang. Dừng dev server.
- [ ] **Step 6:** `PROGRESS.md`: tích "Soát vé"; ghi: bỏ "Cửa 1"; vé hủy chỉ kiểm bằng SQL vì chưa có chức năng hủy vé; thêm kết quả khác cụm, QR lạ, mất mạng (chữ tự đặt); màn hình có thể tự tắt khi để lâu (chưa dùng Wake Lock); chưa thử camera điện thoại thật.
- [ ] **Step 7:** Commit `Màn Soát vé: chọn suất, bộ đếm khách, camera tự quét, kết quả phủ màn, nhập mã tay, 10 lượt gần nhất`.

### Task 11: Vòng trọn trên trình duyệt, kiểm tổng, PR

**Files:** Modify `PROGRESS.md`, `CLAUDE.md` (dòng chạy cinema-admin: route, tài khoản mẫu, cách in)

- [ ] **Step 1: Vòng demo** (3 context: khách 390×844 `may-xanh.localhost:4200`, thu ngân 1366×768, soát vé 390×844), cùng một suất hôm nay:
  - Khách và thu ngân cùng bấm một ghế ⇒ một bên được, bên kia toast `vừa có người khác chọn`.
  - Khách trả tiền online ⇒ ghế thành đã bán ở quầy. Thu ngân bán 2 ghế tiền mặt ⇒ ghế thành đã bán ở trang khách; in 2 vé.
  - Soát vé: QR đơn online ⇒ hợp lệ; QR một vé quầy ⇒ hợp lệ; mã in của vé quầy thứ hai nhập tay ⇒ hợp lệ; quét lại ⇒ đã dùng. `Đã vào` = tổng khách. Trang Tra cứu của khách hiện `Đã soát`.
- [ ] **Step 2: Ca biên:**
  - Bán online tắt (`onlineSalesEnabled: false`, `PUT` đủ trường như 4c) ⇒ quầy vẫn bán được. Bật lại.
  - Hải Đăng: `--brand` `#d93b0c` ở quầy; màu rạp đúng ở soát vé (theme tối).
  - Access token hết hạn: route giả trả 401 một lần cho `counter/orders` ⇒ tự làm mới, đơn tạo một lần. Hết phiên thật khi đang giữ ghế ⇒ đăng nhập lại ⇒ ghế còn.
  - `docker compose stop realtime-gateway` ⇒ dải kết nối lại ở quầy, không chọn được ghế mới, ghế đã giữ vẫn thu tiền được; `start` lại.
  - Console không có lỗi ngoài các 401/409 cố ý.
- [ ] **Step 3:** `PROGRESS.md`: ghi vòng demo + ca biên, quyết định của bước 5 (6 câu đã chốt), chênh lệch còn lại so với ảnh, minor để sau.
- [ ] **Step 4:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh.
- [ ] **Step 5:** Commit `PROGRESS: bước 5 xong — quầy, vé in 80 mm, soát vé trên backend thật`. Push, mở PR base `main` tiêu đề `Bước 5: Bán tại quầy, vé in 80 mm, Soát vé (kèm Đăng nhập)`; mô tả: tóm tắt theo task, kết quả kiểm, bảng So màn với API, dòng **"Phụ thuộc DungTran1504/cinema-be#<số PR Task 2> (merge trước)"**, minor để sau. Không ghi mật khẩu. Xem CI một lần. Không merge.
- [ ] **Step 6:** Nhả mọi lượt giữ thử; `docker compose --profile apps stop` trong `cinema-be` (giữ container). Báo người dùng Docker Desktop vẫn mở. Cập nhật HANDOFF mục 5 + mục 4 (việc tiếp theo: kế hoạch bước 6, bắt đầu bằng khung cinema-admin, Tổng quan, Lịch chiếu).
