# cinema-fe bước 6a (Khung quản trị, Tổng quan, Lịch chiếu) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Chủ rạp và quản lý cụm đăng nhập vào khung quản trị, xem Tổng quan với số liệu thật, xếp lịch chiếu theo phòng, tạo/sửa/hủy suất, chép lịch và mở bán hàng loạt; hết hai lỗi còn treo từ bước 5 (F5 hai lần mất phiên, mất phản hồi thì ghế treo 10 phút).

**Architecture:**
- `cinema-be` (1 PR, merge trước PR FE): báo cáo Tổng quan đủ trường (trạng thái, định dạng, doanh thu từng suất, so tuần trước, tách kênh theo ngày); refresh token có họ (`family_id`) và ân hạn 20 giây; sửa suất và mở bán cùng lúc không lệch nhau; quầy tạo lượt giữ bằng mã gửi sẵn.
- `cinema-admin`: `AdminShell` (thanh bên + thanh trên + `router-outlet`) bọc `/tong-quan`, `/lich-chieu`; `/quay` và `/soat-ve` vẫn toàn màn, ngoài khung. `LiveData` lo tải, hỏi lặp, giữ dữ liệu cũ khi mất mạng, dùng chung cho hai trang. Mỗi trang gồm hàm thuần (`*.model.ts`) và component.
- Lib: `ui` thêm `cb-stat-card`, `cb-bar-chart`, `cb-data-table`, `cb-schedule-timeline` (tự vẽ SVG/CSS, không thêm thư viện); `api-client` thêm `ReportApi` và API suất/phòng/giá.

**Tech Stack:** Angular 21.2 (zoneless, signals), Vitest + jsdom + `HttpTestingController`; Java 21 + Spring Boot + JdbcClient + Flyway + Testcontainers; Docker Compose (Jib build image); `playwright-core` + Chrome headless. Không gói mới.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.4–5.6, §5.8–5.10, §6. Nghiệp vụ: `2026-12-06-cinema-booking-design.md` §7.1–7.2, §11; `2026-12-07-cinema-booking-ui-ux-brief.md` §8, §8.1, §8.2. Nguồn giao diện (trong `cinema-fe/docs/design/`):
- `screens/SCREENS.md` mục Quản trị rạp; `screens/source/{d4-Nav,d4-Top,d4-Overview,d4-Schedule,d4-Schedule-create,d5-State}.dc.html`, `admin.css`.
- Ảnh `screens/cinema-admin/`: `tong-quan.png`, `lich-chieu.png`, `lich-chieu.tao-suat.png`, `trang-thai.{dang-tai,trong,loi,mat-mang,khong-co-quyen,dang-ket-noi-lai,het-phien}.png`.
- `reference/react/admin.jsx` (`DataTable`, `StatCard`, `BarChart`, `ScheduleTimeline`), `components/*.md` cùng tên, `INTERACTIONS.md`.

**Phạm vi:** đây là PR thứ nhất trong 3 PR của bước 6 (spec §5.9). Để lại: Phim, Cụm rạp & Phòng, Trình vẽ ⇒ **6b**; Bảng giá, Đơn hàng (kèm hủy vé/hoàn tiền), Nhân viên + mật khẩu tạm + đổi mật khẩu, Cài đặt ⇒ **6c**; platform-admin ⇒ **bước 7**. 11 task, không cần tách thêm: Lịch chiếu và Tổng quan dùng chung khung và `LiveData`, và vòng demo cần cả hai.

## So màn với API (§5.10)

Đã so 22/12 với code `cinema-be` (main `a0400cd`) và `cinema-fe` (main `747d3ee`).

| Màn | Hiển thị | Nguồn (endpoint → trường) | Kết quả |
|---|---|---|---|
| Khung | Tên rạp, logo, màu; cụm; tên người, vai trò | `GET /core/public/tenant`, `GET /core/admin/cinemas` (đã lọc theo `cinemaIds`), `StaffUser` | OK, `RapStore`/`SessionStore` có sẵn |
| Khung | 10 mục menu | 6 mục chưa có màn | **Ẩn** tới khi có màn (câu 1) |
| Khung | `Tất cả cụm rạp` | `reports/*` và `showtimes` bắt buộc một `cinemaId` | **Thiếu lớn** ⇒ chưa làm (câu 2) |
| Khung | Ô `Tìm mã đơn, số điện thoại, phim…`; chuông `Thông báo` | Tìm đơn cần màn Đơn hàng (6c); không có khái niệm thông báo | **Thiếu lớn** ⇒ bỏ ở 6a (câu 2) |
| Tổng quan | Doanh thu hôm nay | `GET /booking/admin/reports/summary?cinemaId&date` → `revenue` = tổng đơn `PAID` theo `paid_at`, ngày giờ VN | OK. Đơn không giữ được ghế/hoàn tiền không có `paid_at`, không tính (câu 5) |
| Tổng quan | `12%` · `so với T7 tuần trước`; `3 điểm` | không có | **Thiếu nhỏ** ⇒ Task 1 `previous` |
| Tổng quan | Vé đã bán, Online / Tại quầy | `ticketsOnline`, `ticketsCounter` (bỏ `VOID`) | OK |
| Tổng quan | Lấp đầy trung bình · `12 suất đã chiếu và đang bán` | `showtimes[].sold,total`, nhưng danh sách **gồm cả suất đã hủy** | **Thiếu nhỏ** ⇒ Task 1 bỏ suất hủy |
| Tổng quan | Suất đang mở bán · `6 hôm nay · 12 ngày mai` | không có | **Thiếu nhỏ** ⇒ Task 1 `onSale`, `onSaleNextDay` |
| Tổng quan | Doanh thu 7 ngày, cột tách Online / Tại quầy | `GET /booking/admin/reports/revenue-7d` → `date, revenue` | **Thiếu nhỏ** ⇒ Task 1 thêm `online`, `counter` |
| Tổng quan | `1 đơn không giữ được ghế` · đã hoàn · mã đơn | chỉ có ở `GET /booking/admin/orders` (không lọc theo cụm) | **Thiếu nhỏ** ⇒ Task 1 `noSeat`; link `Xem` chờ 6c |
| Tổng quan | `4 suất ngày mai còn ở Nháp` | `GET /core/admin/showtimes?cinemaId&date` → `status` | OK, FE tự đếm |
| Tổng quan | `Phòng 3 có 2 ghế hỏng` · `F1 và H18` | `GET /core/admin/cinemas/{id}/rooms` → `layout.seats[].broken,label` | OK, FE tự đếm; link `Sửa` chờ 6b |
| Tổng quan | Bảng: giờ, phim, phòng, lấp đầy | `summary.showtimes[]` | OK |
| Tổng quan | Bảng: tuổi, định dạng, trạng thái, doanh thu suất | không có (`showtime_state` có `format, language, age_rating, sales_status`) | **Thiếu nhỏ** ⇒ Task 1 |
| Tổng quan | `Xuất báo cáo` | không có | FE tạo CSV từ số đang hiện (câu 2) |
| Lịch | Phòng, số ghế; `384 ghế · 3D` | `rooms[].seatCounts` đếm cả ghế hỏng; phòng không có thuộc tính 3D | FE đếm ghế không hỏng (khớp `total` của báo cáo); bỏ `· 3D` |
| Lịch | Suất: phim, giờ, định dạng, trạng thái | `ShowtimeView` → `startsAt, endsAt` (gồm 15 phút dọn), `status` (quá giờ đóng bán ⇒ `CLOSED`) | OK |
| Lịch | Suất qua nửa đêm | API trả theo ngày lịch của `startsAt` | OK, FE nới trục và tải thêm hôm trước/hôm sau để xét trùng |
| Lịch | Dải `Phòng 2 có 2 suất chồng giờ`, `Dời sang 21:30`, chú giải `Trùng giờ` | DB chặn trùng giờ **ngay cả với suất nháp** (`showtime_no_overlap`) ⇒ trạng thái này không tồn tại | **Thiếu lớn** ⇒ báo trùng lúc tạo/sửa (câu 3) |
| Lịch | `Mở bán 3 suất` | `POST /core/admin/showtimes/open {ids}` → luôn 200, `[{id, ok, code}]`; mỗi suất một giao dịch; suất đã mở ⇒ `ok` | OK, gọi lại được; FE đổi `code` ra lời |
| Lịch | `Sao chép từ ngày trước` | `POST /core/admin/showtimes/copy {cinemaId, fromDate, toDate}` → `[{sourceId, newId, code}]`, bỏ suất hủy, trùng giờ ⇒ `SHOWTIME_OVERLAP` | OK |
| Lịch | `Ngày` / `Tuần` | không có thiết kế xem tuần | Bỏ (câu 2) |
| Tạo suất | Phim, phòng, giá mặc định | `GET /core/admin/movies`, `rooms`, `GET /core/admin/cinemas/{id}/prices` (chưa đặt ⇒ 0) | OK |
| Tạo suất | `Trùng suất 20:00 Bóng Đêm Thứ Bảy, dọn phòng đến 21:53` | 409 `SHOWTIME_OVERLAP` không nói suất nào | OK, FE tự tìm từ lịch đã tải; bị 409 thì tải lại lịch rồi tìm lại |
| Tạo suất | `Lưu nháp`, `Lưu và mở bán` | `POST /core/admin/showtimes` rồi `POST …/open` | OK |
| Sửa/hủy | không vẽ chỗ bấm | `PUT /{id}` (chỉ nháp, 409 `SHOWTIME_NOT_DRAFT`), `POST /{id}/cancel` (409 `HAS_TICKETS`) | OK, thêm ngăn kéo (câu 4). `PUT` đọc trạng thái không khóa ⇒ có thể đè suất vừa mở bán; `open` đọc suất trước khi khóa ⇒ có thể bán theo giờ cũ: **thiếu nhỏ** ⇒ Task 2 |

## Đã chốt với người dùng 22/12: cả 7 câu theo đề xuất

Các task đã viết theo đề xuất. Phần "Không đồng ý ⇒" giữ lại để tham khảo.

1. **Menu của màn chưa có (Task 7).** Đề xuất **ẩn**; 6b, 6c mỗi màn xong thêm một dòng. 6a có Tổng quan, Lịch chiếu, Bán tại quầy, Soát vé. Lý do: không link chết, không nút mờ khó hiểu lúc demo. Không đồng ý ⇒ hiện đủ 10 mục, 6 mục chưa có mờ đi kèm chữ `Sắp có`.
2. **Phần thiết kế chưa có chỗ dựa (Task 7, 8, 9).** Đề xuất **bỏ ở 6a**: ô tìm nhanh, chuông thông báo, `Tất cả cụm rạp`, xem `Tuần`, `· 3D` của phòng, link `Xem`/`Sửa` ở Cần chú ý (6b, 6c gắn lại). `Xuất báo cáo` **làm bằng CSV** ngay trên trình duyệt. Không đồng ý ⇒ `Tất cả cụm rạp` thêm một task backend (`cinemaId` tùy chọn ở `reports/*`); `Tuần` cần thiết kế trước.
3. **Trùng giờ (Task 9, 10).** Backend không cho lưu hai suất chồng giờ, kể cả nháp. Đề xuất **giữ ràng buộc đó**: báo trùng ngay trong hộp tạo/sửa (suất nào, dọn xong lúc nào, nút `Dùng 22:00`), và khi chép lịch thì liệt kê suất bị bỏ. Lý do: không bao giờ có lịch hỏng trong DB. Khác ảnh: không có dải đỏ và nút `Dời sang` trên lịch. Không đồng ý ⇒ thêm migration đổi ràng buộc chỉ cho suất đang bán, kiểm trùng lúc mở bán, và vẽ dải đỏ (thêm khoảng 1 task mỗi repo).
4. **Bấm vào suất (Task 9, 10).** Nguồn: bấm suất nháp là chọn luôn, không có chỗ sửa/hủy. Đề xuất: **bấm = mở ngăn kéo chi tiết** (Sửa, Mở bán, Hủy suất có hỏi lại); **Shift/Ctrl + bấm = chọn**; đã chọn ít nhất một suất thì bấm thường cũng là chọn; thêm nút `Chọn tất cả suất nháp`. Lý do: khớp câu hướng dẫn "giữ Shift để chọn nhiều suất" ngay trên màn. Không đồng ý ⇒ giữ bấm = chọn, thêm nút sửa/hủy ở thanh chọn.
5. **Cách tính số ở Tổng quan (Task 1, 8).** Đề xuất: doanh thu theo **ngày trả tiền** (gồm vé mua hôm nay cho suất ngày khác), chỉ đơn đã trả và giữ được ghế; so với **cùng thứ tuần trước, tới cùng giờ**; lấp đầy = tổng ghế đã bán / tổng ghế bán được của các suất chiếu trong ngày, không tính suất hủy và ghế hỏng; đang mở bán = hôm nay + ngày mai. Cột Doanh thu trong bảng là của cả suất nên cộng lại **không bằng** thẻ Doanh thu hôm nay. Không đồng ý ⇒ sửa truy vấn ở Task 1.
6. **Refresh token (Task 2, thay đổi bảo mật).** Hiện token cũ chết ngay khi xoay; dùng lại chỉ bị từ chối, **không có** phát hiện lộ token. Đề xuất: token vừa xoay dùng lại được trong **20 giây** khi phiên đó còn sống; dùng lại muộn hơn thì **thu hồi cả phiên** (mọi token cùng lần đăng nhập). Đánh đổi: ai lấy được token cũ có 20 giây để dùng nó mà không bị phát hiện; bù lại dùng muộn sẽ đá cả hai ra, điều hiện chưa có. Trường hợp mất thêm: tắt "Ghi nhớ trên máy này" rồi nhân đôi tab, hai tab giữ hai bản token nên trong 15 phút cả hai phải đăng nhập lại (hiện chỉ một tab). Không đồng ý ⇒ (i) chỉ ân hạn, không thu hồi cả phiên; hoặc (ii) để nguyên, F5 hai lần vẫn mất phiên.
7. **Quầy gửi sẵn mã lượt giữ (Task 3, 4).** Đề xuất **làm**: trình duyệt sinh UUID, lưu trước khi gửi; mất phản hồi thì hỏi lại đúng mã đó. Chỉ nhân viên dùng được; mã của người khác ⇒ 403, không lộ ghế; khách online gửi mã thì bỏ qua. Không đồng ý ⇒ bỏ Task 3 và nửa đầu Task 4, ghế vẫn treo tối đa 10 phút.

Quyết định kỹ thuật đã tự chọn:
- Tổng quan hỏi lại `summary` + `revenue-7d` mỗi 15 giây thay cho `availability` (spec §5.6): thẻ số, cột hôm nay và thanh lấp đầy cùng một nguồn nên không lệch nhau. Lịch chiếu hỏi lại mỗi 60 giây.
- Không cho tạo suất có giờ bắt đầu đã qua; suất nháp đã quá giờ đóng bán không chọn để mở bán. Chỉ chặn ở FE.
- Suất thuộc ngày của giờ bắt đầu. Trục 08–24, tự nới về trước/sau khi có suất ngoài khoảng; chỗ trống sau 24:00 không bấm được.
- `trang-thai.trong.png` có 3 bước dẫn sang Trình vẽ, Phim, Bảng giá (chưa có màn) ⇒ 6a dùng `cb-empty-state` chữ ngắn không nút; 6b, 6c gắn lại 3 bước.
- Dưới 1200px `.ad-split` thành một cột; kiểm ở 1024, 1366, 1440. Không làm bố cục điện thoại (thiết kế không có).

## Global Constraints

- **Đã duyệt 22/12:** kế hoạch (cinema-be#27) và 7 câu trên.
- **Nhánh:**
  - `cinema-be` (Task 1–3, 1 PR): `cd ~/Workspace/cinema-booking/cinema-be && git fetch origin && git switch -c feat/buoc-6a-tong-quan-lich-chieu --no-track origin/main` (nhánh cinema-be đã tạo sẵn, chỉ cần `git switch`). File chưa theo dõi (`docs/design-handoff*`, `docs/experiments/raw/*`): để nguyên, chỉ `git add` đúng file.
  - `cinema-fe` (Task 4–11, 1 PR): cùng tên nhánh, cùng cách tạo. Dựng trên backend local chạy từ nhánh vá. PR FE ghi "Phụ thuộc DungTran1504/cinema-be#<số> (merge trước)".
- **Node 20.19.0:** shell mặc định là Node 16 ⇒ đầu mỗi lệnh `export PATH="$HOME/.nvm/versions/node/v20.19.0/bin:$PATH"`. Dùng `npx ng`. Java: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`.
- Git: commit tiếng Việt, kết thúc bằng `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, mô tả kết thúc bằng `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Xem CI một lần. **Không merge** khi người dùng chưa nói "duyệt"/"merge".
- Comment code tiếng Việt, ít, ngắn. TDD: test đỏ đúng lý do trước, rồi mới viết. **Không thêm thư viện.** Test tiền viết `'190.000\u00a0₫'`. Page spec chỉ giả `Date` (`vi.useFakeTimers({ toFake: ['Date'] })`).
- Kiểm FE trước mỗi commit: `~/Workspace/cinema-booking/tools/check-fe.sh` (lint, test mọi project, build dev; khoảng 1 phút) ⇒ `KIỂM ĐỦ: XANH`. Subagent đọc thêm `tools/quy-tac-agent-fe.md` (chỗ ghi "bước 5" hiểu là 6a).
- Màu, chữ, khoảng cách: chỉ token `var(--…)`. `admin.css` đã khai toàn cục; style viết thẳng trong `.dc.html` chuyển vào CSS của trang. Giữ DOM, class `ad-*`, `cb-*` và chữ của nguồn, trừ chỗ kế hoạch ghi khác. **Không đặt `data-theme` trên `.ad`** (đặt lại thì `--brand` bị khai lại, che màu rạp).
- **Route:** trong khung `/tong-quan`, `/lich-chieu` (`?ngay=YYYY-MM-DD`, sai dạng ⇒ hôm nay), vai trò `TENANT_OWNER, CINEMA_MANAGER`. `/quay`, `/soat-ve`, `/dang-nhap` ngoài khung, như cũ.
- **Giờ:** mọi "hôm nay", "đã qua" tính theo giờ VN và `ServerClock` (`Date.now() + clock.offsetMs`), không theo múi giờ máy. `npm run test:tz` phải xanh.
- **Hằng số:** ân hạn refresh 20 s; `CLEANUP_MIN = 15`; Tổng quan 15 s/lần, Lịch chiếu 60 s/lần, tab ẩn thì dừng; 3 lần hỏi lỗi liên tiếp hoặc `navigator.onLine === false` ⇒ coi là mất mạng; `POST /open` quá 60 s, các lời gọi ghi khác quá 15 s ⇒ `NETWORK`; giờ gợi ý làm tròn lên 15 phút, bấm chỗ trống làm tròn 5 phút; `hourWidth` 60.
- **Chép đúng từng ký tự:**
  - Khung (`d4-Nav`, `d4-Top`): `Quản trị rạp`, `Tổng quan`, `Lịch chiếu`, nhãn nhóm `Tại rạp`, `Bán tại quầy`, `Soát vé`; chân `Bạn đang dùng vai trò <b>Chủ rạp</b>.`; `Cụm rạp`; ngày `T7 · 12/12/2026`; quầy và soát vé `Về trang quản trị`.
  - Tổng quan (`d4-Overview`): `Xuất báo cáo`, `Doanh thu hôm nay`, `Vé đã bán`, `Tỉ lệ lấp đầy trung bình`, `Suất đang mở bán`, `so với T7 tuần trước`, `${n} suất đã chiếu và đang bán`, `${a} hôm nay · ${b} ngày mai`, `Doanh thu 7 ngày`, `Cần chú ý`, `${n} việc`, `${n} đơn không giữ được ghế`, `Đã hoàn tự động ${tiền} cho khách · ${mã}`, `${n} suất ngày mai còn ở Nháp`, `Khách chưa thấy các suất này trên trang bán vé`, `Mở bán`, `Phòng 3 có 2 ghế hỏng`, `F1 và H18 đang khóa, không bán`, `Suất chiếu hôm nay`, `Mở lịch chiếu`, cột `Giờ`, `Phim`, `Phòng`, `Định dạng`, `Lấp đầy`, `Trạng thái`, `Doanh thu`, `Hết vé`.
  - Lịch (`d4-Schedule`): `Mỗi hàng là một phòng. Bấm vào chỗ trống để tạo suất, giữ Shift để chọn nhiều suất.`, `Sao chép từ ngày trước`, `Tạo suất`, `Ngày trước`, `Ngày sau`, `Hôm nay`, `Nháp`, `Đang bán`, `Đã đóng`, `Phần nhạt cuối khối = 15 phút dọn phòng`, `Đã chọn ${n} suất nháp`, `Bỏ chọn`, `Mở bán ${n} suất`, `Đã mở bán ${n} suất. Khách thấy các suất này ngay trên trang bán vé.`
  - Tạo suất: `Tạo suất chiếu`, `Phim`, `Phòng`, `Giờ bắt đầu`, `Trùng suất ${giờ} ${phim}, dọn phòng đến ${giờ}`, `Kết thúc ${giờ} · dọn phòng đến ${giờ}.`, `Dùng ${giờ}`, `Định dạng`, `Âm thanh`, `Phụ đề`, `Lồng tiếng`, `Giá vé`, `Lấy từ Bảng giá ${cụm}, sửa riêng cho suất này được.`, `Thường`, `VIP`, `Đôi`, `Lưu nháp`, `Lưu và mở bán`.
  - Trạng thái (`d5-State`): `Mất kết nối mạng.` + `Số liệu bên dưới là bản lúc ${giờ} và chưa tự cập nhật. Thao tác lưu tạm khóa cho đến khi có mạng.` + `Thử lại`; `Không tải được dữ liệu`; `Bạn không có quyền xem trang này`, `Về Tổng quan`; `Đang kết nối lại… thanh lấp đầy có thể chưa mới nhất`.
  - Tự đặt: `Tuần trước chưa có doanh thu`; `Không có việc nào cần xử lý`; `Hôm nay chưa có suất nào mở bán`; `Đang hoàn ${tiền} cho khách`; rạp chưa có cụm `Rạp chưa có cụm nào` / `Thêm cụm rạp và phòng chiếu trước khi xếp lịch.`; cụm chưa có phòng `Cụm này chưa có phòng chiếu`; `Chọn tất cả suất nháp (${n})`; `Đã chép ${a} suất từ ${ngày}.` + `Bỏ ${b} suất vì trùng giờ: ${giờ} ${phòng}, …`; `Chưa mở bán được ${n} suất: ${giờ} ${phim} (${lý do}), …`; lý do `chưa đặt giá ghế`, `hệ thống đặt vé chưa nhận, thử lại sau`, `suất đã hủy`, `suất không còn`, `không có quyền ở cụm này`, `lỗi ${mã}`; `Chưa rõ đã chép xong chưa. Bạn xem lịch bên dưới trước khi chép lại nhé.`; `Giờ này đã qua`; `Bạn nhập giờ dạng 21:45 nhé`; `Đã lưu nháp nhưng chưa mở bán được: ${lý do}`; `Sửa suất`, `Hủy suất`, `Hủy suất ${giờ} ${phim}?` / `Suất đã hủy không mở lại được.`
- **Docker — lúc chạy cần hỏi:** Testcontainers (Task 1–3) và Compose cần Docker. `docker info` lỗi ⇒ hỏi người dùng có cho mở Docker Desktop không. **Ổ còn dưới 8 GB (`df -k /`) ⇒ dừng, hỏi.** Không xoá container, image, cache; không đụng container công việc (mongo, mysql, rabbitmq, redis). Bật lại backend: `docker compose --profile apps start`. Cuối kế hoạch: `docker compose --profile apps stop` (không `down`).
- **Mật khẩu, token:** đọc từ `cinema-fe/scripts/seed-dev.example.env`; không in ra chat, log, ảnh, mô tả PR. Sai mật khẩu 5 lần/15 phút bị khóa: đừng thử bừa. Tài khoản mẫu: `chu-rap@`, `quan-ly@`, `thu-ngan@`, `soat-ve@` + `may-xanh.example.com` / `hai-dang.example.com`.
- **Dữ liệu:** `npm run seed:dev` tạo suất 7 ngày **và mở bán mọi suất nháp trong 7 ngày đó** ⇒ chạy seed trước, tạo suất nháp thử sau, không chạy lại giữa chừng. Suất mẫu lấp gần kín 09:00–22:30; cần chỗ trống thì hủy một suất chưa bán, hoặc dùng ngày thứ 8 trở đi. Mây Xanh Thủ Đức không có suất thứ Hai (kiểm lịch trống: 28/12).
- **Kiểm trình duyệt:** MCP playwright không dùng được. Viết script Node trong scratchpad, `require('/Users/dungtran/.npm/_npx/9833c18b2d85bc59/node_modules/playwright-core')`, `chromium.launchPersistentContext(<thư mục tạm>, { channel: 'chrome', headless: true, viewport })`. Ảnh lưu `/Users/dungtran/Workspace/cdp-frontend/.playwright-mcp/6a-tN-*.png` (**không xoá thư mục đó**). App `http://localhost:4201` (`npm run start:admin`); xong thì tắt đúng tiến trình mình bật.
- Không để ngữ cảnh bị nén: sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md` mục 5. Gần 85% ngữ cảnh thì dừng và báo người dùng.

## Review Focus

1. **Bấm Lưu hoặc Mở bán mà mất phản hồi:** server có thể đã làm rồi. Không tạo hai suất, không báo "trùng giờ" với chính suất vừa tạo, không báo lỗi cho suất đã mở. Pin ở Task 9 (`'mở bán mất phản hồi: tải lại, chỉ giữ chọn suất còn nháp'`, `'chép mất phản hồi: tải lại lịch, không gửi lại'`), Task 10 (`'mất phản hồi khi lưu mà suất đã có thì coi là đã lưu'`).
2. **Suất qua nửa đêm và suất 00:15:** suất 22:30 dài 128 phút dọn xong 00:53 hôm sau; tạo suất 00:15 ngày hôm sau cùng phòng phải báo trùng dù suất kia nằm ở ngày khác; khối suất không bị cắt ở 24:00. Pin ở Task 6 (`'trục nới sau 24 giờ'`), Task 9 (`'trùng với suất tối hôm trước'`).
3. **Đổi ngày hoặc cụm liên tục khi mạng chậm:** phản hồi của ngày cũ về sau không đè ngày đang xem; suất đã chọn ở ngày cũ không bị mở bán nhầm. Pin ở Task 7 (`'phản hồi của khóa cũ bị bỏ'`), Task 9 (`'đổi ngày thì bỏ chọn'`).
4. **Hai người cùng xếp lịch:** lịch trên màn đã cũ, FE không thấy trùng nhưng server trả 409; hoặc suất đang sửa vừa được người khác mở bán. Báo đúng suất vướng, giữ nguyên form đã điền. Pin ở Task 2 (`updateDoesNotOverwriteShowtimeOpenedMeanwhile`, `openUsesShowtimeEditedMeanwhile`), Task 10 (`'409 thì tải lại lịch và chỉ ra suất vướng'`).
5. **Rạp mới, số bằng 0:** chưa có cụm, phòng, phim, giá; tuần trước không có doanh thu; hôm nay không có suất. Không `NaN%`, không `Infinity`, không trang trắng. Pin ở Task 5 (`'mọi cột bằng 0'`), Task 8 (`'tuần trước bằng 0 thì không hiện phần trăm'`, `'rạp chưa có cụm'`), Task 10 (`'giá 0 thì chưa cho mở bán'`).

---

### Task 1: cinema-be — báo cáo Tổng quan đủ số — *câu 5*

**Files:**
- Modify `booking-service/src/main/java/com/cinema/booking/admin/ReportController.java`
- Create `booking-service/src/main/resources/db/migration/V5__report_indexes.sql`
- Test `booking-service/src/test/java/com/cinema/booking/AdminReportApiTest.java`

**Interfaces:**
- `ShowtimeFill` thêm cuối: `String salesStatus` (`ON_SALE` | `CLOSED`; `CLOSED` khi `sales_status` khác `ON_SALE` hoặc đã tới `sales_close_at`), `String format`, `String language`, `String ageRating` (ba trường này null ở suất cũ), `long revenue` (tổng `amount` đơn `PAID` của suất, mọi ngày). Danh sách bỏ suất `CANCELLED`. Doanh thu suất tính bằng truy vấn con, không join thẳng `orders` vào `seat_inventory` (nhân dòng).
- `Summary(long revenue, long ticketsOnline, long ticketsCounter, List<ShowtimeFill> showtimes, PreviousWeek previous, long onSale, long onSaleNextDay, NoSeatOrders noSeat, Instant asOf)`. Tên trường cũ giữ nguyên (`scripts/smoke.sh:92` đang gọi).
- `PreviousWeek(LocalDate date, long revenue, long soldSeats, long totalSeats)`: `date - 7`, tính tới mốc `min(now, hết ngày date) - 7 ngày`. `soldSeats` = vé khác `VOID` của các suất chiếu ngày đó có `paid_at` trước mốc; `totalSeats` = ghế khác `BLOCKED` của các suất đó; bỏ suất `CANCELLED`.
- `onSale`, `onSaleNextDay`: suất `ON_SALE`, `sales_close_at > now`, chiếu ngày `date` / `date + 1`.
- `NoSeatOrders(long orders, long pending, long amount, long pendingAmount, String latestCode)`: đơn `REFUNDED` của cụm có `updated_at` trong ngày, cộng mọi đơn còn `PAID_NO_SEAT` tới hết ngày đó (hoàn tiền kẹt qua đêm vẫn phải thấy); `pending`, `pendingAmount` = phần còn `PAID_NO_SEAT`; `latestCode` ưu tiên đơn chưa hoàn, null khi không có. (Sửa sau review 23/12.) (Đơn này không có `paid_at`; ở v1 `REFUNDED` chỉ sinh từ `PAID_NO_SEAT`.)
- `DayRevenue(LocalDate date, long revenue, long online, long counter)`; `revenue = online + counter`.
- `V5`: `orders (cinema_id, paid_at) where status = 'PAID'`, `orders (showtime_id)`, `orders (cinema_id, updated_at) where status in ('PAID_NO_SEAT', 'REFUNDED')`, `showtime_state (cinema_id, starts_at)`.

- [ ] **Step 1:** Kiểm Docker + ổ theo Global Constraints. Tạo nhánh `cinema-be`.
- [ ] **Step 2: Test đỏ** (`clock.setInstant(...)` đầu test; ghép hai suất vào một cụm bằng `OwnerSql.update("update showtime_state set cinema_id = ? where showtime_id = ?", …)` **trước** khi đặt đơn):
  - `summaryShowsStatusFormatAndRevenuePerShowtime`: 12/12/2030 17:00 VN; suất A 17:30, B 20:00, 6 ghế mỗi suất; A bán ghế 1, 2 online, B bán ghế 3 ở quầy; `clock` tới 18:00 ⇒ A `salesStatus = "CLOSED"`, `revenue = 170000`; B `"ON_SALE"`, `75000`; cả hai có `format`, `ageRating` khác null; `onSale = 1`.
  - `summarySkipsCancelledShowtimes`: đặt B `sales_status = 'CANCELLED'` ⇒ `showtimes` còn 1, `onSale` không tính B.
  - `summaryComparesSameWeekdayUpToSameTime`: suất chiếu 12/12 6 ghế; đơn 2 ghế `paid_at = 2030-12-12T11:00:00Z`, đơn 1 ghế `2030-12-12T13:00:00Z` (sửa bằng `OwnerSql`); `clock` = `2030-12-19T12:00:00Z`, `date=2030-12-19` ⇒ `previous.date = "2030-12-12"`, `revenue = 170000`, `soldSeats = 2`, `totalSeats = 6`.
  - `summaryCountsNoSeatOrders`: đơn 170.000 đổi bằng `OwnerSql` sang `REFUNDED`, `updated_at` trong ngày ⇒ `orders 1, pending 0, amount 170000`, `latestCode` = mã đơn; đổi `PAID_NO_SEAT` ⇒ `pending 1`; `REFUNDED` từ hôm trước ⇒ `orders 0`, `latestCode` null; `PAID_NO_SEAT` từ hôm trước ⇒ vẫn `pending 1`.
  - `revenue7dSplitsChannels`: online 170.000 + quầy 75.000 hôm nay ⇒ phần tử cuối `online 170000, counter 75000, revenue 245000`; ngày trống là 0/0/0; đủ 7 phần tử.
  - `reportsForbiddenOutsideScope`: `CINEMA_MANAGER` của cụm khác và `CASHIER` gọi `summary`, `revenue-7d` ⇒ 403 `FORBIDDEN`.
- [ ] **Step 3:** `./mvnw -q -pl booking-service -am test -Dtest='AdminReportApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL (thiếu trường, suất hủy còn trong danh sách). `reportsForbiddenOutsideScope` xanh ngay: hành vi có sẵn, chưa có test.
- [ ] **Step 4:** Viết theo Interfaces.
- [ ] **Step 5:** Lệnh Step 3 ⇒ PASS; `./mvnw -q -pl booking-service -am test` ⇒ xanh.
- [ ] **Step 6:** Commit `Báo cáo: trạng thái và doanh thu từng suất, so cùng thứ tuần trước, doanh thu 7 ngày tách kênh, đơn không giữ được ghế`.

### Task 2: cinema-be — refresh token ân hạn 20 giây, thu hồi cả phiên khi dùng lại muộn; sửa suất và mở bán cùng lúc không lệch nhau — *câu 6*

**Files:**
- Modify `core-api/src/main/java/com/cinema/core/auth/AuthService.java`, `showtime/ShowtimeService.java`
- Create `core-api/src/main/resources/db/migration/V7__refresh_token_family.sql`
- Test `core-api/src/test/java/com/cinema/core/AuthApiTest.java`, `ShowtimeApiTest.java`, `support/RecordingBookingSync.java`

**Interfaces:**
- `V7`: `alter table refresh_token add column family_id uuid not null default gen_random_uuid(), add column rotated_at timestamptz;` + index `(family_id)`. Giữ `default` để bản core-api cũ còn chạy lúc cập nhật cuốn chiếu vẫn chèn được.
- `AuthService.REFRESH_GRACE = Duration.ofSeconds(20)`. `login` mở họ mới; `refresh` cấp token cùng họ. Chữ ký `login/refresh/logout/revokeAllOf` không đổi.
- `refresh(token)`: đọc `user_id` theo hash ⇒ khóa dòng `user_account` (`for no key update`) ⇒ **đọc lại** token rồi xét:

| Token | Kết quả |
|---|---|
| không có, hết hạn, hoặc tài khoản khóa | 401 `REFRESH_INVALID` |
| còn sống | đặt `revoked_at = rotated_at = now`, cấp token mới cùng họ |
| đã xoay ≤ 20 giây, họ còn token sống | cấp thêm token cùng họ, **không** thu hồi token anh em |
| đã xoay ≤ 20 giây, họ hết token sống (đã đăng xuất) | 401 |
| đã xoay > 20 giây | thu hồi cả họ, ghi log cảnh báo (id người dùng + `family_id`, không ghi token), 401 |
| thu hồi không do xoay (`rotated_at` null) | 401 |

- `logout(token)`: khóa cùng kiểu, thu hồi cả họ, kể cả khi token gửi lên đã xoay. `revokeAllOf(userId)` khóa cùng kiểu trước khi cập nhật. Khóa theo người để đăng xuất và làm mới chạy cùng lúc không sót một token sống.
- `refresh` ném lỗi **sau khi** đã thu hồi họ ⇒ `@Transactional(noRollbackFor = ApiException.class)`, không thì thu hồi bị rollback.
- `ShowtimeService.update`: thêm `and status = 'DRAFT'` vào `where`; 0 dòng ⇒ 409 `SHOWTIME_NOT_DRAFT` (chữ cũ `Chỉ sửa được suất nháp`).
- `ShowtimeService.openOne`: khóa dòng (`select … for update`) **trước**, rồi mới `find(id)`. Hiện đọc trước khóa sau: ai đó dời giờ, đổi phòng hoặc sửa giá đúng lúc đó thì trang khách bán theo dữ liệu cũ, trong khi lịch hiện dữ liệu mới. Suất không có hoặc của rạp khác vẫn trả `NOT_FOUND`.
- `RecordingBookingSync.beforeOpen(Runnable)`: chạy một lần ở đầu `openInventory`; `reset()` xoá.

- [ ] **Step 1: Test đỏ** (giả thời gian trôi bằng `OwnerSql.update("update core.refresh_token set rotated_at = rotated_at - interval '21 seconds' where rotated_at is not null and user_id = ?", …)`):
  - `AuthApiTest.refreshAgainWithinGraceGivesAnotherToken`: refresh bằng A hai lần ⇒ đều 200, B ≠ C; refresh bằng B và C đều 200.
  - `AuthApiTest.reuseAfterGraceRevokesWholeSession` (thay `refreshRotatesAndOldTokenRejected`): A→B, lùi 21 giây, refresh A ⇒ 401 `REFRESH_INVALID`; refresh B ⇒ 401; phiên đăng nhập thứ hai của cùng người ⇒ vẫn 200.
  - `AuthApiTest.logoutWithinGraceKillsSession`: A→B, logout B, refresh A ngay ⇒ 401. Thêm: A→B, logout **A** ⇒ refresh B 401.
  - `AuthApiTest.graceDoesNotReviveLockedStaff`: nhân viên A→B, chủ rạp `PATCH active=false` ⇒ refresh A ngay ⇒ 401.
  - `AuthApiTest.concurrentRefreshBothSucceed`: 2 luồng cùng A ⇒ cả hai 200.
  - `ShowtimeApiTest.updateDoesNotOverwriteShowtimeOpenedMeanwhile`: `beforeOpen` khởi động luồng gửi `PUT` dời sang 20:00 rồi chờ tới khi luồng đó kẹt khóa (`pg_stat_activity.wait_event_type = 'Lock'`, tối đa 5 giây; không dùng thời gian chờ cố định); gọi `open` ⇒ `ok`; `PUT` ⇒ 409 `SHOWTIME_NOT_DRAFT`; `startsAt` vẫn 19:30.
  - `ShowtimeApiTest.openUsesShowtimeEditedMeanwhile`: một kết nối của owner mở giao dịch, đổi `starts_at`, `ends_at`, `sales_close_at` sang 20:00 mà chưa commit; luồng khác gọi `open`; chờ luồng đó kẹt khóa rồi commit ⇒ `ok`, `startsAt` trong `InventoryPayload` mà `RecordingBookingSync` ghi lại là 20:00.
- [ ] **Step 2:** `./mvnw -q -pl core-api -am test -Dtest='AuthApiTest,ShowtimeApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL (refresh lần hai 401; B vẫn dùng được sau khi A bị dùng lại; `PUT` trả 200; payload mở bán còn 19:30).
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `./mvnw -q -pl core-api -am test` ⇒ xanh.
- [ ] **Step 5:** Commit `Phiên nhân viên: token vừa xoay dùng lại được trong 20 giây, dùng muộn thì thu hồi cả phiên; sửa suất và mở bán cùng lúc không lệch nhau`.

### Task 3: cinema-be — quầy tạo lượt giữ bằng mã gửi sẵn; Compose, curl, PR — *câu 7*

**Files:**
- Modify `booking-service/src/main/java/com/cinema/booking/hold/{HoldController,HoldService}.java`
- Test `booking-service/src/test/java/com/cinema/booking/HoldApiTest.java`

**Interfaces:**
- `CreateHoldRequest(UUID showtimeId, List<UUID> seatIds, UUID holdId)`; `HoldService.create(UUID showtimeId, List<UUID> seatIds, HoldOwner owner, UUID clientHoldId)`. Controller chỉ truyền `holdId` khi chủ là `Counter`; online luôn truyền null (bỏ qua im lặng).
- `clientHoldId` null ⇒ luồng cũ, không đổi thứ tự truy vấn (đường nóng của khách online).
- Có `clientHoldId` ⇒ khóa suất **trước**, bỏ `rejectTaken` (ghế của chính lượt giữ này sẽ bị coi là đã mất), rồi:
  - đã có, đúng chủ, cùng suất, `ACTIVE` còn hạn ⇒ 201, trả nguyên lượt giữ đang có (ghế và hạn cũ, kể cả khi `seatIds` gửi lên khác);
  - đúng chủ, đã nhả/hết hạn/thành đơn ⇒ 410 `HOLD_EXPIRED`;
  - của người khác ⇒ 403 `HOLD_FORBIDDEN` (qua `verified`), thân lỗi không có ghế;
  - đúng chủ nhưng suất khác ⇒ 409 `HOLD_ID_TAKEN` `Mã lượt giữ đã dùng cho suất khác`;
  - chưa có ⇒ `insert … on conflict (id) do nothing`; 0 dòng (mã thuộc rạp khác, RLS che) ⇒ 409 `HOLD_ID_TAKEN`, không phải 500.

- [ ] **Step 1: Test đỏ.** Thêm helper `holdWithId(t, cashier, st, holdId, seats…)`:
  - `clientHoldIdIsIdempotent`: gửi `holdId = X` hai lần, `clock` tiến 1 phút ở giữa ⇒ đều 201, cùng `holdId = X`, cùng `expiresAt`; `select count(*) from hold where showtime_id = ?` là 1; lần ba gửi ghế khác ⇒ `seatIds` vẫn như lần đầu.
  - `clientHoldIdOfAnotherCashierIsForbidden`: thu ngân 2 gửi X ⇒ 403 `HOLD_FORBIDDEN`, thân không chứa id ghế; ghế họ xin vẫn `AVAILABLE`.
  - `clientHoldIdOfOtherTenantIsConflict` và `clientHoldIdOnOtherShowtimeIsConflict` ⇒ 409 `HOLD_ID_TAKEN`; ghế xin vẫn `AVAILABLE`.
  - `releasedClientHoldIdIsGone`: nhả X rồi gửi lại X ⇒ 410; ghế vẫn `AVAILABLE`.
  - `rejectedCreateLeavesIdUsable`: X với ghế đã bán ⇒ 409 `SEAT_UNAVAILABLE`; X với ghế trống ⇒ 201.
  - `concurrentSameClientHoldId`: 2 luồng ⇒ cả hai 201, một dòng `hold`.
  - `onlineClientHoldIdIsIgnored`: khách gửi X ⇒ 201, `holdId` khác X.
- [ ] **Step 2:** `./mvnw -q -pl booking-service -am test -Dtest='HoldApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `./mvnw -q test` (cả repo) ⇒ xanh.
- [ ] **Step 5:** `./mvnw -q -DskipTests package jib:dockerBuild && docker compose --profile apps up -d`; chờ readiness 18081–18083 `UP`; `npm run seed:dev` (cinema-fe). `curl` (token không in ra): `summary` của Mây Xanh Quận 1 có `previous`, `onSale`, `noSeat`, `asOf`, suất có `salesStatus`; `revenue-7d` có `online`, `counter`; refresh một token hai lần ⇒ 200, 200; tạo lượt giữ hai lần cùng `holdId` ⇒ 201, 201 rồi nhả. `scripts/smoke.sh` ⇒ xanh.
- [ ] **Step 6:** Commit `Giữ ghế ở quầy: nhận mã lượt giữ gửi sẵn, gọi lại trả đúng lượt giữ cũ`. Push, mở PR `Bước 6a: số liệu Tổng quan, phiên ân hạn 20 giây, giữ ghế quầy gọi lại được`; mô tả nêu rõ đánh đổi bảo mật của câu 6 và bảng "thiếu nhỏ". Xem CI một lần. Không merge.

### Task 4: cinema-admin — quầy giữ ghế không treo khi mất phản hồi, F5 hai lần không mất phiên — *câu 6, 7*

**Files:**
- Modify `projects/api-client/src/lib/counter.api.ts`, `staff.spec.ts`; `projects/cinema-admin/src/app/pages/pos/counter-cart.ts` + spec; `projects/cinema-admin/src/app/core/session.store.ts` + spec

**Interfaces:**
- Consumes: Task 2, 3.
- `CounterApi.createHold(showtimeId: string, seatIds: string[], holdId: string): Observable<HoldResult>` (thân gửi thêm `holdId`).
- `CounterCart` (không đổi API công khai): trước lời gọi tạo, đặt `s.holdId = crypto.randomUUID()` và lưu `cb-pos-hold` **trước khi gửi**. Lượt giữ "đã có thật" khi `s.expiresAt() !== undefined`; chưa có thật thì gọi `createHold` với đúng mã đó, có thật thì `addSeats`.
  - Lỗi không rõ kết quả (mất mạng, 5xx) khi tạo ⇒ hỏi `getHold` đúng một lần: `ACTIVE` ⇒ nhận ghế vào giỏ, không báo lỗi; 404 khi chưa có thật ⇒ gửi lại với **cùng mã**; hỏi cũng lỗi ⇒ báo mất mạng, giữ mã và bản lưu để lần bấm sau hoặc F5 hỏi lại.
  - Server từ chối (4xx) ⇒ bỏ mã và bản lưu; lần sau sinh mã mới.
  - 404 khi lượt giữ đã có thật vẫn là hết giờ, như cũ.
- `SessionStore.rotate`: nhận token mới mà storage đã đổi ⇒ chỉ gọi `logout` cho token vừa nhận khi phiên của tab này đã đổi (`stale()`) hoặc storage trống. Storage có token khác do tab kia vừa xoay thì **không** thu hồi: backend giờ thu hồi cả phiên, làm vậy là giết luôn token tab kia vừa lưu.

- [ ] **Step 1:** Tạo nhánh `cinema-fe`. **Test đỏ:**
  - `counter-cart.spec.ts`: `'tạo lượt giữ mất phản hồi mà server đã giữ: ghế vào giỏ, không báo lỗi'` (POST lỗi mạng ⇒ GET cùng `holdId` trả `ACTIVE` 2 ghế ⇒ `mine` 2 ghế, 0 toast, một POST); `'server chưa nhận: gửi lại cùng mã'` (GET 404 ⇒ POST thứ hai cùng `holdId`); `'mã lưu trước khi gửi'` (đọc `cb-pos-hold` lúc POST chưa về); `'bị từ chối thì lần sau dùng mã mới'` (409 `SEAT_UNAVAILABLE`); `'rời suất khi chưa rõ kết quả vẫn nhả đúng mã'` (DELETE `/holds/<mã>`). Sửa `'mất mạng khi giữ ghế thì trả ghế về trống'`: thêm GET cũng lỗi, một toast, bản lưu còn.
  - `session.store.spec.ts`: `'tab kia vừa xoay thì không thu hồi token của nó'` (không có `navigator.locks`; trong lúc chờ, storage đổi A→B; phản hồi C ⇒ không gọi `/auth/logout`, làm mới tiếp bằng B, `state = 'in'`). Hai test cũ `'tab khác đăng xuất trong lúc đang làm mới…'`, `'đăng nhập lại trong lúc lần làm mới cũ còn chạy'` giữ nguyên và phải xanh.
  - `staff.spec.ts`: `createHold` gửi `{ showtimeId, seatIds, holdId }`.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false; npx ng test api-client --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** (thu ngân, 1366×768): route chặn `POST /holds` bằng `route.fetch()` rồi `route.abort()` ⇒ ghế vẫn vào giỏ, đồng hồ chạy; tải lại trang ⇒ ghế còn. Chặn `auth/refresh` cùng kiểu một lần lúc tải trang, tải lại ngay ⇒ vẫn ở `/quay`, không ra Đăng nhập. Bấm tải lại 3 lần liền ⇒ vẫn đăng nhập. Nhả lượt giữ.
- [ ] **Step 6:** `check-fe.sh`. Commit `Quầy: mất phản hồi khi giữ ghế thì hỏi lại đúng lượt giữ; phiên: không thu hồi nhầm token của tab khác`.

### Task 5: ui — StatCard, BarChart, DataTable

**Files:**
- Create `projects/ui/src/lib/data/{stat-card,bar-chart,data-table}.ts` + spec từng file; Modify `projects/ui/src/lib/format/format.ts` + spec, `projects/ui/src/public-api.ts`
- Create `projects/booking-web/src/app/ds/ds-admin.ts`; Modify `ds.page.{ts,html,spec.ts}`

**Interfaces:**
- `format.ts`: `formatCompactVND(n: number): string` (như `admin.jsx`); `formatLongDate(date: Date): string` ⇒ `Thứ Bảy, 12/12/2026`, `Chủ Nhật, 13/12/2026`, giờ VN.
- `StatCardComponent` (`cb-stat-card`): `label: string`, `icon: IconName`, `value: string`, `delta?: { value: string; direction: 'up' | 'down' }`, `hint?: string`, `parts?: { label: string; value: string; series?: 'online' | 'counter' }[]`.
- `BarChartComponent` (`cb-bar-chart`): `data: BarDatum[]` (`{ label: string; online: number; counter: number }`), `title?: string`, `height = 220`. DOM, tỉ lệ, bước trục, chú giải khi rê/focus và `aria-label` như `admin.jsx`.
- `DataTableComponent<T>` (`cb-data-table`): `columns: TableColumn[]` (`{ key: string; header: string; align?: 'right'; mono?: boolean; muted?: boolean; width?: string }`), `rows: T[]`, `rowKey: (row: T) => string`, `loading = false`, `caption: string`; ô vẽ bằng `<ng-template cbCell="key" let-row>`, không có mẫu thì in `row[key]`; `[cbEmpty]` hiện khi hết tải mà không có dòng. Phân trang, thanh lọc, chọn dòng để 6c.

- [ ] **Step 1: Test đỏ.**
  - `format.spec.ts`: `formatCompactVND` với `40_000_000, 1_250_000_000, 500_000, 0` ⇒ `40 tr`, `1,3 tỷ`, `500 N`, `0`; `formatLongDate(new Date('2026-12-12T17:30:00Z'))` ⇒ `Chủ Nhật, 13/12/2026`.
  - `stat-card.spec.ts`: delta giảm có class `cb-stat__delta--down` và icon `trending-down`; không `delta`, không `hint` ⇒ không có dòng phụ; `parts` có `cb-key--online`.
  - `bar-chart.spec.ts`: 7 cột 48.650.000 lớn nhất ⇒ vạch trục cuối `60 tr`; `aria-label` có `CN 6/12 0\u00a0₫`; focus cột ⇒ chú giải có `Online …`, `Tại quầy …`; `'mọi cột bằng 0'` ⇒ không `NaN` trong DOM, vẫn đủ 7 nhãn.
  - `data-table.spec.ts`: `loading` ⇒ 5 dòng khung xương; ô theo mẫu; `caption` có class `cb-sr`; rỗng ⇒ hiện `[cbEmpty]`.
- [ ] **Step 2:** `npx ng test ui --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. `/_ds` thêm nhóm Quản trị (nền sáng) với dữ liệu của `d4-Overview`.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** `/_ds` (`npm run start:booking`): so thẻ và biểu đồ với `tong-quan.png`; Tab qua 7 cột thấy chú giải; tương phản chữ trục và cột ≥ 3:1, chữ ≥ 4,5:1.
- [ ] **Step 6:** `check-fe.sh`. Commit `ui: thẻ số liệu, biểu đồ cột, bảng dữ liệu`.

### Task 6: ui — ScheduleTimeline

**Files:**
- Create `projects/ui/src/lib/schedule/schedule-timeline.ts` + spec; Modify `projects/ui/src/public-api.ts`, `projects/booking-web/src/app/ds/ds-admin.ts`

**Interfaces:**
- `interface TimelineRoom { id: string; name: string; sub?: string }`
- `interface TimelineShow { id: string; roomId: string; title: string; start: number; duration: number; color: number; status: 'draft' | 'on_sale' | 'closed' | 'cancelled'; format: string }` — `start` là phút từ 00:00 của ngày đang xem (được ≥ 1440), `duration` là phút phim, không gồm dọn; `color` 1–6.
- `timelineAxis(shows: TimelineShow[], cleanup?: number): { startHour: number; endHour: number }` — mặc định 8–24, nới tới giờ chẵn bao hết mọi suất kể cả phần dọn.
- `ScheduleTimelineComponent` (`cb-schedule-timeline`): input `rooms`, `shows`, `hourWidth = 60`, `cleanup = 15`, `now?: number` (phút), `selected: ReadonlySet<string>`, `disabled = false` (không phát `createAt`); output `pick: { id: string; multi: boolean }`, `createAt: { roomId: string; start: number }`. Trục tự tính bằng `timelineAxis`. DOM và class `cb-tl*` như `admin.jsx`, trừ:
  - bỏ phần tô trùng giờ (`cb-tl__overlap`, `--conflict`): dữ liệu không thể trùng (câu 3);
  - suất hủy vẽ trước (nằm dưới); bị suất còn hiệu lực cùng phòng đè giờ thì không vẽ;
  - nhãn giờ sau 24 là `00:00`, `01:00`; chỗ trống sau 24:00 không phát `createAt`;
  - `aria-label` thêm phòng: `${phim}, ${phòng}, ${giờ} đến ${giờ}, ${trạng thái}`; suất nháp có `aria-pressed`, suất khác thì không.

- [ ] **Step 1: Test đỏ.** `'trục mặc định 8–24'`; `'trục nới sau 24 giờ'` (22:30 + 128 + 15 phút ⇒ `endHour 25`; suất 00:15 ⇒ `startHour 0`); `'khối đặt đúng chỗ'` (20:00, 98 phút ⇒ `left 720px`, rộng `98px`, dọn `15px`); `'bấm chỗ trống làm tròn 5 phút'` (x = 823 ⇒ `start 1305`, 21:45); `'bấm lên suất không tạo suất mới'`; `'Shift, Ctrl, ⌘ phát multi'`; `'suất hủy bị đè thì không vẽ, không bị đè thì vẽ gạch ngang'`; `'khóa thì không phát createAt'`; `'nhãn đọc màn hình'`.
- [ ] **Step 2:** `npx ng test ui --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. `/_ds` thêm lịch 5 phòng theo `d4-Schedule` (bỏ cặp suất trùng).
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** `/_ds`: so khối, sọc dọn phòng, cột phòng dính trái với `lich-chieu.png`; Tab tới từng suất thấy viền focus; cuộn ngang nằm trong khung lịch, trang không tràn.
- [ ] **Step 6:** `check-fe.sh`. Commit `ui: dòng thời gian lịch chiếu theo phòng`.

### Task 7: cinema-admin — khung quản trị, route, trạng thái chung — *câu 1, 2*

**Files:**
- Create `projects/cinema-admin/src/app/shell/{nav.ts,admin-shell.ts,admin-shell.html,admin-shell.css,admin-shell.spec.ts}`, `shared/{live-data.ts,live-data.spec.ts,stale-banner.ts,stale-banner.spec.ts}`
- Modify `app.routes.ts`, `core/staff.guard.ts` + spec, `pages/blocked/blocked.page.ts`, `pages/pos/pos.page.html` + spec, `pages/gate/gate.page.{html,ts}` + spec

**Interfaces:**
- `staff.guard.ts`: `MANAGERS: StaffRole[] = ['TENANT_OWNER', 'CINEMA_MANAGER']`; `homeOf`: có vai trò trong `MANAGERS` ⇒ `/tong-quan`; `CASHIER` ⇒ `/quay`; còn lại ⇒ `/soat-ve`. `BlockedPage` đổi chữ nút theo `homeOf` (`Về Tổng quan` | `Về Bán tại quầy` | `Về Soát vé`).
- `nav.ts`: `interface NavItem { path: string; label: string; icon: IconName; group?: string; roles: StaffRole[] }`; `NAV: NavItem[]` 4 mục (câu 1); `navFor(roles: StaffRole[]): NavItem[]`.
- `AdminShell` (`app-admin-shell`): DOM `.ad > aside.ad-side + .ad-main` (header `.ad-top`, `main.ad-page > router-outlet`); `routerLinkActive` + `aria-current="page"`; ô chọn cụm chỉ hiện khi > 1 cụm (như quầy); ngày hôm nay; nút tài khoản mở menu có `Đăng xuất` (Esc, bấm ngoài thì đóng, trả focus). Có link `Bỏ qua menu` tới `main` cho bàn phím.
- `app.routes.ts`: **trước** route khung đặt `{ path: '', pathMatch: 'full', component: EmptyPage, canActivate: [staffGuard] }` (không có thì `/` khớp khung rỗng, không qua guard). Khung là `path: ''` lazy, con `/tong-quan`, `/lich-chieu` mỗi route một `canActivate: [staffGuard]` + `data.roles: MANAGERS`; tạm trỏ `EmptyPage` tới Task 8, 9.
- `LiveData<T>` (`live-data.ts`, tạo trong trang, tự dừng qua `DestroyRef`):
  - `constructor(fetch: (key: string) => Promise<T>, everyMs: number)`; `open(key: string): void`; `reload(): Promise<void>`
  - `data: Signal<T | undefined>`, `at: Signal<number | undefined>` (giờ nhận bản gần nhất), `error: Signal<ApiError | undefined>`, `status: Signal<'loading' | 'ready' | 'stale' | 'offline' | 'error'>`
  - Đổi khóa ⇒ bỏ dữ liệu cũ, `loading`; phản hồi của khóa cũ bị bỏ. Hỏi lại lỗi khi đang có dữ liệu ⇒ giữ dữ liệu, `stale`; 3 lần liền hoặc `navigator.onLine === false` ⇒ `offline`; chưa có dữ liệu ⇒ `error` (hoặc `offline`). 403 ⇒ bỏ dữ liệu, `error`. 401 (đang hiện hộp hết phiên) ⇒ `stale`, giữ dữ liệu. Sự kiện `online` ⇒ hỏi lại ngay. Nhịp dùng `pollWhileVisible`.
- `StaleBannerComponent` (`app-stale-banner`): input `at: number`; output `retry`; dải `ad-banner` `role="alert"` theo `d5-State`. Trang bọc dữ liệu cũ bằng `opacity: 0.6` và khóa nút lưu khi `status() === 'offline'`.
- Quầy: vai trò trong `MANAGERS` có thêm `a.ad-iconbtn` icon `layout-dashboard`, `aria-label="Về trang quản trị"`, tới `/tong-quan` (giữ Soát vé, Đăng xuất). Soát vé: `MANAGERS` ⇒ nút lùi về `/tong-quan` nhãn `Về trang quản trị`; thu ngân kiêm soát vé vẫn về `/quay`.

- [ ] **Step 1: Test đỏ.**
  - `staff.guard.spec.ts`: `homeOf(['TENANT_OWNER'])`, `homeOf(['CINEMA_MANAGER','CASHIER'])` ⇒ `/tong-quan`; `/` khi là chủ rạp ⇒ `/tong-quan`; thu ngân mở `/lich-chieu` ⇒ `Bạn không có quyền xem trang này` + `Về Bán tại quầy`; chưa đăng nhập mở `/lich-chieu?ngay=2026-12-25` ⇒ `/dang-nhap?tiep=…` giữ đủ địa chỉ.
  - `admin-shell.spec.ts`: 4 mục đúng thứ tự, `aria-current` ở mục đang mở, không có `Phim`, `Đơn hàng`; mọi `href` trong menu đều khớp một route; 1 cụm ⇒ không có ô chọn; đổi cụm ⇒ `RapStore.cinema`; đăng xuất ⇒ `/dang-nhap`.
  - `live-data.spec.ts`: `'phản hồi của khóa cũ bị bỏ'`; `'hỏi lại lỗi giữ dữ liệu'` (1 lỗi ⇒ `stale`, 3 lỗi ⇒ `offline`, lần sau được ⇒ `ready`); `'403 bỏ dữ liệu'`; `'có mạng lại hỏi ngay'`; `'lần đầu lỗi'`; `'rời trang thì dừng'`.
  - `pos.page.spec.ts`, `gate.page.spec.ts`: link `Về trang quản trị` có với quản lý, không có với thu ngân/soát vé; sửa các test cũ đang chờ quản lý thấy `/quay`.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: thanh bên và thanh trên so `tong-quan.png`; chủ rạp hai rạp mẫu ⇒ đúng logo, `--brand`; 1024 không tràn ngang; Tab: bỏ qua menu → menu → cụm → tài khoản; mục đang mở có tương phản ≥ 4,5:1 ở cả hai màu rạp.
- [ ] **Step 6:** `check-fe.sh`. `PROGRESS.md`: tích Khung chung, ghi khác nguồn (câu 1, 2). Commit `cinema-admin: khung quản trị, vào Tổng quan theo vai trò, dữ liệu tự làm mới và trạng thái mất mạng dùng chung`.

### Task 8: cinema-admin — Tổng quan — *câu 2, 5*

**Files:**
- Create `projects/api-client/src/lib/report.api.ts`; Modify `api-client/src/lib/{models,staff.api,staff.spec}.ts`, `public-api.ts`
- Create `projects/cinema-admin/src/app/pages/overview/{overview.model.ts,overview.model.spec.ts,overview.page.ts,overview.page.html,overview.page.css,overview.page.spec.ts}`; Modify `app.routes.ts`

**Interfaces:**
- Consumes: Task 1, 5, 7.
- `ReportApi.summary(cinemaId: string, date: string): Observable<ReportSummary>`, `revenue7d(cinemaId: string): Observable<DayRevenue[]>`; kiểu đặt đúng tên trường của Task 1 (`ReportShowtime`, `PreviousWeek`, `NoSeatOrders`).
- `StaffApi.rooms(cinemaId: string): Observable<RoomView[]>`; `RoomView { id; cinemaId; name; layout: { rows: number; cols: number; rowLabels: string[]; seats: RoomSeat[] }; seatCounts: Record<PriceType, number> }`, `RoomSeat { row; col; span: number; type: PriceType; label: string; broken: boolean }`, `type PriceType = 'NORMAL' | 'VIP' | 'COUPLE'`.
- `overview.model.ts`:
  - `kpis(s: ReportSummary): { revenue: Kpi; tickets: Kpi; occupancy: Kpi; onSale: Kpi }` (`Kpi` = input của `cb-stat-card` trừ `label`, `icon`)
  - `attention(s: ReportSummary, tomorrow: ShowtimeView[], rooms: RoomView[], tomorrowKey: string): Attention[]`; `Attention { tone: Tone; title: string; desc: string; link?: { label: string; path: string; query: Record<string, string> } }`; chỉ mục Nháp có link (`/lich-chieu?ngay=<ngày mai>`)
  - `showStatus(s: ReportShowtime): { status: 'closed' | 'on_sale'; text?: string }` — `CLOSED` ⇒ `Đã đóng`; bán hết ⇒ `Hết vé`; còn lại `Đang bán`
  - `toCsv(cinema: string, dateKey: string, s: ReportSummary, week: DayRevenue[]): string` — UTF-8 BOM, `\r\n`, tiền là số trần; ô bắt đầu bằng `= + - @` thêm `'` ở đầu (tên phim không thành công thức Excel).
- `OverviewPage`: `LiveData` khóa `${cinemaId}|${ngày}`, 15 giây, tải `summary` + `revenue7d` cùng lúc. Suất ngày mai và phòng tải khi mở trang, đổi cụm hoặc sang ngày; lỗi hai phần này chỉ ẩn mục tương ứng ở Cần chú ý. Qua 0 giờ thì tự đổi khóa.

- [ ] **Step 1: Test đỏ.**
  - `overview.model.spec.ts`: doanh thu 48.650.000 so 43.437.500 ⇒ `12%` `up`, `so với T7 tuần trước`; `'tuần trước bằng 0 thì không hiện phần trăm'` ⇒ `Tuần trước chưa có doanh thu`; lấp đầy hôm nay 64%, tuần trước 67% ⇒ `3 điểm` `down`; không có suất ⇒ `0%`; `noSeat` 1 đơn đã hoàn / 1 đơn đang hoàn; ghế hỏng `B1, J18` ⇒ `B1 và J18 đang khóa, không bán`, 5 ghế ⇒ `B1, B2, B3 và 2 ghế khác đang khóa, không bán`; suất hủy ngày mai không tính là nháp; CSV: BOM, tên phim có dấu phẩy và `=1+1`.
  - `overview.page.spec.ts`: đủ 4 thẻ, biểu đồ, bảng (`19:30`, `T13`, `2D Phụ đề`, `48.650.000\u00a0₫`); suất cũ không có định dạng ⇒ `—`, không có `null`; sau 15 giây số đổi mà bảng không nháy khung xương; hỏi lỗi ⇒ `Đang kết nối lại…`, dữ liệu còn; mất mạng ⇒ dải `bản lúc 19:12`, `Thử lại`; lần đầu 503 ⇒ `Không tải được dữ liệu`; `'rạp chưa có cụm'`; đổi cụm ⇒ gọi lại với `cinemaId` mới.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false; npx ng test api-client --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900 trên backend thật: so `tong-quan.png`, `trang-thai.dang-tai.png`, `trang-thai.mat-mang.png` (`context.setOffline(true)`), `trang-thai.dang-ket-noi-lai.png` (route trả 503 một lần), `trang-thai.loi.png`. Bán một vé quầy qua API ⇒ trong 15 giây doanh thu, vé, thanh lấp đầy, cột hôm nay cùng đổi. Tổng thẻ khớp `curl`. Hải Đăng (một cụm). `quan-ly@` thấy như chủ rạp. Tab hết trang; tương phản; 1024, 1366 không tràn ngang. Tải CSV, mở đọc đúng dấu tiếng Việt.
- [ ] **Step 6:** `check-fe.sh`. `PROGRESS.md`: tích Tổng quan. Commit `cinema-admin: Tổng quan — số liệu hôm nay, doanh thu 7 ngày, việc cần chú ý, suất chiếu tự cập nhật`.

### Task 9: cinema-admin — Lịch chiếu: xem, chọn, mở bán hàng loạt, chép lịch — *câu 3, 4*

**Files:**
- Modify `projects/api-client/src/lib/{models,staff.api,staff.spec}.ts`, `projects/cinema-admin/src/app/app.routes.ts`
- Create `projects/cinema-admin/src/app/pages/schedule/{schedule.model.ts,schedule.model.spec.ts,schedule.page.ts,schedule.page.html,schedule.page.css,schedule.page.spec.ts}`

**Interfaces:**
- Consumes: Task 6, 7; `StaffApi.rooms` (Task 8).
- `StaffApi.openShowtimes(ids: string[]): Observable<OpenResult[]>` (60 s), `copyShowtimes(r: { cinemaId; fromDate; toDate: string }): Observable<CopyResult[]>`; `OpenResult { id: string; ok: boolean; code: string | null }`, `CopyResult { sourceId: string; newId: string | null; code: string | null }`.
- `schedule.model.ts`:
  - `interface DaySchedule { day: ShowtimeView[]; around: ShowtimeView[] }` — `around` gồm cả hôm trước, hôm nay, hôm sau
  - `toTimeline(list: ShowtimeView[], movies: MovieView[], dayStartMs: number): TimelineShow[]` — `color` = vị trí phim trong `movies` mod 6 + 1; `duration` = `endsAt - startsAt - 15 phút`
  - `roomRows(rooms: RoomView[]): TimelineRoom[]` — `sub` = `${ghế không hỏng} ghế`
  - `findOverlap(list: ShowtimeView[], roomId: string, startMs: number, endMs: number, exceptId?: string): ShowtimeView | undefined` — bỏ `CANCELLED`; `endMs` gồm dọn phòng; chạm mép không tính trùng; trả suất vướng bắt đầu sớm nhất
  - `nextFreeStart(list: ShowtimeView[], roomId: string, fromMs: number, lengthMs: number, exceptId?: string): number` — làm tròn lên 15 phút; `lengthMs` gồm dọn phòng
  - `sellable(s: ShowtimeView, nowMs: number): boolean` — `DRAFT` và `salesCloseAt > now`
  - `pickShow(sel: ReadonlySet<string>, s: ShowtimeView, multi: boolean, nowMs: number): { selected: ReadonlySet<string>; open?: string }` — `sellable` và (`multi` hoặc `sel` không rỗng) ⇒ bật/tắt chọn; còn lại ⇒ `open`, giữ nguyên `sel`
  - `openReason(code: string | null): string` — `PRICE_MISSING`, `SYNC_FAILED`, `SHOWTIME_NOT_DRAFT`, `NOT_FOUND`, `FORBIDDEN` theo chữ ở Global Constraints; khác ⇒ `lỗi ${mã}`
- `SchedulePage`: `LiveData` khóa `${cinemaId}|${ngày}`, 60 giây; `rooms`, `movies` tải theo cụm. Ngày nằm trên URL (`?ngay=`), đổi ngày bằng `router.navigate` để nút Quay lại chạy. Đổi ngày/cụm ⇒ bỏ chọn; mỗi lần tải lại ⇒ chỉ giữ chọn suất còn `sellable`.
  - Mở bán: xong hay lỗi đều tải lại lịch. Suất `ok` rời lựa chọn, dải xanh; suất lỗi vẫn chọn, dải đỏ liệt kê lý do. Đang gửi thì khóa nút.
  - Chép: hộp xác nhận ghi ngày nguồn, ngày đích và số suất sẽ chép; ngày đích đã qua ⇒ nút tắt; ngày nguồn trống ⇒ báo, không gọi. Kết quả ghi số chép được và từng suất bị bỏ. Mất phản hồi ⇒ tải lại lịch, báo `Chưa rõ đã chép xong chưa. Bạn xem lịch bên dưới trước khi chép lại nhé.`, không tự gửi lại.
  - Ngày không có suất: vẫn vẽ phòng trống, thêm một dòng nhắc. Cụm chưa có phòng ⇒ `cb-empty-state`, không có nút dẫn tới màn chưa có.

- [ ] **Step 1: Test đỏ.**
  - `schedule.model.spec.ts`: `'chạm mép không trùng'` (dọn xong 21:53, suất mới 21:53); `'trùng với suất tối hôm trước'` (22:30 dài 128 phút, thử 00:15 hôm sau); `'suất hủy không tính trùng'`; `nextFreeStart` từ 21:45 khi suất vướng dọn xong 21:53 ⇒ 22:00, vướng tới 21:23 ⇒ 21:30, có thêm suất 22:30 sát sau ⇒ nhảy qua suất đó; `pickShow` 4 nhánh; suất nháp đã qua giờ ⇒ không chọn được; `openReason` 5 mã + mã lạ.
  - `schedule.page.spec.ts`: `?ngay=2026-02-31` ⇒ hôm nay; `'đổi ngày thì bỏ chọn'`; `Chọn tất cả suất nháp (3)` rồi `Mở bán 3 suất` ⇒ POST đủ 3 id; 2 ok + 1 `PRICE_MISSING` ⇒ dải xanh `Đã mở bán 2 suất.…`, dải đỏ `… (chưa đặt giá ghế)`, còn chọn 1; `'mở bán mất phản hồi: tải lại, chỉ giữ chọn suất còn nháp'`; chép 3 suất, 1 trùng ⇒ `Đã chép 2 suất từ 24/12.` + suất bị bỏ; `'chép mất phản hồi: tải lại lịch, không gửi lại'`; mất mạng ⇒ khóa Mở bán, Chép, Tạo suất.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false; npx ng test api-client --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. Bấm suất tạm chưa mở gì tới Task 10.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: so `lich-chieu.png` (khác: không dải trùng giờ, không `Tuần`); chép một ngày sang ngày thứ 8 ⇒ nháp nét đứt; chép lần nữa ⇒ mọi suất bị bỏ vì trùng; Shift + bấm 2 suất, `Bỏ chọn`, chọn tất cả, mở bán ⇒ trang khách `may-xanh.localhost:4200` thấy suất. Bàn phím: Tab tới suất, Shift + Enter chọn được (Enter mở ngăn kéo: kiểm ở Task 10). 28/12 ở Thủ Đức (không suất). 1024 không tràn ngang.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: Lịch chiếu — dòng thời gian theo phòng, chọn và mở bán hàng loạt, chép lịch từ ngày trước`.

### Task 10: cinema-admin — tạo, sửa, hủy suất; báo trùng giờ — *câu 3, 4*

**Files:**
- Modify `projects/api-client/src/lib/{models,staff.api,staff.spec}.ts`, `pages/schedule/{schedule.model,schedule.page}.*` + spec
- Create `projects/cinema-admin/src/app/pages/schedule/{showtime-form,showtime-drawer}.{ts,html,spec.ts}`, `showtime-form.css`

**Interfaces:**
- `StaffApi.prices(cinemaId: string): Observable<Record<PriceType, number>>`; `createShowtime(r: ShowtimeInput): Observable<ShowtimeView>`; `updateShowtime(id: string, r: ShowtimeInput)`; `cancelShowtime(id: string): Observable<ShowtimeView>`. `ShowtimeInput { roomId; movieId; startsAt: string; format: '2D' | '3D'; language: 'SUB' | 'DUB'; prices: Partial<Record<PriceType, number>> }` (`startsAt` là ISO UTC).
- `schedule.model.ts` thêm `parseStart(text: string, dayStartMs: number): number | null` — nhận `21:45`, `9:05`, `2145`; ngoài 00:00–23:59 ⇒ null.
- `ShowtimeFormComponent` (`app-showtime-form`): input `cinema: CinemaView`, `dayStartMs: number`, `rooms: RoomView[]`, `movies: MovieView[]`, `around: ShowtimeView[]`, `edit?: ShowtimeView`, `preset?: { roomId: string; startMs: number }`, `offline: boolean`; output `saved: { show: ShowtimeView; openError: string | null; opened: boolean }`, `reload: void`, `dismiss: void`.
  - Phim: `NOW_SHOWING` + `COMING_SOON`; khi sửa thêm phim hiện tại dù đã ngừng. Nhãn `Biệt Đội Mèo Mây · 92 phút · P`; phòng `Phòng 3 · 205 ghế` (không tính ghế hỏng).
  - Mở từ nút `Tạo suất`: phòng đầu; giờ = `nextFreeStart` của phòng từ mốc muộn hơn giữa 09:00 và bây giờ (chưa chọn phim thì coi dài 120 phút).
  - Giá: điền từ `prices()` (sửa thì lấy của suất); chỉ hiện loại ghế phòng có; gõ số, hiện `75.000`. Loại đang hiện mà bằng 0 ⇒ `Lưu và mở bán` khóa, `Lưu nháp` vẫn được.
  - Trùng giờ hoặc giờ đã qua ⇒ lỗi dưới ô giờ, cả hai nút khóa; `Dùng 22:00` điền giờ gợi ý. Đang sửa thì bỏ qua chính suất đó.
  - Lưu: tạo/sửa xong mới gọi mở bán. Mở bán lỗi ⇒ vẫn `saved`, `openError` có lý do. 409 `SHOWTIME_OVERLAP` ⇒ phát `reload`, tìm lại suất vướng trên lịch mới, không thấy thì hiện lời server; form giữ nguyên. Lỗi không rõ kết quả khi **tạo** ⇒ tải lại ngày đó: có suất nháp cùng phòng, phim, giờ mà `around` trước đó không có ⇒ coi là đã lưu; không có ⇒ báo mất mạng, cho bấm lại.
- `ShowtimeDrawerComponent` (`app-showtime-drawer`): input `show: ShowtimeView`, `sellable: boolean`, `offline: boolean`; output `edit`, `open`, `cancelled`, `dismiss`. Nháp: Sửa suất, Mở bán, Hủy suất; đang bán: Hủy suất; đã đóng/đã hủy: chỉ xem. Hủy hỏi lại bằng `cb-dialog tone="danger"`; `HAS_TICKETS` ⇒ hiện lời server, suất giữ nguyên.

- [ ] **Step 1: Test đỏ.**
  - `schedule.model.spec.ts`: `parseStart` với `21:45`, `9:05`, `2145`, `24:00`, `9h`, rỗng.
  - `showtime-form.spec.ts`: suất 20:00 dài 98 phút, phim mới 92 phút, giờ 21:45 ⇒ `Trùng suất 20:00 Bóng Đêm Thứ Bảy, dọn phòng đến 21:53`, `Kết thúc 23:17 · dọn phòng đến 23:32.`, `Dùng 22:00` ⇒ hết lỗi, thân gửi `startsAt` đúng 22:00 giờ VN; `'giờ đã qua'`; `'giá 0 thì chưa cho mở bán'`; phòng không có VIP ⇒ không có ô VIP; `'409 thì tải lại lịch và chỉ ra suất vướng'`; `'mất phản hồi khi lưu mà suất đã có thì coi là đã lưu'`; `'lưu xong mở bán lỗi'` ⇒ `openError = 'chưa đặt giá ghế'`; sửa suất không báo trùng với chính nó; bấm Lưu hai lần ⇒ một POST; Esc đóng, focus về nút mở.
  - `showtime-drawer.spec.ts`: nút theo từng trạng thái; hủy cần xác nhận; `HAS_TICKETS` hiện lời server.
  - `schedule.page.spec.ts`: bấm chỗ trống Phòng 3 21:45 ⇒ form có sẵn phòng, giờ; lưu ⇒ suất hiện ngay trên lịch.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false; npx ng test api-client --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: so `lich-chieu.tao-suat.png`; tạo, sửa giờ, mở bán, hủy một suất ở ngày thứ 8; hai cửa sổ cùng tạo một giờ ⇒ cửa sổ sau báo đúng suất vướng; hủy suất đã bán ⇒ `Suất đã có vé hoặc đang có khách thanh toán`; chặn phản hồi `POST /showtimes` (`route.fetch()` rồi `abort()`) ⇒ một suất, báo đã lưu. Bàn phím từ mở tới lưu; focus không ra khỏi hộp thoại; tương phản chữ lỗi.
- [ ] **Step 6:** `check-fe.sh`. `PROGRESS.md`: tích Lịch chiếu, ghi khác nguồn (câu 3, 4). Commit `cinema-admin: tạo, sửa, hủy suất chiếu; báo trùng giờ kèm giờ trống gần nhất`.

### Task 11: Vòng demo trọn, ca biên, kiểm tổng, PR

**Files:** Modify `PROGRESS.md`, `CLAUDE.md` (route quản trị, vai trò nào vào đâu, cách kiểm bằng `playwright-core`)

- [ ] **Step 1: Vòng demo** (script `playwright-core`, 4 context: chủ rạp 1440×900, khách 390×844 `may-xanh.localhost:4200`, thu ngân 1366×768, soát vé 390×844), Mây Xanh Quận 1, trước 22:00:
  - Chủ rạp vào `/tong-quan`, ghi lại số. Hủy một suất tối nay chưa bán ⇒ bấm chỗ trống ⇒ tạo suất mới, `Lưu nháp`; khách **chưa** thấy suất. Shift + bấm ⇒ `Mở bán 1 suất` ⇒ khách thấy suất sau khi tải lại.
  - Khách mua 2 ghế online qua cổng thử nghiệm. Thu ngân bán 2 ghế cùng suất bằng tiền mặt. Soát vé quét đơn online ⇒ `Hợp lệ`.
  - Trong 15 giây, không tải lại trang: Doanh thu tăng đúng tổng hai đơn; Vé đã bán + 2 online, + 2 tại quầy; dòng suất đó `4/${sức chứa}`; cột hôm nay cao lên; chủ rạp hủy suất đó ⇒ bị từ chối vì đã có vé.
- [ ] **Step 2: Ca biên:**
  - Hải Đăng: `--brand` `#d93b0c` ở menu, nút, viền suất đang chọn; một cụm nên không có ô chọn cụm.
  - Xoá `cb-admin-refresh` ở tab Lịch chiếu `?ngay=<ngày mai>` rồi chờ token hết hạn (route giả 401) ⇒ hộp hết phiên, dữ liệu phía sau còn; đăng nhập lại ⇒ đúng ngày đó.
  - Đăng xuất ở một tab ⇒ refresh token của tab đó không dùng lại được, kể cả trong 20 giây.
  - `docker compose --profile apps stop core-api` 1 phút khi đang ở Lịch chiếu ⇒ nối lại rồi mất mạng, nút lưu khóa; `start` lại ⇒ tự hồi phục.
  - Máy đặt múi giờ `America/New_York` (`timezoneId` của context) ⇒ "hôm nay", trục giờ, giờ tạo suất vẫn theo giờ VN.
  - Console không có lỗi ngoài các 4xx cố ý.
- [ ] **Step 3:** `PROGRESS.md`: vòng demo, ca biên, 7 câu đã chốt, chênh lệch còn lại so với ảnh, gạch hai lỗi treo của bước 5, minor để sau (gồm: tải lại trang đúng lúc lời gọi giữ ghế còn trên đường, hỏi lại ra 404 thì lượt giữ đến muộn vẫn treo tới hết hạn).
- [ ] **Step 4:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh, không vượt budget.
- [ ] **Step 5:** Commit `PROGRESS: bước 6a xong — khung quản trị, Tổng quan, Lịch chiếu trên backend thật`. Push, mở PR base `main` tiêu đề `Bước 6a: Khung quản trị, Tổng quan, Lịch chiếu`; mô tả: tóm tắt theo task, kết quả kiểm, bảng So màn với API, dòng **"Phụ thuộc DungTran1504/cinema-be#<số PR Task 3> (merge trước)"**, minor để sau. Không ghi mật khẩu. Xem CI một lần. Không merge.
- [ ] **Step 6:** Nhả mọi lượt giữ thử; `docker compose --profile apps stop` trong `cinema-be` (giữ container). Báo người dùng Docker Desktop vẫn mở. Cập nhật HANDOFF mục 5 (việc tiếp theo: kế hoạch 6b — Phim, Cụm rạp & Phòng, Trình vẽ; thêm mục menu và link `Sửa` ở Cần chú ý).
