# cinema-fe — Bản thiết kế dựng frontend

Ngày: 17/12/2026. Nguồn giao diện: bộ bàn giao Claude Design ngày 16/12 (`cinema-be/docs/design-handoff/`, sẽ chép thành `cinema-fe/docs/design/`). Bản thiết kế hệ thống: `2026-12-06-cinema-booking-design.md` (§6, §7.1, §9–11, §17). Bản yêu cầu UI/UX: `2026-12-07-cinema-booking-ui-ux-brief.md`.

## 1. Mục đích

- Dựng toàn bộ frontend của hệ thống đặt vé đa rạp theo thiết kế đã chốt (hướng B "Điện ảnh"), nối với API thật của `cinema-be` (đã code xong, đã chạy kiểm trên k3d).
- Lý do gấp: điều kiện lên cụm GCP (spec §17, mục tiêu 11/01, muộn nhất 20/01/2027) là **demo trọn vòng trên local**: rạp tạo suất → khách online và quầy tranh ghế → trả tiền → soát vé. FE là đường găng, chưa có dòng code nào.

## 2. Mục tiêu, không làm, phản mục tiêu

**Mục tiêu**
- 3 app (`booking-web`, `cinema-admin`, `platform-admin`) + 4 thư viện (`ui`, `seat-map`, `api-client`, `realtime`) trong một workspace Angular, đủ mọi màn trong `docs/design/screens/SCREENS.md`, kể cả các trạng thái (đang tải, trống, lỗi, mất mạng, kết nối lại, hết phiên, không có quyền).
- Mỗi màn khớp ảnh thiết kế ở đúng khung (điện thoại 390×844, máy tính 1440×900, quầy 1366×768 và 1920×1080), kiểm bằng Playwright MCP, chênh lệch còn lại ghi vào `PROGRESS.md`.
- Nối API thật qua proxy dev tới Docker Compose của `cinema-be`; realtime sơ đồ ghế qua WebSocket thật.
- Restyle 2 trang Thymeleaf của `payment-mock` (cổng thanh toán `pay.html`, nút vặn sự cố `chaos.html`) theo `d2-Gateway` và `d5-Chaos`.

**Không làm (đợt này)**
- Image nginx, chart Helm, workflow deploy cho FE: để một kế hoạch riêng sau bước 7, trước khi lên cụm. *(Lựa chọn của mình: deploy không chặn việc làm màn; kế hoạch hạ tầng hiện có đã có khuôn để chép.)*
- App mobile; mọi thứ trong brief §13 (combo, voucher, tài khoản khách, email/SMS gửi vé…).
- Tạo dữ liệu thật hay tên miền thật.

**Phản mục tiêu** (chạy được nhưng vẫn coi là hỏng)
- Nhúng React hay chép `reference/react/` vào bundle.
- Viết mã màu/px rời rạc cho thứ đã có token; hardcode màu thương hiệu thay vì `applyBrand`.
- Đổi hợp đồng API của backend để chiều FE mà không qua PR có test bên `cinema-be`.
- Phân biệt trạng thái chỉ bằng màu; điều khiển không dùng được bằng bàn phím.

## 3. Ràng buộc

- Máy: Node 20.19 (nvm, chưa có Node 22) ⇒ **Angular 21** (yêu cầu `^20.19 || ^22.12 || >=24`; Angular 22 cần Node ≥ 22.22).
- Ổ còn ~17 GB, Docker chiếm ~65 GB. Không tự dọn cache của người dùng. `node_modules` của workspace ước ~0,5–1 GB.
- Hỏi người dùng trước khi tải/cài phần mềm, mở Docker Desktop, hay dọn ổ. Không đụng container công việc (mongo, mysql, rabbitmq, redis).
- Git (giống `cinema-be`, `cinema-infra`): nhánh + PR, base luôn `main`, không PR chồng; Claude tự commit/push/mở PR; **chỉ merge khi người dùng nói "duyệt"/"merge"**. Commit tiếng Việt + `Co-Authored-By`, PR kết thúc bằng dòng 🤖. Comment code tiếng Việt, ít, ngắn. TDD cho logic.
- `booking-service` chỉ chấp nhận `returnUrl` bắt đầu bằng `http://localhost:4200/`, `http://{slug}.localhost:4200/` hoặc `cinemaapp://` (`application-local.yml`, `application-compose.yml`) ⇒ booking-web dev **phải chạy cổng 4200**.
- Cổng Compose: core-api 18081, booking-service 18082, realtime-gateway 18083 (`/ws`), payment-mock 18084, Postgres 15432, Redis 16379.

## 4. Các phương án đã cân nhắc

| Phương án | Được | Mất | Chọn |
|---|---|---|---|
| **Repo mới `cinema-fe`, workspace Angular CLI thường** | Khớp giả định của bộ bàn giao (`cinema-fe/docs/design/`); ít công cụ; CI của `cinema-be` giữ nguyên | Phải dựng CI riêng | **Người dùng chọn (17/12)** |
| Repo mới, dùng Nx | Cache build, test theo phần bị ảnh hưởng, generator | Thêm công cụ + cấu hình; lợi ích nhỏ với 3 app | — |
| Thư mục `frontend/` trong `cinema-be` | Chung PR, chung CI | Trộn Maven và npm; sửa `ci.yml` + `changed-modules`; đường dẫn bộ bàn giao lệch | — |

Thứ tự làm cũng đã cân nhắc: **(A) theo đúng `PROGRESS.md` bước 0→7** hay (B) lát cắt demo trước. **Người dùng chọn A (17/12)**: làm đủ từng bước theo thứ tự; vòng demo chỉ chạy được khi xong bước 5 (quầy, soát vé) và màn Lịch chiếu của bước 6.

## 5. Thiết kế

### 5.1 Repo và cấu trúc

- Thư mục `~/Workspace/cinema-booking/cinema-fe`, repo GitHub `DungTran1504/cinema-fe` **public** như 2 repo kia *(lựa chọn của mình)*.
- `ng new cinema-fe --create-application=false`, rồi:
  - `projects/booking-web`, `projects/cinema-admin`, `projects/platform-admin` (application).
  - `projects/ui`, `projects/seat-map`, `projects/api-client`, `projects/realtime`: thư viện **dạng mã nguồn**, import qua `paths` trong `tsconfig.json` (`@cinema/ui`, `@cinema/seat-map`, `@cinema/api-client`, `@cinema/realtime`), không build bằng ng-packagr *(lựa chọn của mình: chỉ dùng nội bộ, không phát hành)*.
- `docs/design/` = bản chép nguyên `cinema-be/docs/design-handoff/`; `PROGRESS.md` ở gốc (chép từ `docs/design/PROGRESS.md`, tích dần); `CLAUDE.md` có lệnh thường dùng + nội dung `CLAUDE-snippet.md`.
- Bản gốc `design-handoff/` và `.zip` trong `cinema-be` (chưa commit) để nguyên, không xoá.

### 5.2 Công nghệ

- Angular 21 theo mặc định của `ng new` bản 21: component standalone, signals, control flow `@if/@for`, test bằng Vitest. Router, `HttpClient` + interceptor hàm.
- RxJS chỉ ở biên (HTTP, WebSocket); trạng thái màn dùng signals.
- Không thêm thư viện UI (Material, Bootstrap…): mọi thứ dựng từ lib `ui` theo thiết kế.
- Thư viện thêm dự kiến (chọn cụ thể khi tới bước): sinh QR cho vé, quét QR bằng camera cho Soát vé.

### 5.3 Style và thương hiệu

- `tokens.css` + `@font-face` (Plus Jakarta Sans, JetBrains Mono, có bộ chữ tiếng Việt) + `bundle.css` (class `cb-*`) là style toàn cục của cả 3 app, khai trong `angular.json`.
- CSS bố cục màn: `flow.css`, `dir-b.css` (booking-web); `admin.css`, `pos.css`, `gate.css` (cinema-admin); `platform.css` (platform-admin, payment-mock nút vặn).
- `data-theme`: `dark` cho booking-web; `light` cho quản trị; Soát vé dùng nền tối theo `gate.css`.
- `brand.ts` trong lib `ui`: port `deriveBrand`/`applyBrand` từ `reference/react/color.js`, unit test 2 rạp mẫu (Mây Xanh `#2f80ed` → `#2073df`, Hải Đăng `#f2542d` → `#d93b0c`, cả dark lẫn light).
- Pipe `vnd`, `duration`, `dayLabel`, `clock` theo `reference/react/util.js`.

### 5.4 Component

- Lib `ui`: 33 component trong `components/COMPONENTS.md` trừ nhóm sơ đồ ghế. Selector `cb-<tên-kebab>`, input giữ tên prop, `onX` → output `x`, **giữ DOM + class `cb-*`** của `reference/react/*.jsx` để dùng thẳng `bundle.css`.
- Lib `seat-map`: Seat, SeatLegend, SeatMap (chế độ `customer`, `cashier`, `editor`), HoldTimer, SummaryBar, LiveIndicator, theo `INTERACTIONS.md` §1–3 và `reference/react/seat.jsx`. SeatMap nhận `room` + `state` + `connection`; không tự mở WebSocket.
- Trang `/_ds` trong booking-web hiển thị mọi biến thể/trạng thái (dark + light) và Phòng 1, 3, 5 mẫu; dùng làm nơi so ảnh.

### 5.5 Gọi API

- Lib `api-client`: service viết tay, có kiểu, theo controller của backend:
  - Công khai: `core/public` (tenant, cinemas, movies, showtimes), `booking/showtimes/{id}/seats` + `availability`, `booking/holds`, `booking/orders`, `booking/tickets/lookup`.
  - Nhân viên: `core/auth` (login/refresh/logout), `core/admin/*` (cinemas, rooms, movies, showtimes + open/cancel/copy, prices, staff, settings, media), `booking/admin/orders`, `booking/admin/reports`, `booking/counter/orders`, `booking/checkin`.
  - Nền tảng: `core/platform/tenants` (+ merchant).
- **Tenant:** booking-web đọc slug từ Host (`<slug>.localhost:4200` khi dev; `<slug>.<domain>` thật), interceptor gắn `X-Tenant` cho mọi lời gọi công khai. Slug sai / rạp không tồn tại → màn 10 "không tìm thấy rạp". App nhân viên lấy tenant từ JWT, không gửi `X-Tenant`.
- **Giữ ghế và vé:** lưu `holdId` + `holdToken` (header `X-Hold-Token`, cũng là chìa xem đơn `GET /booking/orders/{id}`) vào `localStorage` theo mã đơn, xoá sau giờ chiếu *(lựa chọn của mình)*. Nhờ vậy link `/don/:id/ve` vẫn mở được khi đóng tab, trên cùng máy. Máy khác hoặc trình duyệt khác thì dùng Tra cứu: `POST /booking/tickets/lookup` trả đủ `OrderView` (gồm `qr` và `tickets`), nên màn Tra cứu dựng thẳng vé điện tử từ kết quả, không cần token.
- **Đăng nhập nhân viên:** access token trong bộ nhớ, refresh token trong `localStorage` (spec §11: header `Authorization: Bearer`, không cookie); 401 → refresh một lần → thất bại thì hộp thoại "Phiên hết hạn" không đóng được, đăng nhập lại giữ nguyên route + bộ lọc. Menu và route guard theo vai trò (`PLATFORM_ADMIN`, `TENANT_OWNER`, `CINEMA_MANAGER`, `CASHIER`, `TICKET_CHECKER`); sau đăng nhập chuyển theo vai trò (chủ rạp → Tổng quan, thu ngân → Quầy, soát vé → Soát vé).
- **Thanh toán:** tạo đơn với `returnUrl = <origin>/don/:id/xac-nhan`, chuyển hẳn sang `payUrl` của payment-mock; quay về thì hỏi trạng thái đơn (poll) theo `INTERACTIONS.md` §4.

### 5.6 Realtime

- Lib `realtime`: WebSocket thuần tới `/ws`, theo spec §9: gửi `subscribe` theo `showtimeId` → nhận `snapshot` (+`version`) → `delta`. Lệch `version` (không phải cũ + 1) ⇒ xin lại snapshot; đồng bộ định kỳ ~30 giây; ping ~25 giây; nhận `{"type":"reconnect"}` hoặc mất kết nối ⇒ nối lại với độ trễ ngẫu nhiên tăng dần rồi subscribe lại.
- Xuất ra signal trạng thái ghế và trạng thái kết nối (`live` / `reconnecting`) cho SeatMap và LiveIndicator.
- OccupancyBar ở Tổng quan **không dùng WebSocket** *(lựa chọn của mình)*: gateway giới hạn 5 suất mỗi kết nối (`realtime.max-subscriptions`) và 20 kết nối mỗi IP, trong khi một rạp có hơn 5 suất mỗi ngày. Thay vào đó, hỏi `GET /booking/showtimes/availability?ids=…` khoảng 15 giây một lần. Không phải sửa backend. Tab ẩn (`visibilitychange`) thì dừng hỏi; hiện lại thì hỏi ngay. *(Bước 6a: hỏi `reports/summary` thay cho `availability`, cùng nhịp, để thẻ số, biểu đồ và bảng lấy chung một nguồn.)*

### 5.7 Chạy local

- `npm start` mỗi app: booking-web **4200**, cinema-admin 4201, platform-admin 4202 *(cổng 4201/4202 là lựa chọn của mình)*. Proxy dev: `/api/v1/core` → 18081, `/api/v1/booking` → 18082, `/ws` → 18083 (ws).
- `returnUrl`: FE dựng từ `location.origin`, không viết cứng cổng. Danh sách cho phép ở backend đã nằm trong cấu hình `cinema.booking.allowed-return-url-prefixes` (ghi đè được bằng biến môi trường), so khớp tiền tố bắt buộc kết thúc bằng `/` và có `{slug}`. Số 4200 chỉ có trong profile `local`/`compose`. **Không bật CORS:** FE luôn gọi cùng origin (proxy khi dev, Traefik khi chạy cụm).
- Trình duyệt tự phân giải `*.localhost` về máy mình ⇒ mở `may-xanh.localhost:4200` là chạy đúng luồng `X-Tenant` mà không sửa file hosts.
- Script `scripts/seed-dev.sh` (trong `cinema-fe`) tạo dữ liệu mẫu brief §12 qua API: 2 rạp Mây Xanh + Hải Đăng, cụm, Phòng 1/3/5, giá 75.000/95.000/180.000, 5 phim, suất chiếu 7 ngày, tài khoản nhân viên mỗi vai trò (email `@example.com`). Mật khẩu dev ghi trong file cấu hình mẫu của repo, không nói trong chat.
- Backend chạy bằng `docker compose up` trong `cinema-be`: cần Docker Desktop ⇒ hỏi người dùng trước khi mở.

### 5.8 Kiểm

- Logic (brand, pipe, đồng hồ, realtime version/reconnect, interceptor, tính tiền thối, kiểm tên miền con, kiểm lỗi trình vẽ…): Vitest, TDD (test đỏ trước).
- Component: test hành vi chính (bàn phím SeatMap, khóa chọn khi `reconnecting`, 409 → rung + toast).
- Mỗi màn: chạy app, Playwright MCP (bản của plugin) mở route ở đúng khung ảnh, chụp, đặt cạnh ảnh trong `docs/design/screens/`, sửa đến khi khớp; kiểm Tab/Enter/mũi tên và tương phản; ghi `PROGRESS.md`.
- Soát vé quét liên tục nên đọc lặp cùng một mã: FE bỏ qua mã vừa gửi trong lúc đang phủ kết quả và vài giây sau đó.
- Soát vé: kiểm bằng camera giả của Chrome (Playwright mở Chromium với `--use-fake-device-for-media-stream` + `--use-file-for-fake-video-capture` phát ảnh QR) và bằng nhập mã tay. Thử trên điện thoại thật là tuỳ chọn, hỏi người dùng ở bước 5, vì cần máy của người dùng và HTTPS trong mạng LAN (cài mkcert hoặc dùng tunnel). *(Lựa chọn của mình.)*
- Template: Angular 21 build AOT trong `ng build`; chạy `ng build` mỗi app trước khi mở PR.
- CI `cinema-fe` (GitHub Actions): lint + test + build 3 app khi có PR và khi push `main`.

### 5.9 Thứ tự và đơn vị bàn giao

Theo `PROGRESS.md`, mỗi bước một nhánh + PR (bước lớn tách nhiều PR theo nhóm màn như prompt mẫu trong README bộ bàn giao):

| Bước | Nội dung | PR dự kiến |
|---|---|---|
| 0 | Workspace, CLAUDE.md, PROGRESS.md, `docs/design/`, CI, proxy, seed-dev | 1 |
| 1 | Token, phông, `brand.ts`, 4 pipe | 1 |
| 2 | Component nền tảng + `/_ds` | 1–2 |
| 3 | Lib `seat-map` + lib `realtime` | 1–2 |
| 4 | booking-web màn 1–3; 4–6 + restyle `pay.html` (PR riêng ở `cinema-be`); 7–10 | 3 (+1 `cinema-be`) |
| 5 | Quầy, vé in 80 mm, Soát vé | 1–2 |
| 6 | cinema-admin: khung + Đăng nhập + Tổng quan + Lịch chiếu; Phim + Cụm rạp & Phòng + Trình vẽ; Bảng giá + Đơn hàng + Nhân viên + Cài đặt; trạng thái chung | 3 |
| 7 | platform-admin + restyle `chaos.html` (PR riêng ở `cinema-be`) | 1 (+1 `cinema-be`) |

Sau bước 6 (Lịch chiếu) là chạy được vòng demo; kiểm vòng demo end-to-end trên local rồi ghi vào `PROGRESS.md`.

**Mốc lên cụm:** không có danh sách cắt, làm đúng thứ tự A. Quy tắc lùi theo spec §17: quá 20/01 mà demo chưa chạy thì vẫn lên cụm với phần đã có, làm nốt FE song song trên local. Lên cụm **không cần** FE đã deploy, vì các thí nghiệm E1–E10 bắn thẳng vào API bằng k6. Kế hoạch deploy FE (nginx + Helm) vì vậy làm được sau bước 7, kể cả khi cụm đã chạy.

### 5.10 Khi thiết kế cần dữ liệu mà API chưa có

Đầu mỗi bước, so từng màn với API hiện có *(lựa chọn của mình)*:
- Thiếu nhỏ (thêm trường, thêm endpoint đọc): sửa ở `cinema-be` bằng PR riêng có test, rồi mới làm màn.
- Thiếu lớn (tính năng mới hẳn): dựng màn với phần backend hỗ trợ, ghi rõ phần thiếu vào `PROGRESS.md` và hỏi người dùng trước khi mở rộng phạm vi.
- **Thứ tự merge:** màn FE được dựng và kiểm trên backend local chạy từ nhánh vá (build lại image `cinema/*:dev` của Compose). PR FE ghi rõ nó phụ thuộc PR nào bên `cinema-be`; PR backend merge trước (người dùng duyệt). Không chờ merge mới làm tiếp.

**Chỗ thiếu đã thấy lúc soát (17/12) và cách xử lý** *(lựa chọn của mình)*:

| Thiết kế cần | Backend hiện có | Xử lý | Bước |
|---|---|---|---|
| Bật/tắt bán online + màn 10 "rạp tạm ngưng online" | `SettingsView`, `TenantView` không có cờ này | Thêm cờ vào cài đặt rạp. booking-service **chỉ chặn tạo lượt giữ online và tạo đơn online**. Không chặn: webhook, đối soát, hoàn tiền của đơn đã tạo; xem vé; tra cứu; soát vé; bán tại quầy | 4 (màn 10), 6 (Cài đặt) |
| Màn Đơn/Vé cần loại ghế, poster, định dạng 2D/3D | `OrderView` chỉ có nhãn ghế, giá, tên phim/rạp/phòng | booking-service không đọc schema của core-api, nên **chụp lúc mở bán**. Loại ghế đã có trong `InventoryPayload.InventorySeat.type`, chỉ cần trả ra `OrderView`. Poster và định dạng thì thêm vào `InventoryPayload`. Sửa luôn N+1 ở danh sách đơn quản trị (`ids.stream().map(views::load)`, khoảng 4 truy vấn mỗi đơn) | 4 |
| Chi tiết 1 rạp ở platform-admin | Không có `GET /platform/tenants/{id}`; `/platform/**` đã chỉ cho `PLATFORM_ADMIN` | Thêm endpoint, **không trả khóa bí mật** (chỉ mã merchant và cờ "đã có khóa"). Khóa chỉ hiện **một lần** ngay sau "Tạo lại", kèm `Cache-Control: no-store`. Nút ẩn/hiện của thiết kế chỉ dùng được lúc đó | 7 |
| Mời nhân viên qua email | Tạo nhân viên cần mật khẩu do người tạo đặt; không có gửi email | Giữ bố cục hộp thoại "Mời", nhưng **backend sinh mật khẩu tạm** bằng `SecureRandom`, trả một lần (`no-store`, không ghi log), kèm nút "Cấp lại mật khẩu tạm". Cờ `mustChangePassword`: đăng nhập bằng mật khẩu tạm chỉ nhận token **không có vai trò**, nên mọi API theo vai trò ở cả 3 service tự từ chối, chỉ gọi được API đổi mật khẩu. Thêm màn "Đổi mật khẩu" (thiết kế không có, dựng theo khuôn Đăng nhập). Không dựng hạ tầng email (brief §13) | 6 |
| Tra cứu vé không giới hạn tốc độ | `tickets/lookup` là `permitAll`, không có giới hạn | Thêm giới hạn theo IP (dùng Redis như `HoldRateLimiter`). Giữ nguyên cơ chế phải khớp cả mã đơn (8 ký tự, khoảng 40 bit) lẫn SĐT; QR đã ký HMAC | 4 |

Đã có sẵn, không cần sửa: lịch sử trạng thái đơn (bảng `order_event`, trả trong chi tiết đơn quản trị); soát vé nguyên tử (`update ticket … where status = 'VALID' returning`).

## 6. Để lại cho người dựng

- Tên/cấu trúc file trong từng app và lib, cách chia route con, cách tổ chức service.
- Thư viện QR cụ thể (sinh và quét), sau khi kiểm chạy được trên Safari iOS + Chrome Android.
- Cách vẽ BarChart, ScheduleTimeline (tự vẽ SVG/CSS theo bản tham chiếu, không thêm thư viện biểu đồ trừ khi cần).
- Cấu hình ESLint/Prettier, cấu trúc workflow CI.
- Chi tiết khớp ảnh từng màn: theo `docs/design/screens/source/*.dc.html`.
