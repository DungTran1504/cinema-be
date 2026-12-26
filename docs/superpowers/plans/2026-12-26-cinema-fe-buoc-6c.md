# cinema-fe bước 6c (Bảng giá, Đơn hàng, Nhân viên, Cài đặt rạp) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Chủ rạp tự đặt giá, tra đơn, hủy vé và hoàn tiền, cấp tài khoản cho nhân viên, đổi màu và cách bán vé của rạp; không còn màn quản trị nào phải gọi API bằng tay.

**Architecture:**
- `cinema-be` (1 PR, merge và triển khai trước PR FE): `core-api` thêm mật khẩu tạm, đổi mật khẩu, lịch sử sửa giá; `booking-service` thêm bộ lọc đơn và hủy vé hoàn tiền. Hoàn tiền đi theo khuôn có sẵn của đơn không giữ được ghế: ghi trạng thái chờ hoàn trong giao dịch, gọi cổng ở ngoài, job đối soát gọi lại nếu cổng hỏng.
- `cinema-admin`: bốn nhóm trang `pages/{prices,orders,staff,settings}` trong `AdminShell`, thêm `pages/password` ngoài khung.
- `booking-web`: trang vé của đơn bị rạp hủy; hai việc đã chốt ở cinema-fe#13. Lib: `ui` thêm chip lọc, phân trang và dòng bấm được cho bảng; `api-client` thêm API của bốn màn.

**Tech Stack:** Angular 21.2 (zoneless, signals), Vitest + jsdom + `HttpTestingController`; Java 21 + Spring Boot + JdbcClient + Flyway + Testcontainers; Docker Compose (Jib); `playwright-core` + Chrome headless. Không gói mới.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.5, §5.9–5.10; nghiệp vụ `2026-12-07-cinema-booking-ui-ux-brief.md` §8.6, §8.7, §8.11. Nguồn giao diện (trong `cinema-fe/docs/design/`):
- `screens/source/{d4-Prices,d4-Orders,d4-Staff,d4-Staff-invite,d4-Settings,d4-Nav,d4-Login}.dc.html`, `admin.css`.
- Ảnh `screens/cinema-admin/`: `bang-gia.png`, `don-hang.ngan-keo.png`, `nhan-vien.png`, `nhan-vien.moi.png`, `cai-dat-rap.png`.
- `reference/react/admin.jsx` (`FilterChip`, `Pagination`, `DataTable`).

**Phạm vi:** PR cuối trong 3 PR của bước 6. Để lại: platform-admin ⇒ **bước 7**. 15 task.

## So màn với API (§5.10)

Đã so 26/12 với `cinema-be` main `a97548f`, `cinema-fe` main `53aa3eb`.

| Màn | Hiển thị | Nguồn | Kết quả |
|---|---|---|---|
| Bảng giá | Giá theo loại ghế, lưu | `GET/PUT /core/admin/cinemas/{id}/prices` | OK |
| Bảng giá | `Sửa lần cuối 01/12/2026 bởi Lâm Hà` | không có | **Thiếu nhỏ** ⇒ Task 3 |
| Bảng giá | `Suất đang có giá riêng` | không có | **Thiếu nhỏ** ⇒ Task 3 (câu 6) |
| Đơn hàng | Danh sách, tìm mã đơn/SĐT, ngày, suất, kênh, trạng thái | `GET /booking/admin/orders` | Không lọc được theo cụm, chỉ nhận một trạng thái ⇒ **thiếu nhỏ**, Task 4 |
| Đơn hàng | `286 đơn, 612 vé` | `total` chỉ có số đơn | **Thiếu nhỏ** ⇒ Task 4 |
| Đơn hàng | Thu ngân thấy `đơn của mình` | API trả mọi đơn của cụm | **Thiếu nhỏ** ⇒ Task 4 (câu 3) |
| Đơn hàng | `Xuất CSV` | không có | FE tự ghép từ danh sách (câu 7) |
| Ngăn kéo | Khách, vé, thanh toán, lịch sử | `GET /booking/admin/orders/{id}` | OK. Không có `webhook lần 1, chữ ký hợp lệ` ⇒ bỏ dòng đó |
| Ngăn kéo | `Hủy và hoàn tiền` | **không có**; vé có sẵn trạng thái `VOID` nhưng chưa ai đặt | **Thiếu lớn** ⇒ Task 5 (câu 1, 2) |
| Ngăn kéo | `In vé` | `OrderView` có đủ `qr`, mã vé | OK, dùng lại phần in của quầy |
| Menu | Số đếm ở Đơn hàng | không có | Dùng danh sách Task 4: đơn còn nợ tiền khách |
| Nhân viên | Danh sách, vai trò, cụm, khóa | `GET/PATCH /core/admin/staff` | OK; chưa đổi được tên |
| Nhân viên | Mời qua email, `Đã mời`, `Gửi lại`, hiệu lực 48 giờ | Tạo nhân viên phải tự đặt mật khẩu | **Thiếu lớn**, spec §5.10 đã chốt: mật khẩu tạm ⇒ Task 1, 2 |
| Nhân viên | `Hoạt động` | không có | **Thiếu nhỏ** ⇒ Task 1. Bỏ `Đang trực tuyến · Quầy 2` |
| Đổi mật khẩu | thiết kế không có màn này | không có API | Task 1, 9; dựng theo khuôn Đăng nhập (spec §5.10) |
| Cài đặt | Logo, màu, thời gian giữ, số ghế, bán online | `GET/PUT /core/admin/settings` | OK |
| Cài đặt | Logo `PNG hoặc SVG` | ảnh JPEG, PNG, WebP tới 2 MB | Đổi chữ (câu 5) |
| Form phim | Chỉ chủ rạp cho ngừng chiếu, chiếu lại | quản lý cụm cũng làm được | Task 3, 8 (đã chốt) |
| Khung | Ô tìm nhanh, chuông | — | Vẫn bỏ như 6a: ô tìm nằm ở màn Đơn hàng |

## Đã chốt trước với người dùng (26/12)

- **Chỉ chủ rạp** được cho phim ngừng chiếu hoặc chiếu lại ⇒ Task 3, 8.
- Ba câu ở cinema-fe#13, đồng ý cả ba: đơn chờ trả của suất quá giờ bán thì khách **vẫn trả tiếp được**; khách đang giữ ghế mà chưa có đơn, gặp màn đóng bán thì **nhả ghế ngay** (cả hai ở Task 6); Lịch chiếu **đánh dấu suất chỉ bán ở quầy** (Task 8).
- Mật khẩu tạm thay cho email mời, hiện một lần, bắt đổi ở lần đăng nhập đầu (spec §5.10).

## Đã chốt với người dùng 26/12: cả 7 câu theo đề xuất

Các task đã viết theo đề xuất. Phần "Không đồng ý ⇒" giữ lại để tham khảo.

1. **Ai được hủy vé hoàn tiền, và khi nào (Task 5, 13).** Đề xuất:
   - Chủ rạp và quản lý cụm. Thu ngân thì không, để người thu tiền không tự hoàn được tiền.
   - Hủy cả đơn, không hủy lẻ từng ghế, đúng như nút trong thiết kế.
   - Vé nào đã soát thì cả đơn không hủy được.
   - Qua giờ chiếu thì chỉ chủ rạp hủy được: chặn việc bán vé, cho khách vào không quét, rồi hoàn tiền sau.
   - Bắt nhập lý do; tên người làm và lý do nằm trong lịch sử đơn.
   - Đơn quầy: hệ thống chỉ ghi nhận, người ở quầy tự trả tiền mặt hoặc hoàn trên máy thẻ.

   Không đồng ý ⇒ đổi điều kiện trong một hàm. Riêng hủy lẻ từng ghế là việc lớn hơn: thêm khoảng 1 task ở mỗi repo.
2. **Doanh thu khi hoàn tiền (Task 5).** Đề xuất **trừ vào ngày đã bán**: đơn hoàn xong thì biến khỏi doanh thu ngày đó, như báo cáo đang tính. Đổi lại, số của ngày cũ có thể giảm sau khi đã xem. Không đồng ý ⇒ ghi âm vào ngày hoàn; phải sửa mọi truy vấn báo cáo và biểu đồ, thêm khoảng 1 task.
3. **Thu ngân vào màn Đơn hàng (Task 4, 12).** Thiết kế ghi thu ngân thấy `đơn của mình`. Đề xuất **cho vào**: thấy đơn do mình bán, và tra đúng mã đơn hoặc số điện thoại để in vé cho khách mua online. Không hủy được, không xuất được. Không đồng ý ⇒ chỉ chủ rạp và quản lý; khách mất vé phải tìm quản lý.
4. **Mời thêm chủ rạp (Task 10).** Thiết kế có lựa chọn `Chủ rạp`, API đang cấm. Đề xuất **bỏ lựa chọn này**: chủ rạp thứ hai có toàn quyền và không ai trong rạp khóa được. Rạp cần thêm chủ thì chủ nền tảng tạo. Không đồng ý ⇒ phải quyết thêm ai được khóa ai.
5. **Logo SVG (Task 14).** Thiết kế nhận SVG. Đề xuất **chỉ nhận PNG, JPG, WebP**: file SVG chứa được mã chạy trong trình duyệt, mà ảnh nằm cùng tên miền với trang quản trị. Không đồng ý ⇒ thêm bước lọc SVG ở server.
6. **`Suất đang có giá riêng` tính thế nào (Task 3, 11).** Đề xuất: suất **sắp chiếu có giá khác Bảng giá hiện tại**, kể cả suất nháp. Đổi giá xong là thấy ngay suất nào còn bán giá cũ; chép lịch tuần trước cũng mang theo giá cũ. Tiêu đề đổi thành `Suất có giá khác bảng giá`. Không đồng ý ⇒ chỉ đếm suất được sửa giá bằng tay, cần thêm cột đánh dấu.
7. **Xuất đơn ra CSV (Task 12).** File có tên và số điện thoại khách. Đề xuất **làm, chỉ chủ rạp**, tối đa 5.000 đơn mỗi lần, theo bộ lọc đang chọn. Không đồng ý ⇒ mở cho quản lý, hoặc bỏ nút.

Quyết định kỹ thuật tự chọn:
- Trạng thái đơn mới `REFUND_PENDING`: đã hủy vé, cổng chưa hoàn xong. Hoàn xong thành `REFUNDED`. Đơn không giữ được ghế phân biệt bằng `paidAt` trống, như báo cáo đang làm.
- Token đăng nhập mang thêm tên nhân viên, để booking-service ghi được ai hủy vé mà không phải hỏi core-api.
- Tìm theo mã đơn hoặc SĐT thì bỏ qua ngày, suất và cụm: nhân viên đọc mã trên vé cũ mà ra trống thì tưởng đơn không có.
- Đổi vai trò, cụm hoặc khóa tài khoản có hiệu lực chậm nhất 15 phút (hạn của token); giao diện nói rõ. Không thêm danh sách token bị thu hồi.
- Bảng giá và Cài đặt không kiểm phiên bản như phòng và phim: chỉ vài ô, ghi được riêng từng phần. FE chỉ gửi loại giá đã đổi, và chỉ gửi cờ bán online khi người dùng gạt nó.
- Danh sách đơn 20 dòng mỗi trang (nguồn 10).

## Global Constraints

- **Đã chốt 26/12:** 7 câu trên. Kế hoạch (cinema-be#32) chờ người dùng duyệt; chưa duyệt thì chưa viết code.
- **Nhánh:** `feat/buoc-6c-gia-don-nhan-vien` ở cả hai repo: `git fetch origin && git switch -c feat/buoc-6c-gia-don-nhan-vien --no-track origin/main`. Không worktree. `cinema-be` = Task 1–5 (1 PR), `cinema-fe` = Task 6–15 (1 PR, dựng trên backend local chạy từ nhánh vá). PR FE ghi `Phụ thuộc DungTran1504/cinema-be#<số> (merge và triển khai trước)`. File chưa theo dõi trong `cinema-be` (`docs/design-handoff*`, `docs/experiments/raw/*`): để nguyên, chỉ `git add` đúng file.
- **Node 20.19.0:** đầu mỗi lệnh `export PATH="$HOME/.nvm/versions/node/v20.19.0/bin:$PATH"`, dùng `npx ng`. Java: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`.
- **Git:** commit tiếng Việt, kết thúc `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, kết thúc `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Xem CI một lần. **Không merge** khi người dùng chưa nói "duyệt"/"merge".
- Comment code tiếng Việt, ít, ngắn. TDD: thấy từng test đỏ đúng lý do rồi mới viết. **Không thêm thư viện.**
- Kiểm trước mỗi commit: FE `~/Workspace/cinema-booking/tools/check-fe.sh` ⇒ `KIỂM ĐỦ: XANH`; backend `./mvnw -q -T 4 test`. Agent đọc thêm `tools/quy-tac-agent-fe.md` (chỗ ghi 6b hiểu là 6c, ảnh `6c-tN-*.png`).
- Màu, chữ, khoảng cách: chỉ token `var(--…)`. `admin.css` đã khai toàn cục (`ad-steps`, `ad-dl`, `ad-count`, `ad-grid4`, `ad-pick`, `ad-micro`, `ad-rule`, `ad-mono`, `ad-banner`); `bundle.css` có sẵn `cb-chip`, `cb-table-foot`, `cb-pager`, `is-clickable`. Giữ DOM, class và chữ của nguồn, trừ chỗ kế hoạch ghi khác. **Không đặt `data-theme` trên `.ad`.**
- **Route:**

  | Route | Vai trò | Menu |
  |---|---|---|
  | `/bang-gia` | `TENANT_OWNER, CINEMA_MANAGER` | `Bảng giá` (`tag`), sau Cụm rạp & Phòng chiếu |
  | `/don-hang` | thêm `CASHIER` | `Đơn hàng` (`receipt`), sau Bảng giá |
  | `/nhan-vien` | `TENANT_OWNER` | `Nhân viên` (`users`), nhóm `Quản lý` ở cuối |
  | `/cai-dat` | `TENANT_OWNER` | `Cài đặt rạp` (`settings`), nhóm `Quản lý` |
  | `/doi-mat-khau` | mọi người đã đăng nhập | ngoài khung; vào từ menu tài khoản |
- **Giới hạn:** giá 1.000–10.000.000 ₫; lý do hủy 3–200 ký tự; mật khẩu mới từ 8 ký tự, tối đa 72 byte (giới hạn của bcrypt); mật khẩu tạm 10 ký tự, hiệu lực 48 giờ; tên nhân viên ≤ 80; giữ ghế 5–20 phút; 1–10 ghế mỗi lượt; logo ≥ 256 × 256 px, ≤ 2 MB; lời gọi ghi quá 15 giây, hoàn tiền quá 20 giây ⇒ `NETWORK`.
- **Chép đúng từng ký tự:**
  - Bảng giá (`d4-Prices`): `Giá mặc định theo loại ghế cho từng cụm rạp. Khi tạo suất chiếu, giá được chép sang suất và sửa riêng được.`, `Giá mặc định · ${cụm}`, `Sửa lần cuối ${ngày} bởi ${tên}`, `Ghế thường` `Ô chuẩn, phần lớn phòng chiếu`, `Ghế VIP` `Thường ở các hàng giữa, có biểu tượng ngôi sao`, `Ghế đôi` `Một ô rộng gấp đôi, bán như một đơn vị cho 2 người`, `Không có thay đổi`, `Có ${n} thay đổi chưa lưu`, `Hoàn tác`, `Lưu bảng giá`, `Giá mới chỉ dùng cho suất tạo` **`sau khi lưu`**`. Suất đã tạo giữ nguyên giá của suất đó.`, `Thường / VIP / Đôi`.
  - Đơn hàng (`d4-Orders`): `Xuất CSV`, `Mã đơn hoặc số điện thoại`, `Ngày`, `Suất`, `Kênh`, `Trạng thái`, `Hôm nay`, `Tất cả`, cột `Mã đơn`, `Khách`, `Suất`, `Ghế`, `Kênh`, `Trạng thái`, `Tổng`; `lúc ${giờ}`, `Khách tại quầy`, `Đơn ${mã}`, `${kênh} · tạo lúc ${giờ}, ${ngày}`, `Khách`, `Họ tên`, `Số điện thoại`, `Email`, `Suất và vé`, `Thanh toán`, `Số tiền`, `Cổng`, `Cổng thanh toán thử nghiệm`, `Mã giao dịch`, `Lịch sử trạng thái`, `Tạo đơn, giữ ghế ${ghế}`, `Đã thanh toán, phát vé`, `Hủy và hoàn tiền`, `In vé`.
  - Nhân viên (`d4-Staff`): `Mỗi người một tài khoản. Vai trò quyết định menu họ thấy; cụm rạp quyết định dữ liệu họ được xem.`, `Mời nhân viên`, cột `Nhân viên`, `Vai trò`, `Cụm rạp`, `Trạng thái`, `Hoạt động`; `Đã mời`, `Sửa`, bốn thẻ vai trò ở cuối trang, mô tả ngắn từng vai trò trong hộp mời.
  - Cài đặt (`d4-Settings`): `Áp dụng cho trang bán vé của mọi cụm thuộc ${rạp}.`, `Lưu cài đặt`, `Thương hiệu`, `Logo`, `Tải logo`, `Màu thương hiệu`, `Chỉ cần 1 màu, hệ thống tự suy ra các sắc độ`, sáu màu gợi ý, `Chữ trên nút đạt ${tỉ lệ} : 1, đủ chuẩn AA.`, `Ở nền sáng, nút được chỉnh thành ${màu} để đọc rõ.`, `Bán vé online`, `Thời gian giữ ghế` `Khách phải thanh toán trong thời gian này`, `Số ghế tối đa mỗi lượt` `Từ 1 đến 10`, `Đang mở bán vé online` `Tắt khi cần tạm ngưng: khách vẫn xem được lịch chiếu nhưng không đặt được vé.`, `Xem trước trang bán vé`.
  - Tự đặt: `Suất có giá khác bảng giá`, `Mọi suất sắp chiếu đang theo bảng giá này.`, `Giá từ 1.000 ₫ đến 10.000.000 ₫`, `Đang hoàn tiền`, `Không giữ được ghế`, `Mọi ngày`, `Hôm qua`, `7 ngày qua`, `Chọn ngày…`, `Không có đơn nào khớp bộ lọc`, `Bạn thấy đơn do mình bán. Muốn xem đơn khác thì tìm đúng mã đơn hoặc số điện thoại.`, `Mật khẩu tạm`, `Sao chép`, `Cấp lại mật khẩu tạm`, `Khóa tài khoản`, `Mở khóa`, `Mọi cụm`, `Bạn chọn ít nhất một cụm nhé`, `PNG, JPG hoặc WebP nền trong, tối thiểu 256 × 256 px, tối đa 2 MB. Chưa có logo thì hiện chữ viết tắt trên màu thương hiệu.`, `Chỉ chủ rạp được cho phim ngừng chiếu hoặc chiếu lại.`, `Chỉ bán ở quầy`.
- **Docker:** Testcontainers (Task 1–5) và Compose cần Docker. `docker info` lỗi ⇒ hỏi trước khi mở Docker Desktop. **Ổ dưới 8 GB (`df -k /`) ⇒ dừng, hỏi.** Không xóa container, image, volume, cache; không đụng container công việc. Backend local: `docker compose --profile apps start`; sau Task 5 build lại image `core-api` và `booking-service` từ nhánh vá (`docker-credential-desktop` treo thì thêm `-Djib.from.image=docker://eclipse-temurin:21-jre`). Cuối kế hoạch `stop`, không `down`.
- **Mật khẩu, token:** đọc từ `cinema-fe/scripts/seed-dev.example.env`; không in ra chat, log, ảnh, PR. Mật khẩu tạm sinh lúc thử cũng vậy: che trong ảnh chụp. Sai 5 lần/15 phút là bị khóa.
- **Dữ liệu thử:** ở rạp Hải Đăng. Tài khoản thử tên `Thử 6c …`, email `thu-6c-<số>@hai-dang.example.com`. **Không đổi mật khẩu, vai trò, khóa** tài khoản seed. Đổi giá, màu, cờ bán online thì trả lại như cũ.
- **Kiểm trình duyệt:** `playwright-core` theo mục "Kiểm trên trình duyệt" ở `cinema-fe/CLAUDE.md`. Ảnh lưu `/Users/dungtran/Workspace/cdp-frontend/.playwright-mcp/6c-tN-*.png` (không xóa thư mục đó).
- Sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md`.

## Review Focus

1. **Hủy vé đúng lúc khách đang qua cửa:** hoặc khách vào được và đơn không hủy được, hoặc đơn hủy và cửa báo `Vé đã bị hủy`; không bao giờ cả hai. Pin ở Task 5 (`checkinAndRefundNeverBothWin`).
2. **Mất phản hồi khi hủy đơn, hoặc cổng hỏng:** bấm lại không hoàn hai lần; nhân viên quầy không trả tiền mặt khi chưa chắc đơn đã hủy. Pin ở Task 5 (`repeatRefundCallsGatewayOnce`, `gatewayDownStaysPendingThenJobFinishes`), Task 13 (`'đơn quầy mất phản hồi: chưa rõ thì dặn đừng trả tiền'`).
3. **Mất phản hồi khi tạo nhân viên:** tài khoản đã có mà không ai thấy mật khẩu tạm. Phải nhận ra và đưa thẳng tới cấp lại, không báo `email đã tồn tại`. Pin ở Task 10 (`'tạo mất phản hồi mà đã có: mời cấp lại mật khẩu tạm'`).
4. **Quên chọn cụm cho nhân viên:** server hiểu danh sách trống là **mọi cụm**. Không chọn gì thì không gửi được. Pin ở Task 10 (`'chưa chọn cụm nào thì không gửi'`).
5. **Tab Cài đặt mở từ lâu:** một tab đã tắt bán online, tab cũ chỉ lưu màu thì không được bật lại. Pin ở Task 14 (`'chỉ đổi màu thì không gửi cờ bán online'`).

---

### Task 1: core-api — mật khẩu tạm, đổi mật khẩu, chặn token sống lại

**Files:**
- Create `core-api/src/main/resources/db/migration/V9__staff_password.sql`, `core-api/src/main/java/com/cinema/core/auth/MeController.java`
- Modify `core-api/src/main/java/com/cinema/core/auth/{UserAccounts,UserView,AuthService,JwtIssuer}.java`, `common/src/main/java/com/cinema/common/security/{CinemaPrincipal,JwtClaimNames}.java`, `test-support/src/main/java/com/cinema/testsupport/TestJwt.java`
- Test: create `core-api/src/test/java/com/cinema/core/PasswordApiTest.java`; modify `AuthApiTest.java`, `common/src/test/java/com/cinema/common/SecuritySupportTest.java`

**Interfaces:**
- V9: `user_account` thêm `must_change_password boolean not null default false`, `temp_password_expires_at timestamptz`, `last_seen_at timestamptz`. Bản cũ của service chạy được trên lược đồ này.
- `UserView(UUID id, String email, String name, List<String> roles, UUID tenantId, List<UUID> cinemaIds, boolean mustChangePassword)`. Đang phải đổi mật khẩu ⇒ `roles` rỗng ở cả thân trả về lẫn JWT, nên mọi API theo vai trò tự từ chối.
- JWT thêm claim `name` (`JwtClaimNames.NAME`); `CinemaPrincipal` thêm `String name` ở cuối, token cũ không có ⇒ `null`. `TestJwt.issue` thêm bản có `name`, bản cũ giữ nguyên.
- `login`: khớp mật khẩu rồi `users.lock(id)` và đọc lại; đã khóa hoặc mật khẩu vừa đổi ⇒ 401 `INVALID_CREDENTIALS`. Lỗi có sẵn ghi ở cinema-be#28: đăng nhập trùng lúc bị khóa có thể để lại token sống lại khi mở khóa.
- Mật khẩu tạm quá hạn ⇒ 401 `TEMP_PASSWORD_EXPIRED` `Mật khẩu tạm đã hết hạn. Bạn nhờ chủ rạp cấp lại nhé.`, chỉ trả khi mật khẩu đúng.
- `last_seen_at` ghi ở `login` và `refresh`.
- `POST /api/v1/core/me/password` `{currentPassword, newPassword}`, cần đăng nhập, mọi vai trò ⇒ 200 `TokenResponse`, `Cache-Control: no-store`. Xong thì xóa cờ và hạn, thu hồi mọi refresh token cũ, cấp phiên mới đủ vai trò.
  - Sai mật khẩu hiện tại ⇒ **400** `WRONG_PASSWORD` (401 làm FE tưởng hết phiên), tính vào `LoginThrottle`.
  - Mật khẩu mới dưới 8 ký tự, quá 72 byte UTF-8, hoặc trùng cũ ⇒ 400 `VALIDATION_FAILED`, `fields.newPassword`.

- [ ] **Step 1: Test đỏ.** Đặt cờ bằng `OwnerSql.update`.
  - `PasswordApiTest`: `tempPasswordLoginHasNoRoles` (`roles` rỗng, `mustChangePassword` đúng, `GET /admin/cinemas` ⇒ 403); `changePasswordGivesRolesBack` (token trả về gọi được `/admin/cinemas`, đăng nhập bằng mật khẩu mới được, mật khẩu cũ ⇒ 401); `changePasswordRevokesOtherSessions`; `wrongCurrentPasswordIs400ThenThrottled` (lần 6 ⇒ 429); `newPasswordRules` (7 ký tự, 73 byte, trùng cũ); `expiredTempPasswordIs401` (48 giờ + 1 giây); `resumedSessionStillMustChange` (`refresh` khi chưa đổi ⇒ `roles` vẫn rỗng).
  - `AuthApiTest`: `loginWhileBeingLockedLeavesNoLiveToken` (`ownerTx()` giữ khóa dòng tài khoản, gọi đăng nhập ở luồng khác, `awaitLockWaiters(1)`, đặt `active = false`, commit ⇒ 401, không có refresh token sống); `loginAndRefreshRecordLastSeen`.
  - `SecuritySupportTest`: `principalNameIsOptional`.
- [ ] **Step 2:** `./mvnw -q -pl core-api,common -am test -Dtest='PasswordApiTest,AuthApiTest,SecuritySupportTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS; `./mvnw -q -T 4 test` ⇒ xanh.
- [ ] **Step 5:** Commit `core-api: mật khẩu tạm và đổi mật khẩu; đăng nhập trùng lúc bị khóa không để lại token sống`.

### Task 2: core-api — tạo nhân viên bằng mật khẩu tạm, cấp lại — *Review Focus 3*

**Files:** Modify `core-api/src/main/java/com/cinema/core/staff/{StaffService,StaffController,StaffView,CreateStaffRequest}.java`; create `staff/IssuedStaff.java`; test `StaffApiTest.java`

**Interfaces:**
- `StaffView(UUID id, String email, String name, List<String> roles, List<UUID> cinemaIds, boolean active, boolean mustChangePassword, Instant tempPasswordExpiresAt, Instant lastSeenAt)`; `roles` ở đây là vai trò thật, kể cả khi chưa đổi mật khẩu.
- `IssuedStaff`: JSON phẳng gồm mọi trường của `StaffView` và `tempPassword` (`null` khi bên gọi tự đặt mật khẩu). Trả về ở `POST /admin/staff` (201) và `POST /admin/staff/{id}/temp-password` (200), cả hai `Cache-Control: no-store`. Không ghi log.
- `POST /admin/staff`: không có `password` ⇒ server sinh 10 ký tự bằng `Hashes.randomCode` từ bảng chữ bỏ `0 O 1 l I`, hạn 48 giờ, `mustChangePassword`. Có `password` ⇒ như cũ (seed dùng).
- `temp-password`: chỉ chủ rạp; tài khoản chủ rạp ⇒ 403; đang khóa ⇒ 409 `STAFF_LOCKED` `Tài khoản đang khóa. Mở khóa trước rồi cấp mật khẩu nhé.`; thu hồi mọi phiên của người đó.
- `PatchStaffRequest(String name, List<String> roles, List<UUID> cinemaIds, Boolean active)`; `name` trống ⇒ giữ, rỗng hoặc quá 80 ký tự ⇒ `VALIDATION_FAILED`. `patch` và `temp-password` khóa dòng tài khoản (`users.lock`) trước khi sửa.
- Hai lời tạo cùng email chạy song song ⇒ một 201, một `VALIDATION_FAILED` `fields.email`, không 500.

- [ ] **Step 1: Test đỏ.** `createWithoutPasswordReturnsTempPasswordOnce` (201, `no-store`, 10 ký tự, `GET /admin/staff` không chứa); `tempPasswordStaffMustChange` (đăng nhập được, `mustChangePassword`); `reissueKillsOldPasswordAndSessions`; `cannotReissueForOwnerOrOtherTenant` (403, 404); `reissueForLockedStaffIs409`; `renameStaffKeepsRoles`; `duplicateEmailRaceIsValidationError`; `listShowsInviteStateAndLastSeen`; `managerCannotReissue`.
- [ ] **Step 2:** `./mvnw -q -pl core-api -am test -Dtest=StaffApiTest -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh.
- [ ] **Step 5:** Commit `core-api: tạo nhân viên bằng mật khẩu tạm, cấp lại mật khẩu tạm, đổi tên`.

### Task 3: core-api — bảng giá có người sửa và suất lệch giá; chỉ chủ rạp cho phim ngừng chiếu — *câu 6*

**Files:**
- Create `core-api/src/main/resources/db/migration/V10__price_audit.sql`, `core-api/src/main/java/com/cinema/core/price/PriceBoard.java`
- Modify `price/{PriceService,PriceController}.java`, `movie/MovieService.java`
- Test: create `PriceApiTest.java`; modify `MovieApiTest.java`, `TenantIsolationCoreTest.java`

**Interfaces:**
- V10: `price` thêm `updated_at timestamptz`, `updated_by uuid`; dòng cũ để `null`.
- `GET /api/v1/core/admin/cinemas/{cinemaId}/price-board` (`MANAGERS`, đúng cụm) ⇒ `PriceBoard(Map<String, Long> prices, Instant updatedAt, String updatedBy, List<DifferentShow> different, long differentTotal)`, `DifferentShow(UUID id, String movieTitle, String roomName, Instant startsAt, String format, String status, Map<String, Long> prices)`.
  - `updatedAt`, `updatedBy` (tên trong `user_account`) của lần sửa mới nhất.
  - `different`: suất chưa hủy, `starts_at` sau bây giờ, giá khác Bảng giá ở ít nhất một loại ghế **còn bán được trong phòng**; `prices` chỉ có các loại đó; theo giờ chiếu, tối đa 20. `differentTotal` đếm hết.
- `PUT /prices`: chỉ dòng có giá thật sự đổi mới ghi `updated_at`, `updated_by`; giá trên 10.000.000 ⇒ `VALIDATION_FAILED`. `GET /prices` giữ nguyên dạng.
- `MovieService.update`: sau khi kiểm phiên bản (409 `MOVIE_CHANGED` đứng trước) và trước khi đồng bộ sang booking; `sellsOnline(before) != sellsOnline(after)` mà không phải `TENANT_OWNER` ⇒ 403 `OWNER_ONLY` `Chỉ chủ rạp được cho phim ngừng chiếu hoặc chiếu lại`, cả giao dịch bỏ. Quản lý sửa ô khác của phim đang ngừng chiếu vẫn được.

- [ ] **Step 1: Test đỏ.**
  - `PriceApiTest`: `boardShowsWhoChangedLast`; `savingSamePriceKeepsLastChange`; `boardListsUpcomingShowsWithDifferentPrice` (đổi giá VIP: suất nháp và suất đang bán có ghế VIP ⇒ có; suất đã chiếu, suất hủy, suất phòng không có VIP ⇒ không); `brokenOnlySeatTypeIsIgnored`; `boardIsScopedToCinema` (quản lý cụm khác ⇒ 403, thu ngân ⇒ 403); `tooHighPriceRejected`.
  - `MovieApiTest`: `managerCannotStopOrResumeMovie` (403 `OWNER_ONLY`, phim và cờ bán online không đổi, booking không bị gọi); `managerCanEditStoppedMovieTitle`; `managerWithStaleVersionGetsMovieChanged`.
  - `TenantIsolationCoreTest`: bảng giá rạp khác ⇒ 404.
- [ ] **Step 2:** `./mvnw -q -pl core-api -am test -Dtest='PriceApiTest,MovieApiTest,TenantIsolationCoreTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. `StoppedMovieSalesTest` đang dùng token chủ rạp thì giữ nguyên.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh.
- [ ] **Step 5:** Hai commit: `core-api: bảng giá ghi người sửa, liệt kê suất có giá khác` và `core-api: chỉ chủ rạp được cho phim ngừng chiếu hoặc chiếu lại`.

### Task 4: booking-service — lọc và đếm đơn — *câu 3*

**Files:** Create `booking-service/src/main/resources/db/migration/V7__order_admin_indexes.sql`; modify `admin/AdminOrderController.java`; test: create `AdminOrderApiTest.java`

**Interfaces:**
- V7: `orders_cinema_created_idx on orders (cinema_id, created_at desc)`, `orders_phone_idx on orders (tenant_id, phone_normalized) where phone_normalized is not null`.
- `GET /api/v1/booking/admin/orders` thêm:
  - `cinemaId`: ngoài quyền ⇒ 403; không gửi ⇒ mọi cụm được giao.
  - `status`: danh sách cách nhau dấu phẩy; giá trị lạ ⇒ 400.
  - `noSeat=true` ⇒ `PAID_NO_SEAT`, hoặc `REFUNDED` có `paid_at` trống; `noSeat=false` ⇒ bỏ các đơn đó.
  - `q`: mã đơn không phân biệt hoa thường và khoảng trắng; mã vé `<mã đơn>-<số>` cũng ra đơn; hoặc SĐT ở mọi dạng `PhoneNumbers.normalize` hiểu.
- `Page(List<OrderView> items, long total, long tickets)`; `tickets` đếm vé chưa hủy của mọi đơn khớp bộ lọc, không chỉ trang đang xem.
- Thu ngân (không phải chủ rạp, quản lý) mà `q` trống ⇒ thêm `created_by = <mình>`; có `q` ⇒ tra được mọi đơn trong cụm của mình. `GET /{id}` không đổi.

- [ ] **Step 1: Test đỏ.** `filterByCinema` (chủ rạp hai cụm; quản lý hỏi cụm khác ⇒ 403); `statusTakesSeveralValues`, `unknownStatusIs400`; `noSeatSplitsRefundedOrders` (đơn `REFUNDED` có và không có `paid_at`); `ticketsCountWholeFilterNotPage` (3 đơn 5 vé, `size=1` ⇒ `tickets` 5; vé `VOID` không tính); `searchByTicketCodeAndSpacedPhone` (`ABCD2345-2`, `090 123 4567`, `+84901234567`); `cashierSeesOwnOrdersOnly`, `cashierFindsOnlineOrderByExactCode`; `tokenWithoutRolesIs403` ở `orders`, `reports/summary`, `checkin`, `counter/orders`, `holds`.
- [ ] **Step 2:** `./mvnw -q -pl booking-service -am test -Dtest='AdminOrderApiTest,AdminReportApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh.
- [ ] **Step 5:** Commit `booking-service: lọc đơn theo cụm, nhiều trạng thái, đếm vé; thu ngân chỉ thấy đơn mình bán`.

### Task 5: booking-service — hủy vé, hoàn tiền; PR — *câu 1, 2; Review Focus 1, 2*

**Files:**
- Create `booking-service/src/main/java/com/cinema/booking/payment/StaffRefundService.java`
- Modify `order/{OrderStatus,OrderFinalizer}.java`, `admin/{AdminOrderController,ReportController}.java`, `payment/WebhookService.java`, `jobs/PaymentReconcileJob.java`, `checkin/CheckinService.java`
- Test: create `RefundApiTest.java`; modify `PaymentReconcileJobTest.java`, `AdminReportApiTest.java`

**Interfaces:**
- Consumes: `CinemaPrincipal.name` (Task 1).
- `OrderStatus.REFUND_PENDING`.
- `POST /api/v1/booking/admin/orders/{id}/refund` `{reason}`, vai trò `MANAGERS` và đúng cụm ⇒ 200 `Detail` (như `GET /{id}`).

  | Tình huống | Kết quả |
  |---|---|
  | `PAID`, chưa vé nào soát, trước `starts_at` | hủy |
  | như trên, từ `starts_at` trở đi | chủ rạp: hủy; quản lý: 409 `SHOWTIME_STARTED` |
  | có vé `USED` | 409 `TICKET_USED`, `details.seatLabels`; không đổi gì |
  | `REFUND_PENDING`, hoặc `REFUNDED` có `paid_at` | 200, trả đơn hiện tại, không gọi cổng thêm |
  | trạng thái khác | 409 `ORDER_NOT_PAID` |
  | `reason` cắt khoảng trắng còn dưới 3 hoặc trên 200 ký tự | 400, `fields.reason` |

- Hủy trong **một** giao dịch: `lockSale` rồi `lockOrder` (thứ tự khóa có sẵn); `update ticket set status = 'VOID' where order_id = ? and status = 'VALID'`, số dòng ít hơn số vé ⇒ `TICKET_USED` và bỏ giao dịch; ghế của đơn đang `SOLD` với đúng `hold_id` ⇒ `AVAILABLE`, phát realtime; đơn online ⇒ `REFUND_PENDING`, đơn quầy ⇒ `REFUNDED`. `order_event.note` = `${tên nhân viên} · ${lý do}` (không có tên ⇒ `Nhân viên`).
- `CheckinService`: vé bị hủy giữa lúc đọc và lúc ghi thì hiện trả `ALREADY_USED`, cửa báo sai lý do. Sửa: không ghi được vé nào thì đọc lại trạng thái rồi mới chọn `VOID` hay `ALREADY_USED`. Soát vé và hủy đơn đều khóa vé theo `order by id` trước khi sửa, để không khóa chéo nhau.
- Đơn online: sau giao dịch gọi `WebhookService.refund`. `markRefunded` nhận thêm `REFUND_PENDING`, ghi `Đã hoàn tiền qua cổng thanh toán`; đơn `PAID_NO_SEAT` giữ câu cũ. Cổng lỗi ⇒ vẫn 200 với `REFUND_PENDING`; `PaymentReconcileJob` quét `status in ('PAID_NO_SEAT', 'REFUND_PENDING')`.
- `ReportController.noSeat`: đơn `REFUNDED` chỉ tính khi `paid_at` trống. Doanh thu, số vé không phải sửa: đã chỉ tính `PAID` và vé chưa hủy.

- [ ] **Step 1: Test đỏ.**
  - `RefundApiTest`: `onlineOrderVoidsTicketsFreesSeatsAndRefunds` (đơn `REFUNDED`, vé `VOID`, ghế `AVAILABLE`, cổng nhận đúng một lệnh, lịch sử có tên và lý do); `counterOrderIsRefundedWithoutGateway`; `usedTicketBlocksWholeOrder` (hai vé, soát một ⇒ 409, vé kia vẫn vào được); `checkinAndRefundNeverBothWin` (hai luồng, 20 lượt: hoặc soát `VALID` và hủy 409, hoặc hủy 200 và soát `VOID`; không lần nào `ALREADY_USED` hay 500); `afterStartOnlyOwner`; `repeatRefundCallsGatewayOnce`; `lostGatewayResponseIsRecognised`; `refundedSeatSellsAgain`; `lateSuccessWebhookAfterRefundIsStale`; `cashierAndOtherCinemaForbidden`; `reasonRequired`; `unpaidOrderIs409`; `freedSeatsArePublished`.
  - `PaymentReconcileJobTest.gatewayDownStaysPendingThenJobFinishes`. `AdminReportApiTest.staffRefundLeavesRevenueAndNoSeatCount`.
- [ ] **Step 2:** `./mvnw -q -pl booking-service -am test -Dtest='RefundApiTest,PaymentReconcileJobTest,AdminReportApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh. Bỏ thử lần lượt điều kiện `status = 'VALID'`, `hold_id` và bước đọc lại ở `CheckinService`, mỗi lần phải có test đỏ, rồi trả lại. Build lại hai image, `docker compose --profile apps up -d core-api booking-service`, `smoke.sh` ⇒ PASS.
- [ ] **Step 5:** Commit `booking-service: hủy vé và hoàn tiền, cổng hỏng thì job hoàn lại sau`. Review độc lập nhánh backend, sửa một lượt. Push, mở PR `Bước 6c: hủy vé hoàn tiền, mật khẩu tạm, bảng giá, lọc đơn`. Ghi rõ: chỉ thêm cột, index, trường và trạng thái mới; FE hiện tại chạy tiếp được; triển khai trước FE, và cinema-be#31 chưa triển khai thì theo thứ tự ghi ở PR đó. Không merge, không chờ duyệt mới làm Task 6.

### Task 6: booking-web — đơn rạp đã hủy, trả tiếp khi quá giờ bán, nhả ghế khi đóng bán

**Files:** Modify `projects/api-client/src/lib/models.ts` (`OrderStatus` thêm `REFUND_PENDING`), `projects/ui/src/lib/badge/status-badge.ts`, `projects/booking-web/src/app/shared/order-step.ts`, `pages/ticket/no-seat.{ts,html}`, `pages/lookup/lookup.model.ts`, `pages/checkout/checkout.page.ts`, `pages/seats/seats.page.ts`, `pages/failed/failed.page.ts` + spec từng file

**Interfaces:**
- `STATUSES.refund_pending = ['warning', 'clock', 'Đang hoàn tiền']`.
- `orderStep('REFUND_PENDING')` ⇒ `'ticket'`; Tra cứu: `open` ⇒ `'noseat'`.
- `NoSeatComponent`: `order.paidAt` có giá trị nghĩa là vé từng hợp lệ rồi bị rạp hủy ⇒ tiêu đề `Rạp đã hủy đơn vé này`, câu `Ghế ${ghế} không còn dùng được để vào phòng chiếu.`, khung tiền `Chúng tôi đã hoàn tiền` hoặc `Chúng tôi đang hoàn tiền`, chỉ còn nút `Xem suất khác`. `paidAt` trống ⇒ y như hiện nay.
- `CheckoutPage.view`: có đơn chờ trả (`locked`) và `salesStatus === 'CLOSED'` ⇒ `ready`; `'CANCELLED'` ⇒ vẫn `closed`. Đồng hồ theo hạn của đơn; hết hạn thì về màn đóng bán như trường hợp phim ngừng chiếu.
- Nhả ghế: màn Chọn ghế, Thanh toán, Thanh toán thất bại hiện trạng thái đóng bán mà **không** có đơn chờ trả ⇒ `releaseHold` một lần cho lượt giữ của suất đó và xóa bản lưu; lỗi thì bỏ qua. Còn đang hỏi xem có đơn chờ không thì chưa nhả.
- Hộp đơn chờ trả ở màn Chọn ghế đã có sẵn `Tiếp tục thanh toán` cả khi đóng bán, không phải sửa. Màn đó nhả ghế bằng `SeatSelection.release()` có sẵn; hai màn kia gọi `releaseHold` rồi `clearHoldOf`.

- [ ] **Step 1: Test đỏ.** `no-seat.spec.ts`: `'đơn rạp hủy: không nói là không giữ được ghế'` (đang hoàn, đã hoàn), test cũ giữ nguyên. `order-step.spec.ts`, `lookup.model.spec.ts`: `REFUND_PENDING`. `checkout.page.spec.ts`: `'suất quá giờ bán mà đơn chờ trả thì vẫn trả tiếp'`, `'suất bị hủy thì đóng bán kể cả khi có đơn'`, `'quá giờ bán, chưa có đơn: nhả ghế một lần'`, `'bấm Thanh toán bị báo đóng bán: nhả ghế'`. `seats.page.spec.ts`: `'đóng bán lúc đang giữ ghế: nhả'`, `'đóng bán mà có đơn chờ trả: không nhả'`. `failed.page.spec.ts`: `'đóng bán: nhả lượt giữ còn hạn'`.
  - Test cũ phải đổi theo hành vi đã chốt: `checkout.page.spec.ts` `'đóng bán vì quá giờ thì như trước: có đơn chờ trả vẫn là màn đóng bán, đồng hồ của đơn còn chạy'` ⇒ thay bằng test trả tiếp ở trên. Các test đóng bán khi đang giữ ghế mà gọi `ctrl.verify()` (vd. `'bấm Thanh toán bị SALES_CLOSED…'`) ⇒ thêm lời gọi nhả ghế. Ngoài hai nhóm đó, test cũ đỏ là lỗi.
- [ ] **Step 2:** `npx ng test booking-web --watch=false; npx ng test ui --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 390×844, 1440×900, backend thật: hủy một đơn online qua API ⇒ trang vé và Tra cứu nói đúng; ngừng chiếu phim lúc khách giữ ghế ⇒ quầy thấy ghế trống trong vài giây; đơn chờ trả của suất vừa quá giờ bán (dựng `sales_close_at` bằng suất seed gần giờ) ⇒ trả xong ra vé.
- [ ] **Step 6:** `check-fe.sh`. Commit `booking-web: đơn rạp hủy nói đúng lý do; suất quá giờ vẫn trả tiếp được đơn đang chờ; đóng bán thì nhả ghế ngay`.

### Task 7: Lib — chip lọc, bảng bấm được có phân trang, API của bốn màn

**Files:**
- Create `projects/ui/src/lib/data/{filter-chip.ts,filter-chip.spec.ts,pages-of.ts,pages-of.spec.ts}`, `projects/api-client/src/lib/{order-admin.api.ts,order-admin.spec.ts}`, `projects/cinema-admin/src/app/shared/{csv.ts,csv.spec.ts}`
- Modify `projects/ui/src/lib/data/data-table.{ts,spec.ts}`, `projects/ui/src/public-api.ts`, `projects/api-client/src/lib/{models,staff.api,staff.spec,auth.api}.ts`, `projects/api-client/src/public-api.ts`, `projects/cinema-admin/src/app/pages/overview/overview.model.ts`

**Interfaces:**
- `cb-filter-chip`: input `label: string`, `options: { value: string; label: string }[]`, `value: string`, `active = false`, `disabled = false`; output `picked: string`. DOM và class như `FilterChip` của nguồn, bên trên phủ một `<select>` thật trong suốt để bàn phím, trình đọc màn hình và điện thoại dùng được ngay.
- `pagesOf(page: number, count: number): (number | '…')[]` — chép `pagesOf` của `admin.jsx`, dấu `…` không kèm số trang.
- `cb-data-table` thêm input `clickable = false`, `selectedKey?: string`, `page?: number` (từ 1), `pageSize = 20`, `total?: number`; output `rowClick: T`, `pageChange: number`. Dòng bấm được nhận Tab, Enter, Space. Không truyền thì bảng cũ không đổi.
- `models.ts`: `StaffUser.mustChangePassword?: boolean`; `StaffMember { id; email; name; roles: StaffRole[]; cinemaIds: string[]; active: boolean; mustChangePassword: boolean; tempPasswordExpiresAt: string | null; lastSeenAt: string | null }`; `IssuedStaff extends StaffMember { tempPassword: string | null }`; `StaffInput { email; name; roles; cinemaIds }`; `StaffPatch { name?; roles?; cinemaIds?; active? }`; `PriceBoard`, `DifferentShow` (Task 3); `RapSettings { logoUrl: string | null; brandColor: string | null; holdMinutes: number; maxSeatsPerHold: number; onlineSalesEnabled: boolean }`; `RapSettingsInput = Omit<RapSettings, 'onlineSalesEnabled'> & { onlineSalesEnabled?: boolean }`; `OrderQuery { cinemaId?; from?; to?; showtimeId?; channel?: 'ONLINE' | 'COUNTER'; status?: OrderStatus[]; noSeat?: boolean; q?; page: number; size: number }` (`page` từ 0); `OrderPage { items: OrderView[]; total: number; tickets: number }`; `OrderEvent { status: OrderStatus; note: string | null; at: string }`; `OrderDetail { order: OrderView; events: OrderEvent[] }`.
- `StaffApi`: `members()`, `createMember(r: StaffInput): Observable<IssuedStaff>`, `updateMember(id, r: StaffPatch): Observable<StaffMember>`, `reissuePassword(id): Observable<IssuedStaff>`, `priceBoard(cinemaId)`, `savePrices(cinemaId, r: Partial<Record<PriceType, number>>)`, `settings()`, `saveSettings(r: RapSettingsInput)`.
- `AuthApi.changePassword(currentPassword, newPassword): Observable<TokenResponse>` ⇒ `/api/v1/core/me/password` (ngoài `/auth/` nên interceptor tự gắn Bearer).
- `OrderAdminApi`: `list(q: OrderQuery): Observable<OrderPage>`, `detail(id): Observable<OrderDetail>`, `refund(id, reason): Observable<OrderDetail>` (20 giây).
- `csv.ts`: `toCsvText(rows: (string | number)[][]): string` — chuyển từ `overview.model.ts`, Tổng quan dùng chung.

- [ ] **Step 1: Test đỏ.** `filter-chip.spec.ts`: đổi lựa chọn phát giá trị, có tên đọc được `Ngày`, khóa thì không đổi. `pages-of.spec.ts`: 1, 5, 7, 8, 30 trang ở đầu, giữa, cuối. `data-table.spec.ts`: bấm và Enter phát đúng dòng; nút trong dòng không phát thêm `rowClick`; `1–20 trên 286`; trang cuối; bảng không truyền `page` không có chân. `order-admin.spec.ts`, `staff.spec.ts`: phương thức, đường dẫn, tham số (`status=PAID,REFUNDED`, bỏ khóa trống), thân; quá giờ ⇒ `NETWORK`. `csv.spec.ts`: BOM, dấu phẩy, nháy kép, ô bắt đầu bằng `= + - @`.
- [ ] **Step 2:** `npx ng test ui --watch=false; npx ng test api-client --watch=false; npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5:** `check-fe.sh`. Commit `ui, api-client: chip lọc, bảng bấm được có phân trang, API đơn hàng, nhân viên, bảng giá, cài đặt`.

### Task 8: cinema-admin — phim chỉ chủ rạp cho ngừng chiếu; Lịch chiếu đánh dấu suất chỉ bán ở quầy

**Files:** Modify `projects/cinema-admin/src/app/pages/movies/movie-form.page.{ts,html}`, `pages/schedule/{schedule.model.ts,schedule.page.ts,schedule.page.html,showtime-drawer.ts,showtime-drawer.html,showtime-form.ts}`, `projects/ui/src/lib/schedule/schedule-timeline.ts` + spec từng file

**Interfaces:**
- `MovieFormPage`: không phải chủ rạp ⇒ phim chưa ngừng chiếu thì bỏ lựa chọn `Ngừng chiếu`; phim đang ngừng chiếu thì khóa ô `Trạng thái`; cả hai có dòng nhắc `Chỉ chủ rạp được cho phim ngừng chiếu hoặc chiếu lại.` 403 `OWNER_ONLY` (chủ rạp vừa đổi trạng thái ở nơi khác) ⇒ tải lại phim, báo câu đó, giữ phần đã nhập.
- `TimelineShow.counterOnly?: boolean` ⇒ icon `store` trước tên phim, nhãn đọc `Đang bán, chỉ bán ở quầy`. `toTimeline` đặt cờ khi suất `ON_SALE` và phim `STOPPED`.
- Chú thích trên lịch thêm `Chỉ bán ở quầy` (icon `store`), chỉ hiện khi ngày đang xem có suất như vậy. Ngăn kéo suất: dòng `Bán vé` `Chỉ ở quầy, vì phim đã ngừng chiếu`.
- `SchedulePage` **hỏi lại danh sách phim ở mỗi lượt tải lịch** (60 giây, và sau mỗi lần lưu, mở bán, hủy, chép). Hiện phim nằm chung bản nhớ `catalogs` với phòng, chỉ tải lại khi ẩn rồi hiện tab, nên dấu trên sẽ không đổi. Bản nhớ theo cụm chỉ còn giữ phòng, vì phòng kèm sơ đồ nặng; gặp suất ở phòng lạ thì chỉ hỏi lại phòng.
  - Đã có danh sách phim mà lượt hỏi lại phim lỗi ⇒ dùng danh sách đang có, lịch vẫn cập nhật. Lần đầu lỗi ⇒ cả lượt lỗi như hiện nay.
  - `openNotices`, `savedNotice` dùng danh sách phim **sau** lượt tải lại; tải lỗi hoặc đã sang ngày khác ⇒ bản trước khi gửi. Sửa luôn lỗi nhỏ đã ghi ở cinema-fe#13.
- `ShowtimeFormComponent.choices` giữ phim **đang được chọn** dù vừa ngừng chiếu, nhãn thêm ` · đã ngừng chiếu`. Không có dòng này thì phim biến mất khỏi hộp đang điền và nút lưu khóa mà không báo gì.

- [ ] **Step 1: Test đỏ.** Form: quản lý không thấy `Ngừng chiếu`; quản lý mở phim đang ngừng chiếu, sửa tên ⇒ thân gửi vẫn `STOPPED`; chủ rạp như cũ; 403 `OWNER_ONLY` giữ bản nhập. Lịch: suất đang bán của phim ngừng chiếu có dấu và nhãn; suất nháp, suất đã đóng, phim đang chiếu không có; ngày không có thì không có chú thích.
  - `schedule.page.spec.ts`: `'phim bị ngừng chiếu giữa hai lượt tải: lượt sau suất có dấu chỉ bán ở quầy, chiếu lại thì hết dấu'`; `'hỏi lại phim bị lỗi: giữ danh sách cũ, suất vẫn cập nhật'`; `'phim vừa ngừng chiếu ở nơi khác rồi mở bán: thông báo ghi chỉ bán ở quầy'` (cả mở bán hàng loạt lẫn lưu và mở bán ngay). `showtime-form.spec.ts`: `'phim đang chọn vừa ngừng chiếu thì vẫn còn trong danh sách, vẫn lưu được'`.
  - Test cũ phải đổi ở `schedule.page.spec.ts`: `'hỏi cả hôm trước, hôm sau; phòng và phim không hỏi theo nhịp 60 giây'` ⇒ nhịp sau có thêm `/movies`, chỉ phòng là không hỏi, đổi cả tên; `'suất ở phòng vừa thêm: hỏi lại phòng rồi mới vẽ'` ⇒ lần hỏi thêm chỉ còn `/rooms`; `'có suất của phim đã ngừng chiếu: báo suất đó chỉ bán ở quầy'` ⇒ lượt tải sau khi mở bán cũng trả phim đã ngừng chiếu. Ngoài ba test này, test cũ đỏ là lỗi.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false; npx ng test ui --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: tài khoản quản lý và chủ rạp cùng một phim; ngừng chiếu ở cửa sổ này, lịch ở cửa sổ kia vẫn mở, không ẩn tab, đổi dấu trong 60 giây.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: chỉ chủ rạp cho phim ngừng chiếu; Lịch chiếu đánh dấu suất chỉ bán ở quầy`.

### Task 9: cinema-admin — đổi mật khẩu, bắt đổi mật khẩu tạm

**Files:** Create `projects/cinema-admin/src/app/pages/password/{password.page.ts,password.page.html,password.page.css,password.page.spec.ts}`; modify `core/{session.store,staff.guard}.ts` + spec, `pages/login/login.page.ts`, `shell/admin-shell.html`, `app.routes.ts`

**Interfaces:**
- `SessionStore.changePassword(current: string, next: string): Promise<void>` — thay cả access lẫn refresh token, giữ đúng chỗ lưu (nhớ máy hay không).
- `SessionStore.mustChange: Signal<boolean>`.
- `staffGuard`: `mustChange` ⇒ chuyển tới `/doi-mat-khau?tiep=<địa chỉ đang mở>`, không tải rạp. `passwordGuard` cho `/doi-mat-khau`: chưa đăng nhập ⇒ `/dang-nhap`. `internalPath` từ chối thêm `/doi-mat-khau`.
- `PasswordPage`: khung như Đăng nhập. Tiêu đề `Đổi mật khẩu`; khi bị bắt đổi, câu phụ `Bạn đang dùng mật khẩu tạm. Đặt mật khẩu của riêng bạn để bắt đầu.` Ô `Mật khẩu hiện tại` (bị bắt đổi thì nhãn `Mật khẩu tạm`), `Mật khẩu mới` (gợi ý `Từ 8 ký tự`), `Nhập lại mật khẩu mới`; `autocomplete` `current-password`, `new-password`. Bị bắt đổi thì có nút `Đăng xuất`, tự đổi thì có nút `Hủy`.
  - Xong ⇒ về `tiep` hoặc màn theo vai trò, toast `Đã đổi mật khẩu`. `WRONG_PASSWORD` ⇒ gắn vào ô đầu. Mất phản hồi ⇒ `Chưa rõ đã đổi chưa. Bạn đăng nhập lại: thử mật khẩu mới trước nhé.` kèm link Đăng nhập.
- Menu tài khoản trong khung: `Đổi mật khẩu` (`lock`) trên `Đăng xuất`.

- [ ] **Step 1: Test đỏ.** `session.store.spec.ts`: đổi xong dùng token mới, không nhớ máy vẫn ở `sessionStorage`; đang làm mới token mà đổi mật khẩu thì token cũ về muộn không đè. `staff.guard.spec.ts`: `'mật khẩu tạm: mở màn nào cũng về đổi mật khẩu, nhớ địa chỉ'`, `'F5 ở màn đổi mật khẩu thì vẫn ở đó'`. `password.page.spec.ts`: hai ô mới khác nhau; dưới 8 ký tự; sai mật khẩu hiện tại; xong thì vào `tiep`; bấm hai lần ⇒ một lời gọi. `login.page.spec.ts`: `mustChangePassword` ⇒ sang đổi mật khẩu; `TEMP_PASSWORD_EXPIRED` ⇒ hiện câu của server.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900 và 390×844 (người soát vé dùng điện thoại): tài khoản tạo qua API không có mật khẩu ⇒ đăng nhập, F5, mở thẳng `/quay`, đổi xong vào đúng màn; chỉ dùng bàn phím.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: đổi mật khẩu, bắt đổi mật khẩu tạm ở lần đăng nhập đầu`.

### Task 10: cinema-admin — Nhân viên — *câu 4; Review Focus 3, 4*

**Files:** Create `projects/cinema-admin/src/app/pages/staff/{staff.model.ts,staff.model.spec.ts,staff.page.ts,staff.page.html,staff.page.css,staff.page.spec.ts,staff-form.ts,staff-form.spec.ts,temp-password.ts,temp-password.spec.ts}`; modify `app.routes.ts`, `shell/nav.ts`

**Interfaces:**
- `ROLES: Record<'TENANT_OWNER' | 'CINEMA_MANAGER' | 'CASHIER' | 'TICKET_CHECKER', { tone; icon; name; short; sees }>` theo nguồn.
- `staffState(m: StaffMember, nowMs: number)` ⇒ `Đã khóa` (`danger lock`), `Đã mời` (`warning clock`, khi chưa từng đăng nhập), `Chờ đổi mật khẩu` (`warning clock`, khi vừa được cấp lại), `Đang hoạt động`.
- `lastSeen(m, nowMs): string` ⇒ `Mật khẩu tạm còn ${n} giờ`, `Mật khẩu tạm đã hết hạn`, `18:40 hôm nay`, `18:40 25/12`, `Chưa đăng nhập`.
- `clusterText(m, cinemas)` ⇒ danh sách trống là `Mọi cụm`; cụm không còn thì bỏ qua.
- `StaffPage`: `LiveData` khóa `nhan-vien`, 60 giây. Dòng chủ rạp không có nút `Sửa`. Người chờ đổi mật khẩu ⇒ nút `Cấp lại mật khẩu tạm` thay cho `Gửi lại`.
- `app-staff-form`: input `edit?: StaffMember`, `cinemas: AdminCinemaView[]`; output `saved: IssuedStaff | StaffMember`, `lost: StaffMember`, `dismiss`. `[backdropDismiss]="false"`.
  - Thêm: `Họ tên`, `Email`, ba vai trò (`role="radio"`, đi bằng mũi tên), cụm (`role="checkbox"`) kèm `Mọi cụm` loại trừ các cụm khác; rạp một cụm thì chọn sẵn. Mô tả hộp: `Hệ thống tạo mật khẩu tạm, hiệu lực 48 giờ. Bạn gửi cho nhân viên, họ tự đặt mật khẩu ở lần đăng nhập đầu tiên.` Nút `Tạo tài khoản`.
  - Sửa: khóa ô email; chỉ gửi trường đã đổi; `Khóa tài khoản` hỏi lại `Khóa tài khoản của ${tên}? Người này bị đăng xuất trong vòng 15 phút và không đăng nhập được nữa.`; dưới vai trò có dòng `Thay đổi có hiệu lực trong vòng 15 phút.` Tài khoản nhiều vai trò (chỉ tạo được qua API) ⇒ không chọn sẵn ô nào, không đụng tới thì không gửi `roles`.
  - Tạo mất phản hồi ⇒ tải lại danh sách: có email vừa gửi mà trước đó chưa có ⇒ `lost`.
- `app-temp-password`: input `staff: IssuedStaff`; ô chữ mono, `Sao chép` (không ghi được clipboard thì bôi chọn sẵn), câu `Mật khẩu này chỉ hiện một lần. Đóng rồi mà quên thì cấp lại mật khẩu khác.` Bấm nền không đóng. Đóng là xóa khỏi bộ nhớ.

- [ ] **Step 1: Test đỏ.** Model: bốn trạng thái, biên 48 giờ, qua nửa đêm giờ VN. Form: `'chưa chọn cụm nào thì không gửi'`; `Mọi cụm` ⇒ `cinemaIds: []` và bỏ chọn cụm lẻ; email sai dạng; lỗi `fields.email` của server gắn đúng ô; bấm hai lần ⇒ một POST; sửa mà chỉ đổi cụm ⇒ PATCH chỉ có `cinemaIds`; nhiều vai trò không bị ghi đè. Page: `'tạo mất phản hồi mà đã có: mời cấp lại mật khẩu tạm'`; cấp lại ⇒ hiện mật khẩu mới; khóa, mở khóa; quản lý mở `/nhan-vien` ⇒ không có quyền. `temp-password.spec.ts`: sao chép, clipboard bị chặn, Esc đóng, đóng xong DOM không còn mật khẩu.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: so `nhan-vien.png`, `nhan-vien.moi.png` (khác: có `Họ tên`, `Mọi cụm`, ba vai trò, nút `Tạo tài khoản`); tạo ⇒ đăng nhập ở cửa sổ khác ⇒ trạng thái đổi; khóa ⇒ cửa sổ kia ra ngoài ở lần làm mới kế tiếp; 1024 không tràn ngang. Che mật khẩu tạm trong ảnh.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: Nhân viên — tạo tài khoản bằng mật khẩu tạm, sửa vai trò và cụm, khóa`.

### Task 11: cinema-admin — Bảng giá, nối các lối vào — *câu 6*

**Files:**
- Create `projects/cinema-admin/src/app/pages/prices/{prices.model.ts,prices.model.spec.ts,prices.page.ts,prices.page.html,prices.page.css,prices.page.spec.ts}`
- Modify `app.routes.ts`, `shell/nav.ts`, `pages/schedule/{schedule.model.ts,schedule.page.html,showtime-form.html}`, `pages/overview/overview.page.html` + spec

**Interfaces:**
- `PRICE_ROWS: { type: PriceType; name: string; desc: string }[]` theo nguồn.
- `changed(board: Record<PriceType, number>, draft: Partial<Record<PriceType, number | null>>): Partial<Record<PriceType, number>>`; `priceError(n: number | null, current: number): string | undefined` — loại chưa từng đặt giá mà vẫn trống thì không báo lỗi.
- `differentText(s: DifferentShow): { when; what; prices }` ⇒ `T7 12/12 · 21:45 · Phòng 3`, `Hành Tinh Cuối Cùng · 2D`, `65.000 / 85.000 / —`; suất nháp thêm `· Nháp`.
- `PricesPage`: cụm đang xem **là** `rap.cinema()`, tab và ô chọn ở thanh trên là một; rạp một cụm thì không có tab. Bản đang sửa giữ **riêng theo cụm**: đổi cụm rồi quay lại vẫn còn, và `UnsavedChanges` hỏi khi còn cụm nào chưa lưu. `LiveData` khóa `cinemaId`, 60 giây, không đè ô đang sửa. Ô tiền dùng `typeMoney`. Giá 0 ⇒ ô trống, gợi ý `Chưa đặt giá`.
  - Lưu gửi đúng loại đã đổi; xong ⇒ tải lại, toast `Đã lưu bảng giá ${cụm}`. Mất phản hồi ⇒ tải lại: mọi loại vừa gửi đã đúng ⇒ coi là đã lưu.
  - `different`: mỗi dòng là link tới `/lich-chieu?ngay=…`; nhiều hơn 20 ⇒ dòng cuối `và ${n} suất nữa`; không có ⇒ `Mọi suất sắp chiếu đang theo bảng giá này.`
- Lối vào `/bang-gia`: thông báo mở bán lỗi `PRICE_MISSING`, dòng `Lấy từ Bảng giá…` ở hộp tạo suất, trạng thái trống của Tổng quan.

- [ ] **Step 1: Test đỏ.** Đổi một loại ⇒ `Có 1 thay đổi chưa lưu`, PUT chỉ có loại đó; `Hoàn tác`; `999` và `10.000.001` ⇒ báo lỗi, không gửi; `'đổi cụm khi đang sửa thì bản sửa của cụm cũ còn nguyên'`; `'đang gõ mà dữ liệu mới về thì không mất chữ'`; cụm chưa có giá; phòng không có ghế đôi ⇒ `—`; lưu mất phản hồi; mất mạng ⇒ khóa lưu; ba lối vào.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: so `bang-gia.png`; đổi giá Hải Đăng ⇒ suất đã tạo hiện ở cột phải, suất tạo mới lấy giá mới, `Sửa lần cuối` đúng tên; trả giá cũ lại.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: Bảng giá — sửa theo cụm, chỉ ra suất còn giá cũ`.

### Task 12: cinema-admin — Đơn hàng: danh sách, bộ lọc, xuất CSV — *câu 3, 7*

**Files:** Create `projects/cinema-admin/src/app/pages/orders/{orders.model.ts,orders.model.spec.ts,orders.page.ts,orders.page.html,orders.page.css,orders.page.spec.ts,orders-csv.ts,orders-csv.spec.ts}`; modify `app.routes.ts`, `shell/{nav.ts,admin-shell.ts,admin-shell.html}`, `pages/pos/pos.page.html`

**Interfaces:**
- Địa chỉ giữ bộ lọc: `?ngay=` (bỏ trống là hôm nay; `hom-qua`, `7-ngay`, `moi-ngay`, `YYYY-MM-DD`), `suat`, `kenh` (`online`, `quay`), `tt` (`cho-thanh-toan`, `da-thanh-toan`, `het-han`, `da-huy`, `dang-hoan`, `da-hoan`, `khong-giu-duoc-ghe`), `tim`, `trang`, `don` (đơn đang mở).
- `parseFilter(params): OrderFilter`, `toQuery(f: OrderFilter, cinemaId: string, todayKey: string): OrderQuery`. Có `tim` ⇒ bỏ ngày, suất, cụm. Có `suat` ⇒ bỏ ngày. Giá trị lạ ⇒ mặc định.
- Chip `Trạng thái`, theo thứ tự `tt` ở trên: `Tất cả`, `Chờ thanh toán`, `Đã thanh toán`, `Hết hạn`, `Đã hủy`, `Đang hoàn tiền` (`PAID_NO_SEAT,REFUND_PENDING`), `Đã hoàn tiền` (`REFUNDED`, `noSeat=false`), `Không giữ được ghế` (`noSeat=true`).
- `orderBadge(o: OrderView)` ⇒ `PAID_NO_SEAT`, `REFUND_PENDING`: `refund_pending`; `REFUNDED` có `paidAt`: `refunded`; `REFUNDED` không có `paidAt`: `paid_no_seat`; còn lại theo trạng thái.
- Chip `Suất`: suất chưa hủy của ngày đang lọc (với `7 ngày qua` là hôm nay), nhãn `19:30 Hành Tinh Cuối Cùng · Phòng 3`.
- `OrdersPage`: `LiveData` khóa là chuỗi truy vấn, 30 giây. Ô tìm gửi khi Enter hoặc ngừng gõ 400 ms. Đổi bộ lọc ⇒ về trang 1. Câu phụ `${cụm} · ${ngày} ${total} đơn, ${tickets} vé`, đang tìm thì `Kết quả cho “${tim}” · ${total} đơn`; đơn ở cụm khác ghi thêm tên cụm. Cột `Ghế` ghế đôi là `L4 (đôi)`. `phoneText(phone)` ⇒ `0912 345 678`; số không đủ 10 chữ số thì để nguyên.
- Thu ngân: không có `Xuất CSV`; có câu nhắc chỉ thấy đơn của mình. Đầu màn quầy thêm nút `Đơn hàng` (`receipt`).
- `exportOrders(load: (page: number) => Promise<OrderPage>, onProgress): Promise<OrderView[]>` — 100 đơn mỗi lần, lần lượt, bỏ trùng theo `id` (đơn mới chen vào làm lệch trang). Trên 5.000 đơn ⇒ không tải, báo `Có ${total} đơn, nhiều hơn 5.000. Bạn chọn khoảng ngày ngắn hơn nhé.` Chỉ chủ rạp thấy nút. Cột: `Mã đơn`, `Tạo lúc`, `Khách`, `Số điện thoại` (qua `phoneText`, để Excel không cắt số 0), `Cụm`, `Phim`, `Suất`, `Phòng`, `Ghế`, `Số vé`, `Kênh`, `Trạng thái`, `Tổng tiền`; không có email. Tên file `Đơn hàng ${cụm} ${ngày}.csv`.
- Số đếm ở menu Đơn hàng: khung tự hỏi `list({ cinemaId, status: ['PAID_NO_SEAT', 'REFUND_PENDING'], page: 0, size: 1 })` bằng `LiveData` 60 giây, chỉ với chủ rạp và quản lý; `total > 0` ⇒ `.ad-count` kèm nhãn đọc `${n} đơn đang chờ hoàn tiền`. Lỗi ⇒ không hiện số.

- [ ] **Step 1: Test đỏ.** Model: `parseFilter` với từng khóa và giá trị lạ; hôm nay qua nửa đêm giờ VN; bốn dạng `orderBadge`. Page: đổi chip ⇒ địa chỉ và lời gọi đúng; Back trả bộ lọc trước; `'tìm mã đơn thì không gửi ngày và cụm'`; gõ nhanh ⇒ một lời gọi; phản hồi của bộ lọc cũ về muộn không đè; danh sách trống; mất mạng giữ dữ liệu cũ; đổi cụm ⇒ trang 1; thu ngân. CSV: hai trang có đơn trùng; 5.001 đơn; SĐT giữ số 0 đầu; tên bắt đầu bằng `=`; đang xuất thì khóa nút, rời trang thì dừng. Khung: số đếm, lỗi thì ẩn, thu ngân không hỏi.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. Bấm dòng chỉ đổi `?don=`; ngăn kéo ở Task 13.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×1020: so `don-hang.ngan-keo.png` (phần danh sách); 1024 bảng cuộn trong khung; chủ rạp, quản lý, thu ngân; mở CSV thấy đúng dấu tiếng Việt.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: Đơn hàng — lọc, tìm mã đơn hoặc số điện thoại, xuất CSV`.

### Task 13: cinema-admin — ngăn kéo đơn: in lại vé, hủy và hoàn tiền; nối các lối vào — *câu 1; Review Focus 2*

**Files:**
- Create `projects/cinema-admin/src/app/pages/orders/{order-drawer.ts,order-drawer.html,order-drawer.spec.ts,refund-dialog.ts,refund-dialog.spec.ts}`
- Move `pages/pos/print.service.ts` ⇒ `shared/print.service.ts`; `printTickets` từ `pages/pos/pos.model.ts` ⇒ `shared/print-tickets.ts` (quầy đổi import)
- Modify `orders.model.ts`, `orders.page.html`, `pages/overview/{overview.model.ts,overview.page.html}`, `pages/schedule/showtime-drawer.html` + spec

**Interfaces:**
- `orderSteps(d: OrderDetail): { title: string; time: string; note: string; kind: '' | 'brand' | 'ok' | 'bad'; icon: IconName }[]`:

  | Sự kiện | Tiêu đề | Icon |
  |---|---|---|
  | `PENDING_PAYMENT` | `Tạo đơn, giữ ghế ${ghế}` | `armchair` |
  | `PAID` | online `Đã thanh toán, phát vé`; quầy `Thu tiền tại quầy, phát vé` | `check` |
  | `EXPIRED` | `Hết hạn thanh toán, nhả ghế` | `hourglass` |
  | `CANCELLED` | `Đơn bị hủy trước khi thanh toán` | `circle-x` |
  | `PAID_NO_SEAT` | `Đã trả tiền nhưng ghế không còn` | `triangle-alert` |
  | `REFUND_PENDING` | `Hủy vé, đang hoàn tiền` | `rotate-ccw` |
  | `REFUNDED` | `Đã hoàn tiền` | `check` |

  Phụ đề là giờ kèm giây, rồi ` · ${note}`; khác ngày tạo đơn thì thêm ngày.
- `app-order-drawer`: input `orderId: string`; output `changed`, `dismiss`. Đọc `detail(id)` bằng `LiveData` 30 giây. Mục Thanh toán của đơn quầy: `Hình thức` `Tiền mặt` hoặc `Thẻ tại quầy`, không có `Cổng`, `Mã giao dịch`. Đơn không có, không có quyền ⇒ báo trong ngăn kéo.
- `In vé`: chỉ đơn `PAID`; dùng `PrintService`, tên rạp và địa chỉ lấy theo cụm **của đơn**.
- `Hủy và hoàn tiền`: chỉ chủ rạp và quản lý, đơn `PAID`. Có vé đã soát ⇒ khóa nút, ghi `Vé ${ghế} đã soát nên không hủy đơn được.` Quá giờ chiếu mà là quản lý ⇒ khóa, ghi `Suất đã chiếu. Chỉ chủ rạp hủy được đơn này.`
- `app-refund-dialog`: input `order: OrderView`; output `done: OrderDetail`, `dismiss`. Tiêu đề `Hủy đơn ${mã} và hoàn tiền?`; ô `Lý do` bắt buộc; nút `Để sau`, `Hủy và hoàn tiền`. Câu mở đầu `Vé ${ghế} hết hiệu lực ngay, ghế được bán lại.`, rồi:
  - online: `Khách được hoàn ${tiền} qua cổng thanh toán.`
  - tiền mặt: `Khi hệ thống báo đã hủy, bạn trả khách ${tiền} tiền mặt.`
  - thẻ: `Khi hệ thống báo đã hủy, bạn hoàn ${tiền} trên máy thẻ.`
- Xong: đơn quầy ⇒ dải xanh trong ngăn kéo `Đã hủy đơn. Bây giờ bạn trả khách ${tiền}${ tiền mặt| trên máy thẻ}.`, giữ tới khi đóng; đơn online ⇒ toast `Đã hủy đơn ${mã} và hoàn tiền` hoặc `Đã hủy đơn ${mã}. Cổng thanh toán chưa phản hồi, hệ thống tự hoàn tiền sau.`
- Mất phản hồi ⇒ `detail(id)`: `REFUND_PENDING`, hoặc `REFUNDED` có `paidAt` ⇒ xong; vẫn `PAID` ⇒ `${lý do lỗi} nên chưa hủy được. Bạn bấm lại nhé.`; không đọc được ⇒ `Chưa rõ đã hủy chưa. Bạn đừng trả tiền cho khách tới khi đơn hiện Đã hoàn tiền.`
- Lối vào: Tổng quan `… đơn không giữ được ghế` có link `Xem` ⇒ một đơn thì `/don-hang?tim=${latestCode}`, nhiều đơn thì `/don-hang?tt=khong-giu-duoc-ghe&ngay=moi-ngay`; ngăn kéo suất có `Xem đơn` ⇒ `/don-hang?suat=${id}`, và lỗi hủy suất `HAS_TICKETS` kèm link đó.

- [ ] **Step 1: Test đỏ.** `orderSteps` từng dòng của bảng. Ngăn kéo: đơn online, đơn quầy, đơn hết hạn, 404, 403; mở từ `?don=`, Esc xóa `don` khỏi địa chỉ và trả focus về dòng; in đúng số tờ, đúng địa chỉ cụm của đơn; thu ngân không có nút hủy; vé đã soát, quá giờ. Hộp hủy: lý do trống ⇒ không gửi; ba câu theo cách trả tiền; bấm hai lần ⇒ một lời gọi; `TICKET_USED` về muộn; `'đơn quầy mất phản hồi: chưa rõ thì dặn đừng trả tiền'`; `'mất phản hồi mà đơn đã hủy thì báo xong'`; xong ⇒ danh sách và số đếm ở menu tải lại. Ba lối vào.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×1020, backend thật: so `don-hang.ngan-keo.png`; hủy đơn online ⇒ trang vé của khách đổi, sơ đồ ghế ở quầy trống ngay, soát vé báo `Vé đã bị hủy`; hủy đơn quầy; tắt `payment-mock` (chỉ `docker compose stop payment-mock`, xong bật lại) ⇒ `Đang hoàn tiền`, bật lại thì tự xong; cắt phản hồi; in lại vé ra PDF 80 mm.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: chi tiết đơn, in lại vé, hủy vé hoàn tiền; mở đơn từ Tổng quan và Lịch chiếu`.

### Task 14: cinema-admin — Cài đặt rạp — *câu 5; Review Focus 5*

**Files:**
- Create `projects/cinema-admin/src/app/pages/settings/{settings.model.ts,settings.model.spec.ts,settings.page.ts,settings.page.html,settings.page.css,settings.page.spec.ts,shop-preview.ts,shop-preview.spec.ts}`
- Move `pages/movies/poster-file.ts` ⇒ `shared/image-file.ts` + spec; modify `core/rap.store.{ts,spec.ts}`, `pages/movies/movie-form.page.ts`, `app.routes.ts`, `shell/nav.ts`

**Interfaces:**
- `image-file.ts`: `checkImage(file: File, size: ImageSize, rule: { minW: number; minH: number; ratio?: number; ratioNote?: string }): Promise<{ error?: string; note?: string }>`; `POSTER_RULE` (như cũ), `LOGO_RULE` (256 × 256, không xét tỉ lệ).
- `brandReport(hex: string): { text: string } | { error: string }` — `contrast` và `deriveBrand` nền sáng; mã chưa đủ 6 ký tự hoặc không suy được màu ⇒ `Mã màu gồm 6 ký tự 0–9, A–F`.
- `shopHost(slug: string, host: string): string` ⇒ `admin.x.vn` thành `${slug}.x.vn`; `localhost:4201` thành `${slug}.localhost:4200`; khác ⇒ `slug`.
- `holdOptions(current: number)` ⇒ 5, 7, 10, 15 phút, thêm giá trị đang lưu nếu khác.
- `toSettingsInput(saved: RapSettings, d: SettingsDraft): RapSettingsInput` — chỉ có `onlineSalesEnabled` khi người dùng đã gạt khác bản đang lưu.
- `RapStore.refreshTenant(): Promise<void>` — tải lại tên, logo, màu và áp màu mới cho cả khung.
- `app-shop-preview`: input `name`, `logoUrl`, `color`, `cluster`; nền tối và `cbBrandScope` chỉ đặt trên khung điện thoại; `inert`, dữ liệu mẫu như nguồn (`cb-movie-card`, `cb-seat-legend`, `cb-summary-bar`).
- `SettingsPage`: đọc `settings()` một lần, không tự hỏi lại khi đang mở; `UnsavedChanges`. Đổi màu, logo ⇒ khung xem trước đổi ngay, khung quản trị chỉ đổi **sau khi lưu**. Logo tải lên ngay khi chọn, có nút `Xóa`.
  - Tắt bán online ⇒ bấm lưu thì hỏi `Tạm ngưng bán vé online? Khách không đặt được vé ở mọi cụm cho tới khi bạn bật lại. Quầy vẫn bán, đơn đang chờ thanh toán vẫn trả được.` với `Để sau`, `Tạm ngưng`.
  - 502 `SYNC_FAILED` ⇒ `Chưa lưu được, cài đặt vẫn giữ nguyên. Hệ thống đặt vé chưa nhận, bạn thử lại sau nhé.` Mất phản hồi ⇒ đọc lại: đúng bản vừa gửi ⇒ đã lưu.

- [ ] **Step 1: Test đỏ.** Model: `brandReport` với sáu màu gợi ý, `f5d90a`, `000000`, `2f8`; `shopHost` bốn dạng; `holdOptions(12)`. Page: `'chỉ đổi màu thì không gửi cờ bán online'`; tắt bán online ⇒ hỏi, `Để sau` ⇒ không gửi; 0 và 11 ghế ⇒ báo lỗi; rạp chưa có màu; logo SVG ⇒ `Chỉ nhận ảnh JPG, PNG hoặc WebP.`; logo đang tải ⇒ khóa lưu; lưu xong ⇒ logo, màu ở thanh bên đổi; bỏ thay đổi ⇒ màu khung không đổi; 502, mất phản hồi; rời trang ⇒ hỏi. Khung xem trước: không nhận Tab, đổi màu không đụng `<html>`. `poster-file` cũ giữ nguyên hành vi.
- [ ] **Step 2:** `npx ng test cinema-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×960: so `cai-dat-rap.png`; đổi màu và logo Hải Đăng ⇒ trang khách đổi sau khi tải lại; số ghế tối đa 3 ⇒ khách bị chặn ở ghế thứ 4; tắt bán online ⇒ trang khách tạm ngưng, quầy vẫn bán; trả lại như cũ; dưới 1200px một cột.
- [ ] **Step 6:** `check-fe.sh`. Commit `cinema-admin: Cài đặt rạp — logo, màu xem trước ngay, thời gian giữ ghế, bật tắt bán online`.

### Task 15: Vòng demo, ca biên, kiểm tổng, PR

**Files:** Modify `PROGRESS.md`, `CLAUDE.md` (route mới, luồng mật khẩu tạm, `REFUND_PENDING`)

- [ ] **Step 1: Vòng demo** (rạp Hải Đăng, backend thật, **không gọi API bằng tay**): chủ rạp thêm cụm `Thử 6c` và phòng từ mẫu ⇒ đặt giá ở Bảng giá ⇒ xếp suất, mở bán ⇒ mời thu ngân cho cụm đó ⇒ thu ngân đăng nhập bằng mật khẩu tạm, đổi mật khẩu, bán 2 vé ⇒ khách mua online 2 vé ⇒ thu ngân tra SĐT khách, in lại vé ⇒ quản lý hủy đơn online, chủ rạp hủy đơn quầy ⇒ ghế trống trở lại, khách khác mua đúng ghế đó ⇒ Tổng quan: doanh thu chỉ còn đơn chưa hủy, không báo nhầm là không giữ được ghế.
- [ ] **Step 2: Ca biên:** thu ngân mở `/bang-gia`, `/nhan-vien`, `/cai-dat` ⇒ không có quyền; quản lý mở `/nhan-vien`, `/cai-dat` ⇒ không có quyền; quản lý mở đơn của cụm khác bằng địa chỉ; hết phiên khi đang mở ngăn kéo ⇒ đăng nhập lại về đúng bộ lọc và đơn; mất mạng ở cả bốn màn; múi giờ máy khác; rạp chưa có cụm ⇒ Bảng giá, Đơn hàng có trạng thái trống; console không có lỗi ngoài các 4xx cố ý.
- [ ] **Step 3:** `PROGRESS.md`: tích Bảng giá, Đơn hàng, Nhân viên, Cài đặt rạp; ghi khác nguồn, câu đã chốt, phần chưa kiểm, minor để sau.
- [ ] **Step 4:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh, không vượt budget (chia phần chạy song song).
- [ ] **Step 5:** Commit `PROGRESS: bước 6c xong — Bảng giá, Đơn hàng, Nhân viên, Cài đặt trên backend thật`. Review độc lập cả nhánh FE, sửa Critical/Important một lượt theo TDD. Push, mở PR `Bước 6c: Bảng giá, Đơn hàng, Nhân viên, Cài đặt rạp` kèm quyết định và minor trong mục thu gọn. Ghi thứ tự triển khai: backend, `booking-web`, rồi `cinema-admin` (trang khách phải hiểu `REFUND_PENDING` trước khi có nút hủy). Xem CI một lần. Không merge.
- [ ] **Step 6:** Nhả lượt giữ thử, khóa tài khoản `Thử 6c`, `docker compose --profile apps stop`, cập nhật HANDOFF (tiếp theo: bước 7, platform-admin).
