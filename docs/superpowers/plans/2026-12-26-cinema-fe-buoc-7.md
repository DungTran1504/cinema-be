# cinema-fe bước 7 (platform-admin và nút vặn sự cố) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Chủ nền tảng tự tạo rạp, khóa và mở rạp, tạo lại khóa thanh toán, theo dõi mọi rạp trên một trang; người chạy thí nghiệm bật tắt sự cố của cổng thanh toán trên một trang riêng mà khách và rạp không vào được.

**Architecture:**
- `cinema-be` (1 PR, merge và triển khai trước PR FE): sửa lại nghĩa của "khóa rạp" ở `common`, `core-api`, `booking-service`; thêm API nền tảng ở `core-api`; `payment-mock` có công tắc cho nút vặn sự cố, ghi lại từng lần gửi webhook, trang `chaos.html` theo thiết kế.
- `cinema-fe`: app `platform-admin` có đăng nhập riêng và ba màn. Phần phiên đăng nhập, tự làm mới dữ liệu, mật khẩu tạm đang nằm trong `cinema-admin` chuyển sang thư viện mới `@cinema/staff` để hai trang quản trị dùng chung.
- `cinema-admin` có dải báo khi rạp bị khóa.

**Tech Stack:** Angular 21.2 (zoneless, signals), Vitest + jsdom + `HttpTestingController`; Java 21 + Spring Boot + JdbcClient + Flyway + Thymeleaf + Testcontainers; Docker Compose (Jib); `playwright-core` + Chrome headless. Không gói mới.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.5, §5.9–5.10; nghiệp vụ `2026-12-07-cinema-booking-ui-ux-brief.md` §9.1, §9.3, §10; hệ thống `2026-12-06-cinema-booking-design.md` §6, §10, §11, §16 (E7). Nguồn giao diện (trong `cinema-fe/docs/design/`):
- `screens/source/{d5-Nav,d5-Top,d5-Tenants,d5-TenantNew,d5-Tenant,d5-Chaos}.dc.html`, `platform.css`, `admin.css`.
- Ảnh `screens/platform-admin/`: `danh-sach-rap.png`, `tao-rap.png`, `tao-rap.ten-danh-rieng.png`, `chi-tiet-rap.png`, `chi-tiet-rap.xac-nhan-khoa.png`; `screens/payment-mock/nut-van-su-co.desktop.png`.

**Phạm vi:** bước cuối trong `cinema-fe/PROGRESS.md`. 13 task. Đưa ba app lên cụm (image nginx, Helm, workflow) là kế hoạch riêng sau bước này (spec §2).

## So màn với API (§5.10)

Đã so 26/12 với `cinema-be` main `4419d8a`, `cinema-fe` main `cadd4bd`.

| Màn | Hiển thị | Nguồn | Kết quả |
|---|---|---|---|
| Khung | Đăng nhập của chủ nền tảng | `POST /core/auth/login` nhận mọi vai trò, tài khoản đầu tiên tạo từ Secret | API đủ; thiết kế không có màn ⇒ Task 8, theo khuôn Đăng nhập |
| Khung | `Hệ thống bình thường` | không có | **Thiếu nhỏ** ⇒ Task 2, 6 |
| Khung | Menu `Nút vặn sự cố` | trang `/admin/chaos` ở `payment-mock` | Chỉ hiện khi cổng đang cho bật ⇒ Task 3, 6 |
| Danh sách | Tên, tên miền con, trạng thái, số cụm, vé tháng | `GET /core/platform/tenants` | OK |
| Danh sách | `Tạo ngày` | có trong bảng, API không trả | **Thiếu nhỏ** ⇒ Task 6 |
| Danh sách | `9% so với cùng kỳ tháng 11`, `Thanh toán lỗi 24 giờ` | không có | **Thiếu nhỏ** ⇒ Task 2, 6 |
| Tạo rạp | Kiểm tên miền con | `SlugRules`: 3–32 ký tự, thiếu `ws`, `mail` | Thêm hai tên; giao diện ghi 3–32 thay cho 3–30 |
| Tạo rạp | `Nhận email mời đặt mật khẩu` | bắt gửi `ownerName`, `ownerPassword`; hệ thống không gửi email | **Thiếu lớn**, spec §5.10 đã chốt: mật khẩu tạm ⇒ Task 5, 10 |
| Tạo rạp | Logo | tải ảnh chỉ cho người của rạp | **Thiếu nhỏ** ⇒ Task 5. Không nhận SVG, như câu 5 của 6c |
| Chi tiết | Chủ rạp, cụm, phòng, ghế, số tài khoản, doanh thu | **không có** `GET /platform/tenants/{id}` | **Thiếu nhỏ** ⇒ Task 6 |
| Chi tiết | Khóa bí mật có hình con mắt | `PUT …/merchant` lúc nào cũng trả khóa | Spec §5.10: chỉ hiện ngay sau `Tạo lại khóa` ⇒ Task 5, 11 |
| Chi tiết | `Webhook 99,6% thành công` | không có | **Thiếu nhỏ** ⇒ Task 3, 6 |
| Chi tiết | `Địa chỉ nhận webhook` | mỗi giao dịch gửi kèm một địa chỉ, không có cấu hình cố định | Bỏ dòng này |
| Chi tiết | Khóa rạp: `trang quản trị chỉ còn xem được`, `Vé đã bán vẫn soát được` | `status = LOCKED` có, nhưng nghĩa khác hẳn (bảng dưới) | **Vênh lớn** ⇒ Task 1, 12 (câu 1) |
| Nút vặn | 6 nút, `Tắt hết` | `GET/PUT /admin/api/chaos` | OK; `duplicateCount` 0 là ×1 |
| Nút vặn | Bảng giao dịch kèm từng lần gửi | chỉ có tổng số lần thử và lỗi cuối | **Thiếu nhỏ** ⇒ Task 3 |
| Nút vặn | `từ chối với mã 401` | `booking-service` trả 400 | Đổi chữ thành 400 |

**Khóa rạp: backend đang làm gì và thiết kế muốn gì**

| Ai | Bây giờ | Thiết kế | Sau bước này (câu 1) |
|---|---|---|---|
| Khách xem trang bán vé | mọi lời gọi công khai bị 403 | `Rạp tạm ngưng bán vé online` | như thiết kế, còn tên và logo rạp |
| Khách **đã mua vé** | **không mở được vé, không tra cứu được** | vé vẫn dùng được | xem và tra cứu được |
| Khách đang ở cổng thanh toán | trả được, nhưng quay về rạp chỉ thấy trang tạm ngưng, không thấy vé | hết hạn rồi tự hoàn | trả được, ra vé |
| Thu ngân | **vẫn bán bình thường** | dừng | không giữ ghế mới; giỏ đang giữ thì thu tiền nốt được |
| Chủ rạp, quản lý | **vẫn sửa được mọi thứ** | chỉ xem | chỉ xem; hủy vé hoàn tiền vẫn được |
| Soát vé | được | được | được |
| Phiên đăng nhập | giữ nguyên | — | giữ nguyên, để còn soát vé |

## Cần bạn chốt

**Đã chốt 26/12, cả bốn câu theo đề xuất** (người dùng: "duyệt kế hoạch bước 7, theo đề xuất, làm luôn"). Câu 4 không kèm tên, nên giữ chữ giữ chỗ và gom về một hằng số.

1. **Khóa rạp dừng những gì (Task 1, 12).** Đề xuất: **không bắt đầu lượt bán mới, còn việc đang dở thì làm xong**.
   - Trang khách và quầy ngừng bán ngay; khách mới giữ ghế mà chưa tạo đơn thì không mua được nữa. Trang quản trị chỉ còn xem.
   - Đơn đã tạo trước lúc khóa vẫn trả tiền được và ra vé. Thiết kế ghi đơn này hết hạn rồi hoàn tiền; đề xuất khác thiết kế vì khách đã sang cổng rồi mà không ra vé thì bạn phải hoàn tiền và giải thích, trong khi suất chiếu vẫn diễn ra.
   - Vé đã bán vẫn xem, tra cứu, soát được. Rạp vẫn hủy vé hoàn tiền cho khách được.
   - Không đăng xuất nhân viên của rạp, vì đăng xuất thì không ai soát vé.

   Không đồng ý ⇒ muốn chặn cả đơn đang chờ thì thêm khoảng nửa task: hủy ở cổng từng đơn lúc khóa.
2. **Nút vặn sự cố trên cụm (Task 3, 4).** Theo cấu hình hiện tại, lên cụm là trang này mở ra internet ở `pay.<tên-miền>/admin`, chỉ có một lớp mật khẩu. Đề xuất **hai lớp**: mặc định tắt hẳn (trang trả 404, sự cố lưu sẵn cũng không có tác dụng), chỉ bật ở máy bạn, k3d và cụm GCP trong lúc thí nghiệm; trên cụm đặt sau Cloudflare Access theo email của bạn, như Grafana. Bạn tự bấm phần Cloudflare theo hướng dẫn. Trước khi bán thì tắt, cùng chỗ với chế độ thanh toán giả lập. Không đồng ý ⇒ không bật trên cụm; khi đó không chạy lại được thí nghiệm E7 ở đó.
3. **Chủ rạp quên mật khẩu, hoặc rạp đổi chủ (Task 5, 11).** Đề xuất **chỉ làm cấp lại mật khẩu tạm** ở Chi tiết rạp; thêm chủ rạp thứ hai và khóa chủ cũ để sau, khi có rạp thật cần. Đây là phần ở câu 4 của 6c ("rạp cần thêm chủ thì chủ nền tảng tạo") mà nay chưa có chỗ bấm. Không đồng ý ⇒ thêm khoảng 1 task.
4. **Tên nền tảng.** Chưa có tên nên các màn đang ghi `«Tên nền tảng»`. Đề xuất **giữ chữ giữ chỗ, gom về một hằng số** để có tên thì sửa một dòng. Có tên rồi thì bạn trả lời luôn tên đó.

Sáu câu của cinema-fe#14 đã chốt 26/12 theo đề xuất, không thêm việc cho bước này: nút "đã hoàn bằng cách khác" (câu 1) để tới khi nối cổng thật, nhưng từ bước 7 chủ nền tảng thấy ngay có bao nhiêu đơn kẹt hoàn tiền; ô theo dõi `booking_stuck_refunds` (câu 5) ở cinema-infra#4, phim sắp chiếu (câu 6) ở cinema-fe#15. Hai PR đó đã merge 26/12 (cinema-infra `f5a5023`, cinema-fe `ac5f0f6`).

Quyết định kỹ thuật tự chọn:
- **Với khách, khóa rạp đi đúng đường của "tắt bán online"** đã làm ở 4c và 6c: `GET /public/tenant` trả `onlineSalesEnabled = false`, giữ ghế và tạo đơn trả `ONLINE_SALES_PAUSED`. Không thêm trạng thái thứ hai ở trang khách.
- Chặn ghi ở `core-api` bằng một interceptor cho `/api/v1/core/admin/**`, đọc thẳng DB nên có tác dụng ngay, không chờ token 15 phút. Mã lỗi `409 TENANT_LOCKED`; không dùng 403 vì quầy hiểu 403 khi giữ ghế là "mã của người khác".
- Webhook ký **lúc gửi** thay vì lúc xếp hàng: tạo lại khóa thì webhook đang chờ vẫn hợp lệ.
- Tạo lại khóa mà một dịch vụ không trả lời thì đẩy lại khóa cũ cho cả hai, để rạp không mất khả năng thanh toán.
- Trang nút vặn sửa từng nút bằng `PATCH`, để người đang mở trang không ghi đè cấu hình mà script thí nghiệm vừa đặt.
- Trang nút vặn vẫn là Thymeleaf ở `payment-mock` với mật khẩu riêng (spec §2), không gộp vào `platform-admin`.
- Thư viện `@cinema/staff` là thư viện thứ năm, ngoài bốn thư viện của spec §5.1: chép khoảng 1.000 dòng sang app thứ hai thì lỗi phiên đăng nhập phải sửa hai nơi.

## Global Constraints

- **Đã duyệt 26/12**, bốn câu trên theo đề xuất.
- **Nhánh:** `feat/buoc-7-nen-tang` ở `cinema-be` và `cinema-fe`: `git fetch origin && git switch -c feat/buoc-7-nen-tang --no-track origin/main`. Không worktree. `cinema-be` = Task 1–6 (1 PR), `cinema-fe` = Task 7–13 (1 PR, dựng trên backend local chạy từ nhánh vá). PR FE ghi `Phụ thuộc DungTran1504/cinema-be#<số> (merge và triển khai trước)`. File chưa theo dõi trong `cinema-be` (`docs/design-handoff*`, `docs/experiments/raw/*`): để nguyên, chỉ `git add` đúng file. Phiên khác có thể đang mở nhánh ở cùng thư mục: xem `git branch --show-current` và `git status` trước khi đổi nhánh.
- **Node 20.19.0:** đầu mỗi lệnh `export PATH="$HOME/.nvm/versions/node/v20.19.0/bin:$PATH"`, dùng `npx ng`. Java: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`.
- **Git:** commit tiếng Việt, kết thúc `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, kết thúc `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Xem CI một lần. **Không merge** khi người dùng chưa nói "duyệt"/"merge".
- Comment code tiếng Việt, ít, ngắn. TDD: thấy từng test đỏ đúng lý do rồi mới viết. **Không thêm thư viện ngoài.**
- Kiểm trước mỗi commit: FE `~/Workspace/cinema-booking/tools/check-fe.sh` ⇒ `KIỂM ĐỦ: XANH` (Task 7 thêm project `staff` và build `platform-admin` vào script); backend `./mvnw -q -T 4 test`. Agent đọc thêm `tools/quy-tac-agent-fe.md` (chỗ ghi 6c hiểu là 7, ảnh `7-tN-*.png`).
- Màu, chữ, khoảng cách: chỉ token `var(--…)`. Màu tím nằm ở class `pf` của `platform.css`, đặt trên `<html>` của `platform-admin`. Giữ DOM, class và chữ của nguồn, trừ chỗ kế hoạch ghi khác. Không đặt `data-theme` trên `.ad`.
- **Trạng thái** (brief §10): mỗi màn của `platform-admin` có đang tải (khung xương), trống, lỗi kèm `Thử lại`, mất mạng (dải báo, giữ số cũ, khóa nút ghi), hết phiên; dùng lại `LiveData`, `StaleBannerComponent`, `loadFailure`, `SessionExpiredComponent`.
- **Quyền:** `/api/v1/core/platform/**` chỉ `PLATFORM_ADMIN` (đã có trong `SecurityConfig`). Tài khoản này không có rạp, nên truy vấn bảng có RLS phải đặt `TenantContext` theo id trên đường dẫn rồi mới mở giao dịch, xong thì xóa.
- **Route `platform-admin`** (cổng 4202): `/dang-nhap`, `/doi-mat-khau`, `/mat-mang`, và trong khung `/rap` (`?tim=`), `/rap/moi`, `/rap/:id`. Đường dẫn lạ ⇒ `/rap`.
- **Giới hạn:** tên miền con `^[a-z0-9](?:[a-z0-9-]{1,30}[a-z0-9])$`, dành riêng `admin platform pay api ws www grafana mail`; tên rạp và tên chủ rạp ≤ 80; mật khẩu tạm 10 ký tự, 48 giờ; logo như 6c; trễ webhook trên trang 0–30.000 ms bước 500, thất bại 0–100% bước 5, gửi ×1 đến ×5; lời gọi ghi của nền tảng quá 20 giây ⇒ `NETWORK`.
- **Chép đúng từng ký tự:**
  - Khung (`d5-Nav`, `d5-Top`): `Chủ nền tảng`, `Rạp`, `Tạo rạp mới`, `Nút vặn sự cố`, `Theo dõi`, `Grafana`, `Màu tím là của nền tảng, để không nhầm với trang quản trị của một rạp.`, `Tìm rạp theo tên hoặc tên miền con…`, `Hệ thống bình thường`.
  - Danh sách (`d5-Tenants`): `Mỗi rạp là một tenant: trang bán vé riêng ở tên miền con, dữ liệu tách biệt.`, `Rạp đang hoạt động`, `${n} rạp đang khóa`, `Vé tháng ${m}`, `so với cùng kỳ tháng ${m-1}`, `Thanh toán lỗi 24 giờ`, `${lỗi} / ${tổng} giao dịch`, `Tình trạng hệ thống`, `Mở Grafana`, `Độ trễ, lỗi, WebSocket đang mở, tải từng service`, cột `Rạp`, `Tên miền con`, `Trạng thái`, `Số cụm`, `Vé tháng này`, `Tạo ngày`, `Xem`.
  - Tạo rạp (`d5-TenantNew`): `Tên rạp`, `Email chủ rạp`, `Tên miền con`, `Khách vào trang bán vé bằng địa chỉ này`, `Còn trống · trang bán vé sẽ ở ${địa chỉ}`, `Nhập tên miền con`, `“${x}” là tên dành riêng của hệ thống. Chọn tên khác.`, `“${x}” đã có rạp dùng.`, `Màu thương hiệu`, `Nút trên trang bán vé (nền tối) · ${tỉ lệ} : 1`, `Sau khi bấm Tạo rạp`, `Tạo merchant thanh toán thử nghiệm` `Mã merchant và khóa bí mật riêng cho rạp`, `Bật trang bán vé`, `Tên miền con không đổi được sau khi tạo.`, `Hủy`, `Tạo rạp`.
  - Chi tiết (`d5-Tenant`): `Mở trang bán vé`, `Khóa rạp`, `Mở khóa`, `Rạp đang bị khóa.`, `Thông tin`, `Chủ rạp`, `Cụm rạp`, `Phòng chiếu`, `Nhân viên`, `Vé tháng này`, `Doanh thu tháng này`, `${hex} → nút ${hex}`, `Merchant thanh toán thử nghiệm`, `Webhook ${x}% thành công`, `Mã merchant`, `Khóa bí mật`, `Tạo lại khóa`, `Khóa ${rạp}?`, `Gõ ${slug} để xác nhận`, `Mở khóa lại được bất cứ lúc nào, dữ liệu không mất.`
  - Nút vặn (`d5-Chaos`): mọi chữ của nguồn, trừ `mã 401` ⇒ `mã 400`.
  - Tự đặt: `Tên chủ rạp`; `Chỉ dùng chữ thường không dấu, số và dấu gạch ngang, 3–32 ký tự`; bước 1 ở cột phải `Tạo tài khoản chủ rạp` `Mật khẩu tạm hiện một lần, hiệu lực 48 giờ`; bước 3 `Hiện “Rạp chưa mở bán suất nào” cho đến khi rạp mở bán`; `Tài khoản này là của một rạp. Bạn đăng nhập ở trang quản trị rạp nhé.`; hộp khóa `Trang bán vé và quầy ngừng bán ngay, trang quản trị của rạp chỉ còn xem được. Vé đã bán vẫn soát được; đơn đang chờ thanh toán vẫn trả được và ra vé.`; dải khóa ở Chi tiết `Trang bán vé hiện “Rạp tạm ngưng bán vé online”, trang quản trị chỉ còn xem được. Vé đã bán vẫn soát được.`; dải ở `cinema-admin` `Rạp đang bị khóa. Bạn vẫn xem được dữ liệu, soát vé và hoàn tiền cho khách; bán vé và sửa dữ liệu thì chưa được. Liên hệ chủ nền tảng để mở lại.`; lỗi ghi `Rạp đang bị khóa nên chưa làm được việc này. Bạn liên hệ chủ nền tảng nhé.`
- **Docker:** Testcontainers (Task 1–6) và Compose cần Docker. `docker info` lỗi ⇒ hỏi trước khi mở Docker Desktop. **Ổ dưới 8 GB (`df -k /`) ⇒ dừng, hỏi.** Không xóa container, image, volume, cache; không đụng container công việc. Sau Task 6 build lại image `core-api`, `booking-service`, `payment-mock` từ nhánh vá. Cuối kế hoạch `docker compose --profile apps stop`, không `down`.
- **Mật khẩu, khóa, token:** đọc từ `cinema-fe/scripts/seed-dev.example.env` và cấu hình `compose` của `cinema-be`; không in ra chat, log, ảnh, PR. **Không đọc hay grep thư mục `cinema-infra/secrets/`.** Khóa bí mật và mật khẩu tạm sinh lúc thử: che trong ảnh. Sai mật khẩu 5 lần/15 phút là bị khóa.
- **Dữ liệu thử:** rạp mới tên `Thử 7 …`, tên miền con `thu-7-<số>`, email `chu-rap@thu-7-<số>.example.com`. Không xóa được rạp, nên cuối kế hoạch khóa hết rạp `thu-7-*`. **Không khóa, không tạo lại khóa bí mật của Mây Xanh, Hải Đăng.** Nút vặn sự cố xong thì `Tắt hết`.
- **Kiểm trình duyệt:** `playwright-core` theo mục "Kiểm trên trình duyệt" ở `cinema-fe/CLAUDE.md`. Ảnh lưu `/Users/dungtran/Workspace/cdp-frontend/.playwright-mcp/7-tN-*.png` (không xóa thư mục đó).
- Sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md`.

## Review Focus

1. **Khóa rạp đúng lúc có tiền đang đi:** khách đang ở trang cổng, thu ngân vừa cầm tiền. Đơn và giỏ có trước lúc khóa phải xong và ra vé, không ai mất tiền mà không có vé. Pin ở Task 1 (`orderCreatedBeforeLockStillPaysAndShowsTicket`, `counterHoldTakenBeforeLockCanBePaid`).
2. **Tạo rạp mà mất phản hồi:** rạp đã có nhưng không ai thấy mật khẩu tạm của chủ rạp. Phải nhận ra và đưa thẳng tới cấp lại, không báo `đã có rạp dùng`. Pin ở Task 10 (`'tạo mất phản hồi mà rạp đã có: sang chi tiết và mời cấp lại mật khẩu tạm'`).
3. **Tạo lại khóa bí mật giữa chừng:** một dịch vụ không trả lời, hoặc webhook đang chờ gửi. Rạp vẫn phải nhận được tiền. Pin ở Task 5 (`failedRegenerateRestoresOldSecretOnBothSides`), Task 3 (`queuedWebhookIsSignedWithCurrentSecret`).
4. **Nút vặn bị lộ hoặc bị quên:** tắt công tắc thì sự cố lưu trong DB cũng không có tác dụng; hai người cùng sửa không ghi đè nhau; đang bật thì chủ nền tảng thấy. Pin ở Task 3 (`disabledChaosIgnoresSavedConfig`, `patchChangesOnlyGivenKnob`), Task 8 (`'đang bật sự cố thì nhãn trạng thái báo'`).
5. **Dịch vụ khác đang chết:** `booking-service` hoặc `payment-mock` tắt thì danh sách rạp vẫn mở được và nói rõ phần nào không có số. Pin ở Task 6 (`overviewSurvivesBookingAndPaymockDown`), Task 9 (`'đặt vé không trả lời: số vé là gạch, danh sách vẫn có'`).

---

### Task 1: Khóa rạp — ngừng bán và sửa, việc đang dở vẫn xong — *câu 1; Review Focus 1*

**Files:**
- Modify `common/src/main/java/com/cinema/common/tenant/{TenantFilter,ResolvedTenant}.java`, `core-api/src/main/java/com/cinema/core/tenant/CoreTenantResolver.java`, `core-api/src/main/java/com/cinema/core/publicapi/PublicCatalogController.java`, `booking-service/src/main/java/com/cinema/booking/{tenant/BookingTenantResolver,hold/HoldService,order/OrderService}.java`
- Create `core-api/src/main/java/com/cinema/core/tenant/LockedTenantInterceptor.java`
- Test: create `core-api/src/test/java/com/cinema/core/LockedTenantApiTest.java`, `booking-service/src/test/java/com/cinema/booking/LockedTenantTest.java`; modify `TenantFilterTest.java`, `PublicCatalogApiTest.java`, `CoreTenantResolverCacheTest.java`

**Interfaces:**
- `TenantFilter` thôi chặn theo trạng thái; `ResolvedTenant(UUID id, String slug)` bỏ `status` (bản nhớ 10–30 giây, không còn ai đọc).
- `GET /public/tenant` thêm `boolean locked`; `onlineSalesEnabled` trả `false` khi rạp bị khóa. `SettingsView` vẫn trả cờ thật.
- `LockedTenantInterceptor` (đăng ký bằng `WebMvcConfigurer`) cho `/api/v1/core/admin/**`: phương thức khác `GET`, `HEAD` mà `tenant.status = 'LOCKED'` ⇒ `409 TENANT_LOCKED`, câu ở Global Constraints. Đọc thẳng DB. `/auth/**`, `/me/password`, `/platform/**` không bị chặn.
- `HoldService.requireOnSale`: rạp khóa ⇒ khách online `409 ONLINE_SALES_PAUSED` (`onlineSalesPaused()` có sẵn), quầy `409 TENANT_LOCKED` cùng câu. Áp dụng cho giữ mới và thêm ghế; bỏ ghế, nhả ghế không đổi.
- `OrderService.reserve`: rạp khóa ⇒ `onlineSalesPaused()`, đứng cạnh kiểm `onlineSalesEnabled`, nên đơn đã có vẫn trả về như cũ.
- Không đổi: thu tiền của lượt giữ quầy còn hạn, webhook, đối soát, xem đơn, tra cứu, soát vé, hủy vé hoàn tiền.

- [ ] **Step 1: Test đỏ.**
  - `booking-service` `LockedTenantTest` (khóa bằng `PUT /internal/tenants/{id}`): `orderCreatedBeforeLockStillPaysAndShowsTicket` (tạo đơn, khóa, webhook `SUCCESS` ⇒ `GET /orders/{id}` 200, `PAID`, có vé; tra cứu 200); `lockedTenantRefusesNewOnlineHoldAndOrder` (cả hai `ONLINE_SALES_PAUSED`); `lockedTenantRefusesCounterHoldAndMoreSeats` (`TENANT_LOCKED`, 409); `counterHoldTakenBeforeLockCanBePaid`; `lockedTenantStillChecksInAndRefunds`; `customerCanCancelPendingOrderWhenLocked`; `unlockSellsAgain`.
  - `core-api` `LockedTenantApiTest`: `publicTenantShowsLockedAndPaused` (200, `locked` đúng, `onlineSalesEnabled` sai, có tên và màu); `staffCanReadButNotWrite` (`GET /admin/movies` 200; tạo phim, mở bán, sửa giá, tạo nhân viên, tải ảnh ⇒ 409 `TENANT_LOCKED`, DB không đổi); `lockTakesEffectForLiveToken` (token phát trước lúc khóa); `staffCanStillLoginAndChangePassword`; `platformAdminCanUnlock`; `otherTenantUnaffected`.
  - Đổi theo hành vi mới: `TenantFilterTest.lockedTenantBlocksPublicRequest` ⇒ bỏ; `PublicCatalogApiTest.lockedTenantPublicIs403` ⇒ bỏ, thay bằng `publicTenantShowsLockedAndPaused`. Ngoài hai test này, test cũ đỏ là lỗi.
- [ ] **Step 2:** `./mvnw -q -pl common,core-api,booking-service -am test -Dtest='LockedTenant*,TenantFilterTest,PublicCatalogApiTest,CoreTenantResolverCacheTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh.
- [ ] **Step 5:** Commit `Khóa rạp: ngừng bán và sửa ngay, đơn đang trả và vé đã bán vẫn dùng được`.

### Task 2: booking-service — số liệu cho chủ nền tảng

**Files:** Modify `booking-service/src/main/java/com/cinema/booking/admin/InternalStatsController.java`, `jobs/InvariantMetrics.java`; test: create `PlatformStatsApiTest.java`; modify `AdminReportApiTest.java`, `InternalSyncApiTest.java` (đang gọi đường dẫn cũ)

**Interfaces:**
- `GET /internal/stats/platform?from=&previousFrom=&previousTo=&since=` (đều `Instant`) **thay** `/internal/stats/tickets`:
  - `PlatformStats(List<TenantStats> tenants, long previousTickets, Payments payments, Stuck stuck)`
  - `TenantStats(UUID tenantId, long tickets, long revenue)`: vé chưa hủy của đơn có `paid_at >= from`; doanh thu là tổng `amount` của đơn `PAID` có `paid_at >= from`, cùng cách tính với `ReportController`.
  - `previousTickets`: vé chưa hủy có `paid_at` trong `[previousFrom, previousTo)`, mọi rạp.
  - `Payments(long failed, long total)`: bảng `payment` có `created_at >= since`; `total` là `SUCCESS` cộng `FAILED`. Khách tự hủy và giao dịch đang chờ không tính.
  - `Stuck(long refunds, long pendingOrders, long doubleSold, long missingTickets)`: số `InvariantMetrics` đo lần gần nhất, thêm hàm `InvariantMetrics.stuck()`; không truy vấn lại.

- [ ] **Step 1: Test đỏ.** `ticketsAndRevenuePerTenant` (hai rạp; đơn đã hủy hoàn tiền không tính; đơn tháng trước không tính); `previousTicketsStopAtSameMoment`; `paymentsCountOnlyFinishedOnes` (thành công, thất bại, khách hủy, đang chờ, quá 24 giờ); `stuckComesFromInvariants`; `requiresInternalToken`.
- [ ] **Step 2:** `./mvnw -q -pl booking-service -am test -Dtest='PlatformStatsApiTest,AdminReportApiTest,InternalSyncApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces. Dùng `JobsDb` như bản cũ vì đếm xuyên rạp.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh.
- [ ] **Step 5:** Commit `booking-service: số liệu theo rạp, thanh toán lỗi và đơn kẹt cho trang nền tảng`.

### Task 3: payment-mock — công tắc nút vặn, ký lúc gửi, ghi từng lần gửi — *câu 2; Review Focus 3, 4*

**Files:**
- Create `payment-mock/src/main/resources/db/migration/V3__webhook_tries.sql`, `payment-mock/src/main/java/com/cinema/paymock/webhook/{WebhookTry,RecentPayments}.java`, `payment-mock/src/main/java/com/cinema/paymock/InternalStatsController.java`
- Modify `chaos/{ChaosConfig,ChaosController,ChaosRepository}.java`, `config/PaymockConfig.java`, `webhook/WebhookDispatcher.java`, `application{,-local,-compose}.yml`, `src/test/resources/application-test.yml`, `deploy/values/{k3d,gcp}/payment-mock.yaml`, `deploy/test-render.sh`
- Test: create `ChaosDisabledTest.java`, `RecentPaymentsTest.java`; modify `ChaosTest.java`, `WebhookDispatcherTest.java`, `support/{PaymockTestBase,WebhookReceiver}.java`

**Interfaces:**
- `paymock.chaos-enabled` mặc định `false`. Bật ở `local`, `compose`, `k3d`, `gcp`; hai file values ghi `CHẾ ĐỘ THÍ NGHIỆM … TẮT KHI BÁN` như `simulate-enabled`. Tắt ⇒ mọi đường dẫn `/admin/**` trả 404 và không hỏi mật khẩu; `ChaosRepository.get()` trả `ChaosConfig.OFF`, không đọc DB.
- `PATCH /admin/api/chaos` nhận một phần `ChaosConfig`, trường không gửi thì giữ; `GET`, `PUT` giữ nguyên cho `experiments/lib/chaos.sh`. **Bỏ `POST /admin/chaos`**: form không có mã chống giả mạo, trang khác gửi hộ được bằng mật khẩu trình duyệt đang nhớ. `PATCH`, `PUT` chỉ nhận JSON nên trình duyệt chặn lời gọi từ trang khác.
- V3: `webhook_delivery` thêm `tries jsonb not null default '[]'`. Mỗi lần gửi thêm một `WebhookTry(Instant at, Integer status, String result)`; `result` là `result` hoặc `code` trong thân trả lời của bên nhận, không gọi được thì `status` trống và `result` là tên lỗi. Đọc tối đa 2 KB thân trả lời.
- `WebhookDispatcher` ký `payload` bằng khóa hiện tại của merchant lúc gửi. Bản cố tình ký sai (cột `signature` bắt đầu bằng `bad-`) gửi nguyên như cũ.
- `GET /admin/api/payments` ⇒ 20 giao dịch mới nhất: `RecentPayment(String id, Instant createdAt, Instant finishedAt, String merchantName, String orderCode, long amount, String status, List<Delivery> deliveries)`, `Delivery(String status, Instant nextAttemptAt, boolean badSignature, List<WebhookTry> tries)`; `finishedAt` trống khi còn `PENDING`.
- `GET /internal/stats` ⇒ `PaymockStats(String chaosUrl, boolean chaosOn, Map<String, Webhooks> webhooks)`; `chaosUrl` = `${public-base-url}/admin/chaos`, trống khi công tắc tắt; `Webhooks(long sent, long total)` theo mã merchant trong 24 giờ, `total` là `SENT + FAILED + DROPPED`.

- [ ] **Step 1: Test đỏ.**
  - `ChaosDisabledTest` (`paymock.chaos-enabled=false`): `adminPathsAre404WithoutPasswordPrompt` (không có header `WWW-Authenticate`); `disabledChaosIgnoresSavedConfig` (`OwnerSql` đặt thất bại 100%, mất webhook ⇒ giao dịch vẫn `SUCCESS`, webhook vẫn tới); `statsHideChaosUrl`.
  - `ChaosTest`: `patchChangesOnlyGivenKnob`; `patchRejectsOutOfRange`; `formPostIsGone` (405); `chaosApiRequiresBasicAuth` thêm `PATCH` và `/admin/api/payments`.
  - `WebhookDispatcherTest`: `queuedWebhookIsSignedWithCurrentSecret` (trễ 5 giây, đổi khóa merchant, tới giờ gửi ⇒ chữ ký đúng khóa mới); `badSignatureStaysBadAfterSecretChange`; `everyTryIsRecorded` (500, 500, 200 ⇒ ba lần, đúng giờ và mã); `duplicateReplyIsKept`; `unreachableReceiverIsRecordedWithoutStatus`; `hugeReplyIsCut`.
  - `RecentPaymentsTest`: thứ tự mới trước, tối đa 20, giao dịch chưa trả, webhook bị bỏ. `webhookRatePerMerchant`; `statsRequireInternalToken`.
  - `PaymockTestBase` đặt lại sự cố bằng `OwnerSql` thay cho lời gọi API, để chạy được cả khi công tắc tắt. `WebhookReceiver` thêm cách đặt thân trả lời.
- [ ] **Step 2:** `./mvnw -q -pl payment-mock -am test` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh. `deploy/test-render.sh` thêm hai kiểm (`chaos-enabled` có ở bản render k3d, gcp; `values/payment-mock.yaml` chung không bật), chạy `ENV=k3d` và `ENV=gcp` ⇒ không có dòng `SAI`.
- [ ] **Step 5:** Commit `payment-mock: công tắc nút vặn sự cố, ký webhook lúc gửi, ghi lại từng lần gửi`.

### Task 4: payment-mock — trang Nút vặn sự cố; chặn từ internet — *câu 2*

**Files:**
- Modify `payment-mock/src/main/resources/templates/chaos.html`, `static/assets/README.md`, `chaos/ChaosController.java`, `application{,-local,-compose}.yml`, `deploy/values/{k3d,gcp}/payment-mock.yaml`
- Create `static/assets/{admin.css,platform.css,chaos.js}` (hai CSS chép nguyên từ `cinema-fe/docs/design/screens/source/`)
- `cinema-infra` (PR riêng, nhánh `docs/nut-van-su-co-access`): `gcp/CLOUDFLARE.md`, `gcp/RUNBOOK.md`
- Test: modify `ChaosTest.java`

**Interfaces:**
- Consumes: `GET/PATCH /admin/api/chaos`, `GET /admin/api/payments` (Task 3).
- `paymock.platform-base-url` ⇒ link `Về quản trị nền tảng`: `http://localhost:4202`, `http://platform.cinema.localhost:8088`, `https://platform.DOMAIN`; trống thì ẩn link.
- Trang theo `d5-Chaos`, nền tối, class `kx`. Thả nút kéo, bấm `+`, `−` hoặc gạt công tắc là gửi `PATCH` đúng trường đó; lỗi thì trả nút về chỗ cũ và báo. `Tắt hết` gửi `PUT` cấu hình trống. Hỏi lại cấu hình và bảng mỗi 3 giây, tab ẩn thì dừng; nút đang kéo thì không bị kéo về.
- Giá trị ngoài thang (E7 đặt trễ 960.000 ms) hiện đúng số thật, thanh kéo đứng ở cuối; chưa ai đụng thì không gửi gì.
- Cột `Kết quả`: `PENDING` `Chờ khách trả`; `SUCCESS` chưa lần nào gửi được `Chờ webhook`, gửi được `Thành công`; `FAILED` `Thất bại`; `CANCELLED` `Khách hủy`; `REFUNDED` `Đã hoàn tiền`.
- Chip mỗi lần gửi: `#${n} +${ms} ms` (từ một phút trở lên thì `+${phút} phút`) ` · ${mã}`, rồi giải thích: `DUPLICATE` `trùng, đã bỏ qua` (`is-dup`); `STALE` `đến sau, đã bỏ qua` (`is-dup`); `NEEDS_REFUND` `hết ghế, hoàn tiền`; ký sai `sai chữ ký` (`is-bad`); mã khác 2xx `bị từ chối` (`is-bad`); không gọi được `không trả lời` (`is-bad`). Đang chờ `hẹn gửi lúc ${giờ}`; bị bỏ `không gửi`.
- `chaos.js` dựng bảng bằng `textContent`, không ghép chuỗi HTML: tên rạp do người ngoài đặt.
- `CLOUDFLARE.md` thêm bước: Access → Self-hosted, `pay.<domain>` đường dẫn `admin`, policy theo email của bạn. Kiểm: mở `https://pay.<domain>/admin/chaos` ở cửa sổ ẩn danh phải gặp trang đăng nhập Access, còn `https://pay.<domain>/pay/x` thì không. `RUNBOOK.md` thêm mục `Trước khi bán`: tắt `chaos-enabled`, `simulate-enabled`, gỡ `exempt-cidrs`. k6 đi đường nội bộ nên không vướng Access.

- [ ] **Step 1: Test đỏ.** `ChaosTest`: `chaosPageFollowsDesign` (có sáu tiêu đề nút, `mã 400`, link nền tảng, nạp `/assets/chaos.js`); `chaosPageHidesPlatformLinkWhenBlank`.
- [ ] **Step 2:** `./mvnw -q -pl payment-mock -am test -Dtest=ChaosTest -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS. Build image `payment-mock`, chạy Compose. **Trình duyệt** 1440×920: so `nut-van-su-co.desktop.png`; bật từng sự cố rồi trả tiền một đơn thật, bảng hiện đúng chip; merchant tên `<img src=x onerror=alert(1)>` hiện thành chữ; `chaos.sh set '{"webhookDelayMs":960000}'` lúc trang đang mở ⇒ trang hiện 960.000 và 10 giây sau `chaos.sh get` vẫn 960.000; chỉ dùng bàn phím; `Tắt hết`.
- [ ] **Step 5:** Commit `payment-mock: trang Nút vặn sự cố theo thiết kế`. Mở PR ở `cinema-infra`: `CLOUDFLARE: đặt trang nút vặn sự cố sau Access`.

### Task 5: core-api — tạo rạp bằng mật khẩu tạm, cấp lại cho chủ rạp, logo, khóa bí mật — *câu 3; Review Focus 3*

**Files:**
- Create `core-api/src/main/java/com/cinema/core/auth/TempPasswords.java`, `core-api/src/main/java/com/cinema/core/staff/OwnerService.java`, `core-api/src/main/java/com/cinema/core/tenant/CreatedTenant.java`
- Modify `tenant/{PlatformTenantController,TenantService,CreateTenantRequest,MerchantView,SlugRules}.java`, `staff/StaffService.java`, `auth/AuthService.java`, `media/MediaService.java`
- Test: modify `PlatformTenantApiTest.java`, `SlugRulesTest.java`, `PasswordApiTest.java`, `support/{RecordingBookingSync,RecordingPaymockSync}.java`

**Interfaces:**
- `TempPasswords`: `String next()`, `Instant expiry()`, chuyển từ `StaffService`; hai nơi dùng chung.
- `POST /platform/tenants`: `ownerPassword` không gửi ⇒ sinh mật khẩu tạm; có gửi ⇒ như cũ (`seed-dev`, `smoke.sh`, `experiments` đang dùng). Trả `CreatedTenant(@JsonUnwrapped TenantView tenant, IssuedStaff owner)`, `Cache-Control: no-store`. Tên rạp, tên chủ rạp cắt khoảng trắng, ≤ 80. Trùng email kể cả hai lời tạo song song ⇒ 400 `fields.ownerEmail`, không 500.
- `SlugRules.RESERVED` thêm `ws`, `mail`.
- `POST /platform/tenants/{id}/owners/{userId}/temp-password` ⇒ `IssuedStaff`, `no-store`; không phải chủ rạp của rạp đó ⇒ 404; đang khóa ⇒ 409 `STAFF_LOCKED`; thu hồi mọi phiên, xóa số lần gõ sai. `OwnerService`: `List<StaffView> owners(UUID tenantId)`, `IssuedStaff reissue(UUID tenantId, UUID userId)`.
- `TEMP_PASSWORD_EXPIRED` của chủ rạp ⇒ `Mật khẩu tạm đã hết hạn. Bạn nhờ chủ nền tảng cấp lại nhé.`; nhân viên giữ câu cũ.
- `POST /platform/tenants/{id}/logo` (multipart `file`) ⇒ `TenantView`; `MediaService.store(UUID tenantId, String contentType, byte[] bytes)` dùng chung, bản cũ gọi vào bản này sau khi kiểm vai trò.
- `PUT /platform/tenants/{id}/merchant`: `MerchantView.secret` chỉ có khi `regenerateSecret = true`, còn lại `null`; `no-store`. `regenerateSecret = false` là đồng bộ lại khóa đang có.
- `setMerchant` khóa dòng `tenant` trước khi đọc, để không đan vào lúc chủ rạp lưu Cài đặt (lần lưu đó cũng đẩy khóa sang `booking-service`). Một dịch vụ lỗi ⇒ đẩy lại khóa cũ cho cả `payment-mock` lẫn `booking-service`, bỏ qua lỗi của lần đẩy lại, rồi trả `502 SYNC_FAILED`; DB giữ khóa cũ.
- Khóa, mở rạp ghi một dòng log có id người làm, id rạp, trạng thái mới.

- [ ] **Step 1: Test đỏ.** `createWithoutPasswordGivesOwnerTempPassword` (201, `no-store`, `id` và `slug` vẫn ở ngoài cùng, đăng nhập được, `mustChangePassword`; `GET /platform/tenants` không chứa mật khẩu); `createWithPasswordStillWorks` (`owner.tempPassword` trống); `duplicateOwnerEmailRaceIsValidationError`; `wsAndMailAreReserved`; `reissueOwnerPasswordKillsOldSessions`; `cannotReissueForStaffOrOtherTenantOwner` (404); `expiredOwnerPasswordPointsToPlatform`; `platformUploadsLogoForTenant` (ảnh mở được ở `/public/media`, `logoUrl` đổi; SVG ⇒ 400); `resyncDoesNotReturnSecret`; `failedRegenerateRestoresOldSecretOnBothSides` (lỗi ở `booking-service`, và lỗi ở `payment-mock`); `regenerateDoesNotInterleaveWithSettings` (giữ khóa dòng `tenant` bằng `ownerTx()`, hai lời gọi song song ⇒ khóa ở ba nơi giống nhau); `tenantOwnerCannotCallPlatform` cho từng endpoint mới.
- [ ] **Step 2:** `./mvnw -q -pl core-api -am test -Dtest='PlatformTenantApiTest,SlugRulesTest,PasswordApiTest,StaffApiTest,MediaApiTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh.
- [ ] **Step 5:** Commit `core-api: tạo rạp bằng mật khẩu tạm, cấp lại cho chủ rạp, tải logo; khóa bí mật chỉ trả lúc tạo lại`.

### Task 6: core-api — tổng quan nền tảng, chi tiết rạp; PR — *Review Focus 5*

**Files:**
- Create `core-api/src/main/java/com/cinema/core/tenant/{PlatformOverview,PlatformOverviewService,TenantDetail}.java`, `core-api/src/main/java/com/cinema/core/sync/{PlatformStats,PaymockStats}.java`, `core-api/src/test/java/com/cinema/core/PlatformOverviewApiTest.java`
- Modify `tenant/{PlatformTenantController,TenantService,TenantView}.java`, `sync/{BookingSync,HttpBookingSync,PaymockSync,HttpPaymockSync}.java`, `support/Recording*Sync.java`, `HttpBookingSyncTest.java`

**Interfaces:**
- Consumes: Task 2, Task 3, `OwnerService` (Task 5).
- `BookingSync.platformStats(): PlatformStats` thay `ticketsThisMonth()`. Mốc theo giờ VN: `from` đầu tháng này, `previousFrom` đầu tháng trước, `previousTo` = `previousFrom` cộng thời gian đã trôi của tháng này nhưng không quá `from`, `since` = bây giờ trừ 24 giờ. `PaymockSync.stats(): PaymockStats`.
- `TenantView` thêm `Instant createdAt` ở cuối.
- `GET /api/v1/core/platform/overview` ⇒ `PlatformOverview(List<TenantView> tenants, Long previousTickets, Payments payments, Services services, Stuck stuck, Chaos chaos, Instant asOf)`; `Services(boolean booking, boolean payments)`; `Chaos(String url, boolean on)`.
  - Hai lời gọi nội bộ chạy song song, làm trước khi mở giao dịch. Dịch vụ nào không trả lời thì các trường của nó là `null` và cờ ở `services` là `false`; vẫn trả 200. Nút vặn tắt ⇒ `chaos` là `null`.
- `GET /api/v1/core/platform/tenants/{id}` ⇒ `TenantDetail(TenantView tenant, List<StaffView> owners, List<String> cinemas, long rooms, long seats, long accounts, Long revenueThisMonth, String merchantCode, Webhooks webhooks)`; không có ⇒ 404. `seats` là ghế không hỏng, ghế đôi tính một; `accounts` là tài khoản đang mở. **Không có khóa bí mật.**

- [ ] **Step 1: Test đỏ.** `overviewListsTenantsWithNumbers`; `overviewSurvivesBookingAndPaymockDown` (từng bên một, rồi cả hai: 200, danh sách đủ rạp, số là `null`); `previousMonthStopsAtSameMoment` (31/3 ⇒ không vượt cuối tháng 2; đồng hồ 00:30 giờ VN ngày 1); `detailCountsOnlyThatTenant` (hai rạp, ghế hỏng, tài khoản khóa); `detailNeverContainsSecret` (chuỗi khóa không có trong thân); `detailUnknownIs404`; `overviewAndDetailArePlatformOnly` (chủ rạp ⇒ 403); `tenantContextIsClearedAfterDetail` (gọi chi tiết rồi gọi danh sách trong cùng luồng, không lẫn rạp).
- [ ] **Step 2:** `./mvnw -q -pl core-api -am test -Dtest='PlatformOverviewApiTest,PlatformTenantApiTest,HttpBookingSyncTest' -Dsurefire.failIfNoSpecifiedTests=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `./mvnw -q -T 4 test` ⇒ xanh. Build ba image, `docker compose --profile apps up -d core-api booking-service payment-mock`, `smoke.sh` ⇒ PASS; `npm run seed:dev` ở `cinema-fe` chạy lại không lỗi.
- [ ] **Step 5:** Commit `core-api: tổng quan nền tảng và chi tiết rạp`. Review độc lập nhánh backend, sửa một lượt. Push, mở PR `Bước 7: khóa rạp đúng nghĩa, API nền tảng, nút vặn sự cố`. Ghi thứ tự triển khai `booking-service` → `payment-mock` → `core-api`, ba lần chạy riêng; `core-api` bản cũ gặp `booking-service` bản mới thì chỉ thiếu số vé ở danh sách rạp, nơi chưa có giao diện. cinema-be#31, #33 chưa triển khai nên lên cùng đợt. Không merge, không chờ duyệt mới làm Task 7.

### Task 7: cinema-fe — thư viện `@cinema/staff`

**Files:**
- Create `projects/staff/{eslint.config.js,tsconfig.lib.json,tsconfig.lib.prod.json,tsconfig.spec.json,ng-package.json,package.json}`, `projects/staff/src/public-api.ts`, `projects/staff/src/lib/{staff-app.ts,account-menu.ts,unsaved-dialog.ts,shop-host.ts}` + spec, `projects/ui/src/lib/platform-name.ts`
- Move (`git mv`, kèm spec) từ `projects/cinema-admin/src/app/`:
  - `core/{session.store,session-expired,page-load,session.fixture}.ts`
  - `shared/{poll,live-data,stale-banner,load-failure,unsaved-changes,unsure,fold,name-key,image-file}.ts`
  - `pages/login/*`, `pages/password/*`, `pages/staff/temp-password.ts`; `projects/cinema-admin/src/styles/admin.css` ⇒ `projects/staff/styles/admin.css`
- Modify `angular.json`, `tsconfig.json` (`@cinema/staff`), `package.json` (`test`), `cinema-admin` (import, `app.config.ts`, `core/staff.guard.ts`, `shell/admin-shell.*`, `pages/settings/settings.model.ts`), chỗ ghi `«Tên nền tảng»` ở `booking-web` và `login-art.ts`, `CLAUDE.md` (bảng Cấu trúc); ngoài repo `~/Workspace/cinema-booking/tools/check-fe.sh`

**Interfaces:**
- `STAFF_APP: InjectionToken<StaffApp>`:
  ```ts
  export interface StaffApp {
    /** Khóa storage của refresh token, cũng là tên khóa giữa các tab. */
    storageKey: string;
    /** Lý do không cho tài khoản này vào app; phiên vừa tạo bị thu hồi ngay. */
    refuse(user: StaffUser): string | null;
    landing(tiep: unknown, roles: StaffRole[]): string;
    loginSub: string;
    /** Danh sách vai trò ở màn Đăng nhập; trống thì không có khung đó. */
    loginHomes: { icon: IconName; role: string; home: string }[];
  }
  ```
  `cinema-admin` cung cấp `storageKey: 'cb-admin-refresh'` (giữ khóa cũ để người đang đăng nhập không bị ra), câu từ chối `NOT_STAFF` như cũ, `landing` và danh sách vai trò như cũ.
- Lib xuất `SessionStore`, `SessionExpiredComponent`, `pageLoadFailed`, `internalPath`, `passwordGuard`, `LoginPage`, `PasswordPage`, `LiveData`, `pollWhileVisible`, `StaleBannerComponent`, `loadFailure`, `UnsavedChanges`, `unsavedGuard`, `TempPasswordComponent`, `checkImage` và các luật ảnh, `attempt`, `unsure`, `why`, `fold`, `tidy`.
- `app-account-menu`: input `name: string`, `role: string`; output `logout`; tách từ `AdminShell` nguyên hành vi Esc, bấm ngoài, trả focus. `app-unsaved-dialog`: hộp hỏi thay đổi chưa lưu, tách từ `AdminShell`.
- `shopHost(slug: string, host: string): string` chuyển từ `settings.model.ts`, nhận thêm `platform.<miền>` và `localhost:4202`. `PRESETS` chuyển cùng.
- `PLATFORM_NAME = '«Tên nền tảng»'` ở `@cinema/ui` (câu 4).

- [ ] **Step 1: Test đỏ.** Spec cũ đi theo file, chỉ đổi import. Test mới: `session.store.spec.ts` `'app từ chối tài khoản: thu hồi phiên vừa tạo, báo lý do của app'`, `'mỗi app một khóa storage'`; `login.page.spec.ts` `'không có danh sách vai trò thì không vẽ khung'`; `account-menu.spec.ts` (Esc, bấm ngoài, focus); `shop-host.spec.ts`: `admin.x.vn`, `platform.x.vn`, `platform.cinema.localhost:8088`, `localhost:4201`, `localhost:4202`, host lạ.
- [ ] **Step 2:** `npx ng test staff --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Chuyển file và viết theo Interfaces. Không đổi hành vi, chữ, DOM của `cinema-admin`.
- [ ] **Step 4:** `check-fe.sh` ⇒ xanh; tổng số test `cinema-admin` + `staff` không ít hơn số của `cinema-admin` trước khi chuyển. **Trình duyệt:** đăng nhập từ trước khi chuyển vẫn còn phiên; đăng nhập, đổi mật khẩu, menu tài khoản, hộp chưa lưu ở `cinema-admin` y như cũ.
- [ ] **Step 5:** Commit `staff: thư viện dùng chung cho hai trang quản trị (phiên, đăng nhập, tự làm mới, mật khẩu tạm)`.

### Task 8: platform-admin — đăng nhập, khung, nhãn tình trạng — *Review Focus 4*

**Files:**
- Create `projects/api-client/src/lib/{platform.api.ts,platform.spec.ts}`, `projects/platform-admin/src/styles/platform.css` (chép phần `.pf*` của nguồn), `projects/platform-admin/src/app/{core/platform.guard.ts,core/platform-app.ts,core/platform-data.ts,shell/platform-shell.ts,shell/platform-shell.html,shell/platform-shell.css,shell/system-status.ts,pages/offline.page.ts}` + spec
- Modify `projects/api-client/src/lib/models.ts`, `projects/api-client/src/public-api.ts`, `projects/platform-admin/src/{index.html,app/app.ts,app/app.html,app/app.config.ts,app/app.routes.ts}`, `angular.json` (styles)

**Interfaces:**
- `models.ts`: `PlatformTenant { id; name; slug; status: 'ACTIVE' | 'LOCKED'; logoUrl: string | null; brandColor: string | null; cinemaCount: number; ticketsThisMonth: number | null; createdAt: string }`; `PlatformOverview`, `PlatformTenantDetail` theo Task 6 (`owners: StaffMember[]`); `NewTenant { name; slug; ownerName; ownerEmail; brandColor: string | null }`; `CreatedTenant extends PlatformTenant { owner: IssuedStaff }`.
- `PlatformApi`: `overview()`, `tenant(id)`, `create(r: NewTenant): Observable<CreatedTenant>`, `uploadLogo(id, file)` (60 giây), `setStatus(id, status)`, `resyncMerchant(id)`, `regenerateSecret(id): Observable<{ merchantCode: string; secret: string }>`, `reissueOwnerPassword(id, userId): Observable<IssuedStaff>`; lời ghi 20 giây.
- `PLATFORM_APP: StaffApp`: `storageKey: 'cb-platform-refresh'`; từ chối tài khoản thuộc một rạp (`tenantId !== null`); `loginSub: 'Dành cho chủ nền tảng.'`; không có danh sách vai trò; `landing` ⇒ `tiep` hoặc `/rap`.
- `platformGuard`: mất mạng ⇒ `/mat-mang`, giữ địa chỉ; chưa đăng nhập ⇒ `/dang-nhap?tiep=`; phải đổi mật khẩu ⇒ `/doi-mat-khau?tiep=`.
- `PlatformData`: cung cấp ở `PlatformShell`, giữ một `LiveData<PlatformOverview>` 60 giây cho cả khung và các trang con.
- `systemStatus(o: PlatformOverview): { tone: Tone; icon: IconName; text: string }`, lấy dòng đúng đầu tiên: `Đặt vé không trả lời` (`danger`); `Cổng thanh toán không trả lời` (`danger`); `${n} ghế bán trùng` (`danger`); `${n} đơn thiếu vé` (`danger`); `${n} đơn kẹt hoàn tiền` (`warning`); `${n} đơn treo` (`warning`); `Đang bật sự cố` (`warning webhook`); `Hệ thống bình thường` (`success`). Chưa có số hoặc đang mất mạng thì không hiện nhãn. Không kiểm realtime; ghi vào PROGRESS.
- Menu: `Nút vặn sự cố` là link mở thẻ mới tới `chaos.url`, chỉ có khi `chaos` khác `null`; nhóm `Theo dõi` có `Grafana` tới `https://grafana.<miền>` suy từ `platform.<miền>`, ở `localhost` thì không có. Ô tìm: Enter ⇒ `/rap?tim=`; đang ở `/rap` thì lọc ngay khi gõ.

- [ ] **Step 1: Test đỏ.** `platform.spec.ts`: phương thức, đường dẫn, thân, quá giờ ⇒ `NETWORK`. `platform.guard.spec.ts`: bốn nhánh. `platform-app.spec.ts`: chủ rạp đăng nhập ⇒ từ chối đúng câu, phiên bị thu hồi. `system-status.spec.ts`: từng dòng và thứ tự ưu tiên; `'đang bật sự cố thì nhãn trạng thái báo'`. `platform-shell.spec.ts`: có và không có mục Nút vặn; `localhost` không có Grafana; `platform.x.vn` ⇒ `https://grafana.x.vn`; tìm từ trang khác.
- [ ] **Step 2:** `npx ng test platform-admin --watch=false; npx ng test api-client --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900 và 1024: khung so `danh-sach-rap.png` (thanh bên, thanh trên, màu tím); đăng nhập bằng tài khoản nền tảng, tài khoản chủ rạp, sai mật khẩu; F5; hết phiên; tương phản màu tím đạt AA.
- [ ] **Step 6:** `check-fe.sh`. Commit `platform-admin: đăng nhập, khung và nhãn tình trạng hệ thống`.

### Task 9: platform-admin — Danh sách rạp — *Review Focus 5*

**Files:** Create `projects/platform-admin/src/app/pages/tenants/{tenants.model.ts,tenants.model.spec.ts,tenants.page.ts,tenants.page.html,tenants.page.css,tenants.page.spec.ts}`, `projects/platform-admin/src/app/shared/tenant-mark.ts` + spec; modify `app.routes.ts`

**Interfaces:**
- `app-tenant-mark`: input `name: string`, `color: string | null`, `size: 'sm' | 'lg'`; hai chữ đầu (bỏ chữ `Rạp`), màu chữ là trắng hoặc `--ink` tùy bên nào tương phản hơn; rạp chưa có màu dùng nền trung tính.
- `cards(o: PlatformOverview): { active; tickets; payments }` ⇒ giá trị, ghi chú, chênh lệch đã định dạng. Tháng trước không có vé ⇒ không có chênh lệch, ghi `Tháng ${m} chưa có vé`. Chưa có giao dịch ⇒ `—`, `Chưa có giao dịch nào`. Không rạp nào khóa ⇒ `Không rạp nào bị khóa`. Dịch vụ không trả lời ⇒ `—`, `Dịch vụ đặt vé chưa trả lời`.
- `matches(t: PlatformTenant, query: string): boolean`: tên không phân biệt dấu, hoặc tên miền con. `?tim=` nằm ở địa chỉ.
- Thẻ Grafana: ở `localhost` không phải link, ghi `Grafana chỉ có trên cụm`.
- Không có rạp ⇒ `cb-empty-state` `Chưa có rạp nào` kèm nút `Tạo rạp mới`; tìm không ra ⇒ `Không có rạp nào khớp “${q}”`.

- [ ] **Step 1: Test đỏ.** Model: từng ghi chú ở trên; `0,8%` với 27/3.412; tăng, giảm, bằng; tháng 1 so với tháng 12; `matches('Hải Đăng', 'hai dang')`. Page: cột đúng thứ tự, `Xem` tới `/rap/:id`; `'đặt vé không trả lời: số vé là gạch, danh sách vẫn có'`; mất mạng giữ số cũ kèm dải báo; gõ tìm thì địa chỉ đổi, Back trả lại; trống; đang tải là khung xương; lỗi 500 có `Thử lại`.
- [ ] **Step 2:** `npx ng test platform-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: so `danh-sach-rap.png`; 1024 bảng cuộn trong khung; `docker compose stop booking-service` ⇒ trang vẫn mở, nhãn đổi, bật lại thì tự về; màu vàng chanh đọc được chữ viết tắt.
- [ ] **Step 6:** `check-fe.sh`. Commit `platform-admin: Danh sách rạp`.

### Task 10: platform-admin — Tạo rạp mới — *Review Focus 2*

**Files:** Create `projects/platform-admin/src/app/pages/tenant-new/{slug.ts,slug.spec.ts,tenant-new.page.ts,tenant-new.page.html,tenant-new.page.css,tenant-new.page.spec.ts}`; modify `app.routes.ts`, `shell/platform-shell.html` (đặt `app-unsaved-dialog`)

**Interfaces:**
- `slugProblem(slug: string, taken: readonly string[]): string | undefined` theo thứ tự trống ⇒ sai dạng ⇒ dành riêng ⇒ đã dùng, câu ở Global Constraints. Ô tự đổi chữ hoa thành chữ thường và bỏ khoảng trắng.
- Danh sách tên đã dùng lấy từ `PlatformData`. Chưa tải được thì không ghi `Còn trống`, chỉ ghi `Trang bán vé sẽ ở ${địa chỉ}`; server kiểm lần cuối (`SLUG_TAKEN`, `SLUG_RESERVED`, `SLUG_INVALID` ⇒ gắn vào ô).
- Trang có `Tên chủ rạp` cạnh `Email chủ rạp`; màu chọn sẵn ô đầu; logo kiểm bằng `checkImage` với `LOGO_RULE` ngay khi chọn, tải lên **sau** khi rạp đã tạo. `UnsavedChanges`, `unsavedGuard`.
- Tạo xong ⇒ hiện ngay `app-temp-password` (không chờ tải logo), đóng hộp ⇒ `/rap/:id`. Logo tải lỗi ⇒ toast giữ tới khi đóng: `Đã tạo rạp nhưng chưa tải được logo. Chủ rạp tải lại ở Cài đặt rạp nhé.`
- Mất phản hồi ⇒ hỏi lại `overview`: có rạp mang đúng tên miền con mà lúc bấm chưa có ⇒ sang `/rap/:id?cap-lai=1`, trang chi tiết mở hộp mời cấp lại mật khẩu tạm; chưa có ⇒ `${lý do} nên chưa tạo được. Bạn bấm lại nhé.`; không hỏi được ⇒ `Chưa rõ đã tạo chưa. Bạn xem lại Danh sách rạp trước khi bấm lần nữa.`

- [ ] **Step 1: Test đỏ.** `slug.spec.ts`: `''`, `ab`, 3 và 32 ký tự, 33, `-ab`, `ab-`, `Rap_A`, tám tên dành riêng, tên đã dùng, `rap-hai-dang`. Page: thân gửi đúng, không có `ownerPassword`; bấm hai lần ⇒ một POST; lỗi `fields.ownerEmail` gắn đúng ô; logo SVG bị từ chối; logo lỗi thì mật khẩu vẫn hiện; `'tạo mất phản hồi mà rạp đã có: sang chi tiết và mời cấp lại mật khẩu tạm'`; tên đã có từ trước mà mất phản hồi ⇒ không nhận nhầm rạp cũ; rời trang ⇒ hỏi; đóng hộp thì DOM không còn mật khẩu.
- [ ] **Step 2:** `npx ng test platform-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: so `tao-rap.png`, `tao-rap.ten-danh-rieng.png` (khác: có `Tên chủ rạp`, câu mật khẩu tạm); tạo rạp thật ⇒ `http://thu-7-1.localhost:4200` mở được, chủ rạp đăng nhập ở cổng 4201 và phải đổi mật khẩu; cắt phản hồi lúc tạo. Che mật khẩu trong ảnh.
- [ ] **Step 6:** `check-fe.sh`. Commit `platform-admin: Tạo rạp mới, kiểm tên miền con, mật khẩu tạm cho chủ rạp`.

### Task 11: platform-admin — Chi tiết rạp: thông tin, chủ rạp, merchant — *câu 3; Review Focus 3*

**Files:** Create `projects/platform-admin/src/app/pages/tenant/{tenant.model.ts,tenant.model.spec.ts,tenant.page.ts,tenant.page.html,tenant.page.css,tenant.page.spec.ts,merchant-card.ts,merchant-card.spec.ts,owner-list.ts,owner-list.spec.ts}`; modify `app.routes.ts`

**Interfaces:**
- `TenantPage`: `LiveData` khóa là id, 60 giây; 404 ⇒ `Không tìm thấy rạp này` kèm link về danh sách. Số không có ⇒ `—`. `Cụm rạp` ghi `${n} · ${tên, tên}`, quá 3 cụm thì `và ${n} cụm nữa`; chưa có ⇒ `Chưa có cụm nào`. Màu dùng `deriveBrand(hex, 'light')` cho nửa sau. `Mở trang bán vé` mở thẻ mới tới `shopHost`.
- `app-owner-list`: input `tenantId: string`, `owners: StaffMember[]`, `ask: boolean`; output `changed`. Mỗi chủ rạp một dòng `${tên} · ${email}`, thêm `Chờ đổi mật khẩu` khi đúng, nút `Cấp lại mật khẩu tạm` hỏi `Cấp lại mật khẩu cho ${tên}? Mật khẩu cũ và mọi phiên đang mở của người này hết dùng ngay.` rồi hiện `app-temp-password`. `ask` ⇒ mở sẵn hộp hỏi với câu đầu `Rạp đã được tạo nhưng chưa ai thấy mật khẩu tạm.` và xóa `cap-lai` khỏi địa chỉ.
- `app-merchant-card`: input `tenantId: string`, `code: string`, `webhooks: { sent: number; total: number } | null`; output `changed`.
  - Bình thường ô khóa ghi `••••••••••••••••` và `Khóa chỉ hiện một lần, ngay sau khi tạo lại.`
  - `Tạo lại khóa` hỏi `Tạo lại khóa bí mật? Khóa cũ ngừng hoạt động ngay. Giao dịch đang chờ vẫn được xử lý bằng khóa mới.` Xong ⇒ hiện khóa, có con mắt và nút sao chép, tự che sau 30 giây; rời trang thì mất hẳn.
  - `SYNC_FAILED` ⇒ dải `Chưa tạo lại được, khóa cũ vẫn dùng. Nếu rạp báo không thanh toán được thì bấm Đồng bộ lại.` kèm nút `Đồng bộ lại` (`resyncMerchant`). Mất phản hồi ⇒ cùng nút, câu `Chưa rõ đã tạo lại chưa. Bạn bấm Đồng bộ lại để ba nơi dùng cùng một khóa.`
  - Nhãn webhook: từ 99% `success`, từ 90% `warning`, dưới nữa `danger`; chưa có lần gửi nào thì không có nhãn; rê chuột ghi `24 giờ qua`.

- [ ] **Step 1: Test đỏ.** Model: tên cụm 0, 1, 3, 5; ngưỡng webhook; `99,6%`. Chủ rạp: hỏi rồi mới gửi; hiện mật khẩu một lần; `?cap-lai=1`; 409 `STAFF_LOCKED` hiện câu server. Merchant: khóa không có trong DOM lúc mở trang; hiện sau khi tạo lại, che sau 30 giây (đồng hồ giả), con mắt mở lại được; đổi sang rạp khác thì mất; `SYNC_FAILED`, mất phản hồi, đồng bộ lại; clipboard bị chặn. Page: 404; dịch vụ đặt vé chết ⇒ gạch.
- [ ] **Step 2:** `npx ng test platform-admin --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt** 1440×900: so `chi-tiet-rap.png` (khác: không có `Địa chỉ nhận webhook`); đặt trễ webhook 20 giây, trả tiền một đơn của `thu-7-1`, tạo lại khóa trước khi webhook gửi ⇒ đơn vẫn ra vé; `docker compose stop payment-mock` rồi tạo lại khóa ⇒ dải báo, bật lại, `Đồng bộ lại` ⇒ thanh toán được. Che khóa trong ảnh.
- [ ] **Step 6:** `check-fe.sh`. Commit `platform-admin: Chi tiết rạp, cấp lại mật khẩu chủ rạp, tạo lại khóa merchant`.

### Task 12: Khóa và mở rạp trên ba app — *câu 1*

**Files:**
- Create `projects/platform-admin/src/app/pages/tenant/lock-dialog.ts` + spec, `projects/cinema-admin/src/app/core/locked.interceptor.ts` + spec, `projects/cinema-admin/src/app/shared/locked-banner.ts` + spec
- Modify `projects/platform-admin/src/app/pages/tenant/tenant.page.{ts,html}`, `projects/api-client/src/lib/models.ts` (`TenantInfo.locked?: boolean`), `projects/cinema-admin/src/app/{core/rap.store.ts,app.config.ts,shell/admin-shell.html,pages/pos/pos.page.html}`, `projects/booking-web/src/app/{core/tenant.store.ts,core/tenant.guard.ts,pages/special/special.page.ts,shared/special-state.ts}` + spec

**Interfaces:**
- `app-lock-dialog`: input `tenant: PlatformTenant`; output `done`, `dismiss`. Phải gõ đúng tên miền con mới bấm được `Khóa rạp`; dán được; so khớp sau khi cắt khoảng trắng. `Mở khóa` không hỏi. Mất phản hồi hoặc `SYNC_FAILED` ⇒ đọc lại chi tiết: trạng thái đã đổi ⇒ coi là xong; chưa ⇒ `${lý do} nên chưa khóa được. Bạn bấm lại nhé.`
- `cinema-admin`: `RapStore.locked: Signal<boolean>`; interceptor gặp `TENANT_LOCKED` thì gọi `rap.refreshTenant()` rồi trả lỗi như cũ, nên màn đang mở vẫn báo câu của server; đang khóa thì hỏi lại rạp mỗi 60 giây để dải tự mất khi mở khóa. `app-locked-banner` đặt ở `AdminShell` và đầu màn Bán tại quầy; Soát vé không có vì vẫn làm việc bình thường. Không khóa từng nút.
- `booking-web`: bỏ trạng thái `locked` riêng ở `TenantStore`, `tenantGuard`, `SpecialPage`, `specialText` (server không còn trả 403). Rạp khóa đi đúng đường của tắt bán online: có logo, có `Tra cứu vé đã mua`. Chữ chung khi chưa biết tên rạp giữ nguyên.

- [ ] **Step 1: Test đỏ.** `lock-dialog.spec.ts`: gõ sai, gõ đúng, có khoảng trắng; bấm hai lần ⇒ một lời gọi; mất phản hồi mà đã khóa ⇒ xong. `locked.interceptor.spec.ts`: 409 `TENANT_LOCKED` ⇒ tải lại rạp một lần dù ba lời gọi cùng lỗi, lỗi vẫn tới nơi gọi; 409 khác ⇒ không tải. `admin-shell.spec.ts`, `pos.page.spec.ts`: có và không có dải; `'mở khóa thì dải tự mất trong 60 giây'`. `tenant.guard.spec.ts`: `'rạp bị khóa: chặn mua vé, vẫn cho tra cứu và mở vé'`. Test cũ về trạng thái `locked` ở `booking-web` bỏ theo; ngoài nhóm đó, test cũ đỏ là lỗi.
- [ ] **Step 2:** `npx ng test platform-admin --watch=false; npx ng test cinema-admin --watch=false; npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Lệnh Step 2 ⇒ PASS.
- [ ] **Step 5: Trình duyệt**, rạp `thu-7-1`: so `chi-tiet-rap.xac-nhan-khoa.png` (khác lời trong hộp); khóa lúc một khách đang ở trang cổng và thu ngân đang có ghế trong giỏ ⇒ cả hai trả xong, ra vé; khách khác thấy trang tạm ngưng có logo, tra cứu được vé; quầy không giữ thêm ghế được, thấy lý do; chủ rạp lưu Bảng giá ⇒ báo khóa, dải hiện; soát vé vẫn được; mở khóa ⇒ bán lại được.
- [ ] **Step 6:** `check-fe.sh`. Commit `Khóa rạp: hộp xác nhận ở nền tảng, dải báo ở trang quản trị, trang khách vẫn mở được vé`.

### Task 13: Vòng demo, ca biên, kiểm tổng, PR

**Files:** Modify `cinema-fe/PROGRESS.md`, `cinema-fe/CLAUDE.md` (route và tài khoản của `platform-admin`, thư viện `staff`, khóa rạp)

- [ ] **Step 1: Vòng demo** (backend thật, **không gọi API bằng tay**): chủ nền tảng tạo rạp `Thử 7` ⇒ chủ rạp đăng nhập bằng mật khẩu tạm, đổi mật khẩu ⇒ thêm cụm, phòng, giá, phim, suất, mở bán ⇒ khách mua online ⇒ Danh sách rạp tăng số vé ⇒ bật `Số lần gửi trùng` ×3 và `Độ trễ` 4.000 ms, khách khác mua ⇒ một vé, bảng giao dịch có ba lần gửi ⇒ `Tắt hết` ⇒ khóa rạp ⇒ soát vé đã bán ⇒ mở khóa.
- [ ] **Step 2: Ca biên:** tài khoản chủ rạp vào `platform-admin`, tài khoản nền tảng vào `cinema-admin`: đều bị từ chối đúng câu; hết phiên ở Chi tiết rạp rồi về đúng rạp; mất mạng ở ba màn; máy ở Los Angeles (`Tạo ngày`, tháng của thẻ số); công tắc nút vặn tắt ⇒ menu không có mục, `/admin/chaos` là 404; hai tab cùng khóa một rạp; chỉ dùng bàn phím; console không có lỗi ngoài các 4xx cố ý.
- [ ] **Step 3:** `PROGRESS.md`: tích bốn mục của bước 7 và `Trạng thái chung` của bước 6 sau khi soát đủ bảy trạng thái; ghi khác nguồn, bốn câu đã chốt, phần chưa kiểm, minor để sau.
- [ ] **Step 4:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ xanh, không vượt budget (chia phần chạy song song).
- [ ] **Step 5:** Commit `PROGRESS: bước 7 xong — platform-admin, khóa rạp, nút vặn sự cố trên backend thật`. Review độc lập cả nhánh FE, sửa Critical/Important một lượt theo TDD. Push, mở PR `Bước 7: platform-admin, khóa rạp, nút vặn sự cố` kèm quyết định và minor trong mục thu gọn. Xem CI một lần. Không merge.
- [ ] **Step 6:** `Tắt hết` sự cố, khóa các rạp `thu-7-*`, `docker compose --profile apps stop`, cập nhật HANDOFF. Tiếp theo: kế hoạch đưa ba app lên cụm (nginx, Helm, workflow, tên miền `platform.`), cụm bật muộn nhất 20/01/2027.
