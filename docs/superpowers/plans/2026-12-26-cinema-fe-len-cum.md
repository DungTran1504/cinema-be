# Đưa ba app giao diện lên cụm, cùng đợt với backend còn chờ — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Khách, rạp và chủ nền tảng dùng được cả hệ thống trên tên miền thật, chạy ở cụm Kubernetes trên GCP; mỗi app và mỗi dịch vụ triển khai riêng bằng tay, quay về bản cũ được.

**Architecture:**
- `cinema-fe`: mỗi app một image nginx chạy không cần root. CI tự build cả ba khi `main` đổi. Chart Helm riêng `cinema-web`, workflow `deploy` bấm tay, cùng khuôn với `cinema-be`.
- `cinema-be`, `cinema-infra`: sửa những chỗ chưa chạy được khi có giao diện và tên miền thật.
- Diễn tập trên k3d, nơi có dữ liệu cũ, để thử nâng cấp thật. Sau đó mới dựng cụm GCP, cụm này trống hoàn toàn.

**Tech Stack:** nginx 1.30 (`nginxinc/nginx-unprivileged`), Helm 4.3.3, Traefik 3.7 của k3s 1.37.3, GitHub Actions, GHCR, k3d, GCP, Cloudflare Tunnel và Access. Không thêm gói npm hay Maven.

**Spec:** `2026-12-17-cinema-fe-design.md` §2, §5.9; `2026-12-06-cinema-booking-design.md` §5, §6, §7.1, §12, §13, §17, §19. Dùng lại script của `plans/2026-12-07-cinema-cicd-gitops-k3d.md`, `plans/2026-12-08-cinema-gcp-cluster.md` và phần "Khi bắt đầu chạy thật" ở `cinema-plan5-STATUS.md`.

**Phạm vi:** 11 task. Task 1–6 viết code, Task 7 diễn tập trên k3d, Task 8–11 lên cụm thật. Thí nghiệm E3–E10 trên GCP vẫn thuộc kế hoạch 5, chạy sau Task 10.

**Bắt đầu khi:** hai PR code của bước 7 (`feat/buoc-7-nen-tang` ở `cinema-be` và `cinema-fe`) và PR `docs/nut-van-su-co-access` ở `cinema-infra` đã merge. Task 8 trở đi còn cần người dùng nói "lên cụm".

**Người dùng đổi hai điều ngày 29/12 (không khai thẻ thanh toán), thắng mọi chỗ khác trong kế hoạch này:**
- **Không dùng Cloudflare Access** (gói 0 đồng vẫn bắt khai thẻ). `platform`, `grafana`, `pay/admin` mở ra internet, chỉ có mật khẩu. Chạy `smoke-web.sh` với `ACCESS=0`. Bỏ A5; câu 2 không còn áp dụng.
- **Sao lưu lên Google Cloud Storage, không dùng R2** (cinema-infra#8). `gcp/up.sh` tự tạo kho và tài khoản dịch vụ `cinema-node`, không có khóa nào phải điền.

## Hiện trạng đã soát (26/12)

| Chỗ | Đang thế nào |
|---|---|
| Cụm GCP | **Chưa dựng.** Script đủ, chưa chạy lần nào. Máy chưa có `gcloud`, repo chưa có runner |
| Cụm k3d | Đang ở bản `0109ad9eba63` (16/12), trước mọi thay đổi backend của giao diện. Có dữ liệu thí nghiệm cũ. Theo HANDOFF 17/12, Task 7 Step 1 xem lại |
| Image backend | Bốn image tag `4419d8a692fd` (hết bước 6c) đã có trên GHCR. Bước 7 merge thì CI build thêm bộ mới |
| Image giao diện | Chưa có |

Vì vậy phần "nâng cấp có dữ liệu cũ" chỉ xảy ra trên k3d. Trên GCP, mọi migration chạy trên bảng trống, không khóa ai.

**Cập nhật 27/12, sau khi bước 7 merge** (cinema-be `1fb46d4`, cinema-fe `7188cc9`, cinema-infra `f657c4c`):
- Bước 7 đã mở `/assets` cho `payment-mock`, thêm công tắc `chaos-enabled`, viết phần Access của `/admin` (`CLOUDFLARE.md` mục 4) và mục `Trước khi bán` (`RUNBOOK.md` mục 6). Task 5, 6 chỉ làm phần còn thiếu.
- Thứ tự backend đổi theo mô tả cinema-be#36: `booking-service` → `payment-mock` → `core-api`.
- `booking-service` và `payment-mock` từ chối lời gọi nội bộ cũ hơn 4 giây (503 `CALL_EXPIRED`). Đồng hồ các nút lệch nhau quá 4 giây là không tạo, không khóa được rạp. Task 6 thêm phép kiểm đồng hồ.

**Lỗi tìm thấy khi đọc code, sửa trong kế hoạch này:**

| Lỗi | Hậu quả nếu cứ thế lên cụm | Task |
|---|---|---|
| `slugFromHost` trả `null` cho `may-xanh.cinema.localhost` | Trên k3d mọi rạp đều báo `không tìm thấy rạp` | 1 |
| Bản build production nạp CSS bằng `onload` viết trong HTML | Bật CSP chặt là trang mất hết định dạng | 1 |
| Khách mở trang từ trước lúc thay bản, bấm sang màn khác | Mã của màn đó không còn trên máy chủ, bấm không có phản ứng gì | 1 |
| Mật khẩu của `seed:dev` nằm công khai trong git | Nạp dữ liệu mẫu lên trang thật là ai cũng đăng nhập được `chu-rap@may-xanh…` | 1 |
| Ingress của `payment-mock` không mở `/assets` | Trang thanh toán trên cụm không có CSS | đã sửa ở cinema-be#36 |
| `smoke.sh` gửi `returnUrl` về `localhost:4200` | Lên GCP là đỏ ở bước 4, vì cụm thật chỉ nhận `https://<rạp>.<miền>/` | 5 |
| `chaos.sh` gọi `https://pay.<miền>/admin` | Đặt trang đó sau Access rồi thì E7 trên GCP dừng ngay (cinema-be#36 đã cho báo lỗi rõ), phải tự mở đường nối bằng tay | 5 |
| `runner-install.sh` chỉ phục vụ một repo, chạy cho repo thứ hai thì tưởng đã cài và bỏ qua | `cinema-fe` bấm deploy thì chờ mãi | 6 |
| `cinema-fe` mới chặn workflow của người đóng góp lần đầu | Gắn runner vào repo public như vậy là người lạ có thể chạy lệnh trên cụm | Việc của bạn A8 |

## Cần bạn chốt

**Đã chốt 26/12, cả bốn câu theo đề xuất** (người dùng: "Duyệt theo đề xuất"). Task 8 trở đi vẫn chờ người dùng nói "lên cụm".

1. **Lên cụm sớm hơn 11/01 nếu xong sớm (Task 8).** Đề xuất: **có, sớm nhất 05/01**, khi diễn tập k3d đạt và phần Cloudflare, GCP của bạn đã xong. Đường GCP chưa chạy lần nào nên cần ngày dự phòng, và tín dụng không dùng thì 10/02 cũng mất. Chạy từ 05/01 đến 03/02 ước 230–250 USD, so với khoảng 190 USD nếu lên đúng 11/01. Điều kiện: số dư tín dụng còn từ 270 USD. Ít hơn thì giữ 11/01 và tắt máy ban đêm.
2. **Trang quản trị nền tảng đặt sau Cloudflare Access (Task 6, 10).** Đề xuất: **có**, theo email của bạn, giống Grafana. Trang này chỉ mình bạn dùng mà tạo và khóa được mọi rạp. Giới hạn cần biết: Access chỉ che trang; API của nó vẫn gọi được qua tên miền khác nếu ai có mật khẩu của bạn. Trang quản trị rạp (`admin.<miền>`) để ngoài Access, vì nhân viên rạp phải vào được.
3. **Trang khách trong thời gian thử (Task 2).** Đề xuất: **mở công khai, chặn máy tìm kiếm**. Ai có link thì xem và đặt thử được, không có tiền thật; bạn thử trên điện thoại hay gửi link cho người khác đều dễ. Không đồng ý ⇒ đặt cả `*.<miền>` sau Access, thêm khoảng nửa task vì script kiểm phải đi đường khác.
4. **Tôi được tự làm tới đâu.** Đề xuất:
   - PR code của Task 1–6 và PR sửa lỗi: tự merge khi CI xanh và review độc lập sạch, như bạn đã dặn cho bước 7.
   - k3d trên máy bạn: tự triển khai.
   - Cụm thật: bạn nói "lên cụm" **một lần** thì tôi chạy hết Task 8–10, gồm tạo máy trên GCP, merge PR điền tên miền và bấm deploy từng phần. Xóa cụm, đổi chi phí hoặc triển khai thêm sau Task 10 thì hỏi lại.

   Không đồng ý ⇒ mỗi lần merge hoặc deploy tôi dừng chờ bạn.

**Quyết định kỹ thuật tự chọn:**
- **Ba image, ba release riêng** (spec §7.1), để sửa trang khách không đụng quầy đang bán. Tên image `ghcr.io/dungtran1504/cinema-fe-<app>`.
- **CI build cả ba app mỗi lần `main` đổi**, không dò app nào đổi như `cinema-be`: CI vốn đã build cả ba mỗi lần, đóng image chỉ thêm bước chép file. Triển khai vẫn chọn từng app.
- **Chart riêng `cinema-web`** trong `cinema-fe/deploy`, không dùng chung `cinema-service`: chart kia gắn với Spring (actuator, JVM, Secret).
- **Runner thứ hai trên node-1** cho `cinema-fe`, vì tài khoản cá nhân của GitHub không có runner dùng chung nhiều repo. Tốn thêm khoảng 200 MB RAM.
- **`style-src` có `'unsafe-inline'`**: Angular chèn style của component lúc chạy. Dùng nonce thì mỗi lượt phải sinh lại `index.html`, trong khi thứ cần chặn là script lạ, và script đã chặn hẳn.
- **Độ ưu tiên router viết rõ trong chart.** Cách Traefik xếp host cụ thể và host `*` khác nhau giữa các bản: 3.6.0 cho `*` thắng `admin`, còn 3.7.19 (bản trong k3s đang ghim) thì ngược lại.
- **Cụm thật bắt đầu trống**, rồi nạp hai rạp mẫu với mật khẩu sinh ngẫu nhiên; không chuyển dữ liệu thử ở máy bạn lên.
- **Chưa bật HSTS**, chỉ bật `Always Use HTTPS` ở Cloudflare, vì tên miền này có thể bị bỏ sau 08/02.

## Việc bạn phải tự bấm

Phần A nên xong trước **05/01**; A1 và A3 có thể mất vài ngày chờ nên làm trước. Chỗ nào ghi "mục n" là của `cinema-infra/gcp/CLOUDFLARE.md`.

**A. Trước khi dựng cụm**

| # | Việc | Ở đâu |
|---|---|---|
| A1 | Xem số dư, ngày hết tín dụng; hạn mức vCPU vùng `asia-southeast1` (cần 8, gói dùng thử thường chặn đúng ở 8), 4 IP ngoài, 180 GB đĩa. Bật Compute Engine API và IAP API. **Xong 27/12**, số liệu ở `cinema-len-cum-STATUS.md` | Google Cloud Console |
| A2 | Cài và đăng nhập: `brew install --cask gcloud-cli`, `gcloud auth login`, `gcloud config set project <id>` | Máy bạn |
| A3 | Mua tên miền (khoảng 1–2 USD năm đầu, **tắt tự gia hạn**), chuyển DNS về Cloudflare, chờ `Active`. Tên miền sẽ nằm công khai trong git | Mục 1 |
| A4 | Hai tunnel và tên miền của chúng (**tạo xong 29/12**); còn chép hai token vào `gcp.env` và xóa hai dòng `r2-backup.*` ở đó | Mục 2, 3 |
| A5 | **Bỏ 29/12**: không dùng Access | Mục 4 |
| A6 | Cài đặt trang: bật `Always Use HTTPS`; `Browser Cache TTL` = `Respect Existing Headers`; tắt Rocket Loader, Web Analytics tự chèn, Bot Fight Mode. **Xong 29/12** | Mục 6 |
| A7 | Sau khi Task 6 merge: điền `cinema-infra/secrets/gcp.env`, rồi **sinh lại hai mật khẩu đã lộ** bằng lệnh dưới | Máy bạn |
| A8 | `cinema-fe` → Settings → Actions → General → `Require approval for all external contributors` | GitHub |

```bash
cd ~/Workspace/cinema-booking/cinema-infra && scripts/rotate-secrets.sh secrets/gcp.env paymock-admin.PAYMOCK_ADMIN_PASSWORD core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD
```

A7 phải xong **trước lần khởi động đầu tiên** của `core-api`: tài khoản chủ nền tảng chỉ được tạo một lần, đổi Secret sau đó không đổi được mật khẩu. Script không in giá trị nào.

**B. Ngày dựng:** nói "lên cụm"; lấy hai token đăng ký runner (`cinema-be`, `cinema-fe` → Settings → Actions → Runners → New self-hosted runner) và dán khi script hỏi; đặt ba gói `cinema-fe-*` thành public nếu GitHub để private.

**C. Sau khi lên** (Task 10 gửi kèm link): mua vé bằng Safari trên iPhone và Chrome trên Android; quét vé bằng camera điện thoại ở `admin.<miền>/soat-ve`; in thử máy in nhiệt nếu có; đăng nhập `platform.<miền>` và Grafana.

**D. Trước 08/02** (tín dụng hết 10/02/2027): xóa tài nguyên theo `gcp/RUNBOOK.md` mục 7 (mở màn hình thanh toán kiểm lại đã hết phí).

**Chi phí:** tên miền 1–2 USD; GCP 55–60 USD mỗi tuần, trừ vào tín dụng; kho sao lưu cũng trừ vào tín dụng; Cloudflare, GitHub trong gói miễn phí.

## Mốc

| Khi nào | Việc |
|---|---|
| Sau khi bước 7 merge – 31/12 | Task 1–6: ba PR |
| 02/01 – 04/01 | Task 7: diễn tập k3d |
| Trước 05/01 | Việc A của bạn |
| 05/01 (câu 1) hoặc 11/01 | Task 8–9: dựng cụm, backend |
| 1–2 ngày sau | Task 10–11: giao diện, vòng demo, bàn giao |
| **20/01** | Muộn nhất. Tới lúc đó giao diện chưa sẵn sàng thì vẫn dựng cụm với backend (Task 8–9); thí nghiệm không cần giao diện (spec §5.9) |
| Tới 03/02 | Thí nghiệm của kế hoạch 5, rồi tắt máy |
| Trước 08/02 | Xóa tài nguyên GCP (tín dụng hết 10/02) |

## Đường vào

| Tên miền (`X` = `<miền>`, k3d: `cinema.localhost:8088`) | `/` | Đường dẫn khác | Access |
|---|---|---|---|
| `<rạp>.X`, `X` | `booking-web` | `/api/v1/core`, `/api/v1/booking`, `/ws` | không |
| `admin.X` | `cinema-admin` | như trên | không |
| `platform.X` | `platform-admin` | như trên | **có** |
| `pay.X` | trang khách báo `không tìm thấy rạp` | `/pay`, `/api/payments`, `/assets` | không |
| `pay.X/admin` | nút vặn sự cố | | **có** |
| `grafana.X` | Grafana ở VM4, tunnel riêng | | **có** |

- API và WebSocket cùng gốc với trang, không có CORS. Ingress của backend giữ nguyên, trừ `/assets` (Task 5).
- Rạp mới chạy được ngay nhờ `*.X` ở DNS, tunnel và ingress. **Dự phòng** nếu tunnel không nhận `*` (spec §19): khai từng tên `admin`, `platform`, `pay`, `<rạp>` trong tunnel. Khi đó mỗi rạp mới phải thêm tay một dòng, ghi ở `RUNBOOK.md`.
- Chứng chỉ miễn phí của Cloudflare phủ `X` và `*.X`, đúng một cấp.

## Thứ tự triển khai

**Nâng cấp cụm đang có dữ liệu** (k3d ở Task 7, và mọi lần sau này): mỗi dòng một lần chạy riêng, xong hẳn mới sang dòng sau.

| # | Triển khai | Vì sao đứng đây | Migration và khóa bảng |
|---|---|---|---|
| 1 | `booking-service` | `core-api` mới gọi API mới của nó; lên ngược thì mở bán và đổi trạng thái phim trả 502 (#31) | V3, V4, V6 thêm cột, khóa chớp mắt. V5, V7, V8, V9 tạo index: chặn ghi `orders`, riêng V7 đo được 132 ms với 100.000 đơn |
| 2 | `payment-mock` | `core-api` mới hỏi số liệu của nó. Bản cũ hơn cinema-be#24 chưa có API hủy giao dịch: giữa dòng 1 và 2 khách chưa tự hủy đơn được | V2 thêm cột; V3 thêm cột và ba index, có thể khóa chéo với khách đang trả tiền (bấm lại được) |
| 3 | `core-api` | Sau hai dịch vụ kia (#31, #33, #36) | V7 ghi lại cả bảng `refresh_token`; V6, V8, V9, V10 thêm cột |
| 4 | `realtime-gateway` | Không phụ thuộc ai; thay bản thì trình duyệt tự nối lại | không |
| 5 | `booking-web` → `cinema-admin` → `platform-admin` | Giao diện mới cần API mới. Trang khách trước, vì bản cũ không hiểu đơn đang hoàn tiền (#33) | không |

- Lúc thay bản 1 và 3, vài lượt có thể lỗi 500 rồi tự hết: pod cũ còn `select *` khi bảng thêm cột. Chọn lúc vắng.
- Chưa tạo nhân viên mới cho tới khi `core-api` thay hết pod cũ (#33).
- **Bấm tay sau bước 3:** phim đã ngừng chiếu từ trước mà còn suất mở bán thì mở trang Phim, lưu lại từng phim một lần (#31). Chỉ cần ở cụm có dữ liệu cũ.

**Cụm mới** (GCP): bốn dịch vụ backend chạy một lần, rồi ba app theo thứ tự dòng 5.

**Quay lui:** Actions → `deploy` → chọn đúng một phần, điền tag cũ. Deploy hỏng thì Helm tự quay về.
- Giao diện: quay về lúc nào cũng được, khoảng 10 giây.
- Backend: quay giao diện về trước, rồi `core-api`, rồi `booking-service`. Migration chỉ thêm nên bản cũ vẫn khởi động được trên DB mới (Task 7 thử thật).
- Trước khi lùi `booking-service` hoặc `core-api` qua #33: chờ hết đơn đang hoàn tiền (`booking_stuck_refunds` và số ở menu Đơn hàng về 0). Trước khi lùi qua #31: chuyển trạng thái phim cần chiếu lại trước.

## Chế độ thí nghiệm

`paymock.simulate-enabled`, `paymock.chaos-enabled`, `ratelimit.exempt-cidrs` **bật trên k3d và GCP tới hết thí nghiệm 03/02** (spec §10, câu 2 của bước 7). Khi đang bật, ai biết mã giao dịch cũng đánh dấu "đã trả" được; chấp nhận vì không có tiền thật. Mục `Trước khi bán` ở `RUNBOOK.md` tắt cả ba, thêm việc gỡ `X-Robots-Tag`.

## Global Constraints

- **Đã duyệt 26/12**, bốn câu trên theo đề xuất.
- **Nhánh:** `feat/len-cum` ở `cinema-fe` (Task 1–4, 1 PR), `cinema-be` (Task 5, 1 PR), `cinema-infra` (Task 6, 1 PR), cắt bằng `git fetch origin && git switch -c feat/len-cum --no-track origin/main`. Không worktree. Trước khi đổi nhánh xem `git branch --show-current` và `git status`: phiên khác có thể đang mở. Chỉ `git add` đúng file.
- **Git:** commit tiếng Việt, kết thúc `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. PR base `main`, kết thúc `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Merge theo câu 4.
- **Công cụ:** `export PATH="/opt/homebrew/bin:$HOME/.nvm/versions/node/v20.19.0/bin:$PATH"` ở đầu mỗi lệnh. `/usr/local/bin/helm` là 3.12.3, bản cần là 4.3.3 ở `/opt/homebrew/bin`. Script phải chạy được với bash 3.2 của macOS.
- **Cụm:** mọi lệnh `kubectl`, `helm` ghi rõ `--context k3d-cinema` hoặc `cinema-gcp`; máy còn context công việc (`cluster-a`, `cluster-b`, `minikube`), không đụng. Không `use-context`.
- **Bí mật:** không đọc, mở, grep thư mục `cinema-infra/secrets/`. Script được phép lấy đúng khóa nó cần bằng hàm `val`, không in ra; agent không chạy `cat`, `env`, `set -x` ở những script đó. Mật khẩu, token không vào log, ảnh, PR.
- **Docker:** `docker info` lỗi ⇒ hỏi trước khi mở Docker Desktop. Ổ dưới 12 GB trước Task 7, hoặc dưới 8 GB bất cứ lúc nào ⇒ dừng, hỏi. Không xóa image, container, volume có sẵn; image tự build trong kế hoạch này thì xóa theo ID được.
- **Phiên bản ghim:** `nginxinc/nginx-unprivileged:1.30.6-alpine-slim@sha256:5d8bb9437d74a600ec5dbf90c035451c724dc33eac8d3a71078f6f8612c345f6` (8,2 MB nén với amd64).
- **Giới hạn:** image chưa nén ≤ 40 MB; mỗi pod giao diện xin 10m CPU, 16 Mi RAM, trần 64 Mi. Số bản: k3d 1, GCP 2.
- Comment tiếng Việt, ít, ngắn. TDD: thấy test đỏ đúng lý do rồi mới viết. Kiểm trước commit: `cinema-fe` `~/Workspace/cinema-booking/tools/check-fe.sh`; script in `OK`/`SAI` như các script hiện có, có `SAI` thì thoát 1.
- Sau mỗi task cập nhật `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md`.

## Review Focus

1. **Khách đang mua vé đúng lúc thay bản giao diện:** bấm sang màn kế thì mã đã đổi. Trang phải tự tải lại đúng màn đó, ghế đang giữ còn nguyên. Pin ở Task 1 (`'mất chunk sau khi thay bản: tải lại đúng địa chỉ, một lần'`), Task 7 Step 7.
2. **Cloudflare nhớ nhầm:** một lần trả `index.html` cho đường dẫn `.js`, hoặc cho nhớ `index.html`, là khách gặp trang trắng hàng giờ. Pin ở Task 2 (`file có đuôi mà không có ⇒ 404 no-store`, `index.html ⇒ no-cache`), Task 10 Step 3.
3. **Vào nhầm app:** `admin.X` ra trang khách, hoặc `/api` trả HTML. Pin ở Task 3 (ưu tiên router), `smoke-web.sh` (Task 7, 10).
4. **CSP chặn nhầm thứ đang dùng:** CSS, sơ đồ ghế realtime trên Safari, poster, lưu ảnh vé, camera soát vé. Pin ở Task 2 (`không có script hay onload trong HTML`), Task 7 Step 7 (0 vi phạm trên cả vòng demo).
5. **Tài khoản có mật khẩu công khai lọt lên trang thật:** qua nạp dữ liệu mẫu hoặc qua `smoke.sh`. Pin ở Task 1 (`'mật khẩu mẫu chỉ dùng cho máy mình'`), Task 5 (mật khẩu ngẫu nhiên, khóa rạp thử sau khi kiểm).

---

### Task 1: cinema-fe — bốn chỗ chưa chạy được trên cụm — *Review Focus 1, 5*

**Files:**
- Modify `projects/api-client/src/lib/tenant.ts`, `angular.json`, `projects/staff/src/lib/page-load.ts`, `projects/booking-web/src/app/app.config.ts`, `projects/ui/src/public-api.ts`, `scripts/{seed-data,seed-dev}.mjs`
- Create `projects/ui/src/lib/chunk-error.ts`, `projects/booking-web/src/app/core/page-load.ts`
- Test: modify `tenant.spec.ts`, `scripts/seed-data.test.mjs`; create `chunk-error.spec.ts`, `projects/booking-web/src/app/core/page-load.spec.ts`

**Interfaces:**
- `slugFromHost`: tên có từ ba nhãn trở lên thì lấy nhãn đầu, kể cả khi kết thúc bằng `.localhost`. Tên dành riêng và luật ký tự giữ nguyên.
- `isChunkLoadError(error: unknown): boolean` ở `@cinema/ui`, chuyển biểu thức `LOAD_FAILED` từ `staff/page-load.ts` sang; `staff` dùng lại, hành vi không đổi.
- `pageLoadFailed(e: NavigationError): void` ở `booking-web`, gắn bằng `withNavigationErrorHandler`. Đang có mạng và chưa tải lại địa chỉ này trong 60 giây (`sessionStorage['cb-reload']` = `{url, at}`) ⇒ gọi `REDIRECT(e.url)` có sẵn ở `shared/redirect.ts`. Còn lại ⇒ toast `Chưa mở được trang này. Bạn kiểm tra mạng rồi bấm lại, hoặc tải lại trang nhé.`
- `angular.json`, cấu hình `production` của ba app: `"optimization": { "scripts": true, "styles": { "minify": true, "inlineCritical": false }, "fonts": true }`.
- `assertSeedTarget(coreUrl: string, staffPassword: string, examplePassword: string): void` ở `seed-data.mjs`: máy chủ khác `localhost`, `127.0.0.1`, `*.localhost` mà dùng mật khẩu mẫu ⇒ ném lỗi. `seed-dev.mjs` gọi trước lời gọi API đầu tiên, đọc mật khẩu mẫu từ `seed-dev.example.env`.

- [ ] **Step 1: Test đỏ.**
  ```ts
  // tenant.spec.ts
  expect(slugFromHost('may-xanh.cinema.localhost')).toBe('may-xanh');
  for (const h of ['admin.cinema.localhost', 'platform.cinema.localhost', 'pay.cinema.localhost', 'a.b.localhost']) expect(slugFromHost(h)).toBeNull();
  ```
  - `page-load.spec.ts`: `'mất chunk sau khi thay bản: tải lại đúng địa chỉ, một lần'` (lần đầu `REDIRECT('/suat/1/thanh-toan')`, lần hai trong 60 giây chỉ có toast); `'mất mạng thì báo, không tải lại'` (`navigator.onLine` là `false`); `'lỗi khác thì không đụng'`; `'sessionStorage bị chặn thì chỉ báo'` (không có chỗ nhớ thì không tự tải lại, tránh lặp mãi).
  - `chunk-error.spec.ts`: ba câu lỗi của Chrome, Firefox, Safari đang có trong `cinema-admin/src/app/core/page-load.spec.ts`; một lỗi mạng thường ⇒ `false`.
  - `seed-data.test.mjs`: `'mật khẩu mẫu chỉ dùng cho máy mình'`: `https://admin.x.vn` với mật khẩu mẫu ⇒ ném; mật khẩu khác ⇒ qua; `http://admin.cinema.localhost:8088` với mật khẩu mẫu ⇒ qua.
- [ ] **Step 2:** `npx ng test api-client --watch=false && npx ng test booking-web --watch=false && npx ng test ui --watch=false && npm run test:scripts` ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `tools/check-fe.sh` ⇒ `KIỂM ĐỦ: XANH`. `npm run build` ⇒ xong, `grep -c 'onload=' dist/*/browser/index.html` ⇒ cả ba là 0.
- [ ] **Step 5:** Commit `Chuẩn bị lên cụm: nhận tên rạp trên k3d, tự tải lại khi thay bản, chặn mật khẩu mẫu ra trang thật`.

### Task 2: cinema-fe — image nginx cho ba app — *Review Focus 2, 4; câu 3*

**Files:**
- Create `deploy/Dockerfile`, `deploy/nginx/{nginx.conf,security-headers.conf}`, `deploy/nginx/permissions/{booking-web,cinema-admin,platform-admin}.conf`, `deploy/build-image.sh`, `deploy/test-image.sh`, `.dockerignore`

**Interfaces:**
- `deploy/build-image.sh <app> <image:tag> [--push]`: lấy `dist/<app>/browser` (bản production; có file `.map` thì dừng), chép sang thư mục tạm, nén sẵn `gzip -9 -k` cho `html js css svg`, rồi build. Không `--push` ⇒ kiến trúc của máy, nạp vào Docker. `--push` ⇒ `linux/amd64,linux/arm64` bằng `docker buildx`, đẩy thẳng. Dockerfile chỉ có `COPY`, không `RUN`, nên không cần giả lập kiến trúc. Nhãn `org.opencontainers.image.source` trỏ repo.
- nginx nghe 8080, người dùng 101, chạy được với ổ gốc chỉ đọc (`pid` và thư mục tạm ở `/tmp`). `gzip_static on`, `gzip_vary on`, `server_tokens off`, `access_log off`, `absolute_redirect off`.

  | Yêu cầu | Trả về | `Cache-Control` |
  |---|---|---|
  | `/`, `/index.html`, đường dẫn màn (`/don/x/ve`) | 200 `index.html` | `no-cache` |
  | File có mã băm `-[A-Z0-9]{8}.<đuôi>` | 200 | `public, max-age=31536000, immutable` |
  | `/favicon.ico` | 200 | `public, max-age=3600` |
  | File có đuôi mà không có (`/chunk-KHONGCO0.js`, `/x.map`, `/.env`) | 404 | `no-store` |
  | `/api…`, `/ws`, `/internal…`, `/actuator…` | 404, không bao giờ `index.html` | `no-store` |
  | `/healthz` | 200 | `no-store` |
  | Phương thức khác `GET`, `HEAD` | 405 | |

- Header trên **mọi** trả lời, kể cả 404:
  ```
  Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self'; connect-src 'self' ws://$http_host wss://$http_host; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'
  X-Content-Type-Options: nosniff
  Referrer-Policy: strict-origin-when-cross-origin
  X-Robots-Tag: noindex, nofollow
  Permissions-Policy: camera=(self), microphone=(), geolocation=()      # cinema-admin
  Permissions-Policy: camera=(), microphone=(), geolocation=()          # hai app kia
  ```
  `ws://`, `wss://` viết rõ vì Safari cũ không tính WebSocket vào `'self'`.
- **Bẫy của nginx:** `location` nào có `add_header` riêng thì mất hết header của khối ngoài, nên phải `include security-headers.conf` ở từng `location`; và `add_header` chỉ gắn vào 404 khi có `always`.

- [ ] **Step 1: Test đỏ.** `deploy/test-image.sh <app> <image>` chạy `docker run --rm -d --read-only --tmpfs /tmp --user 101 --cap-drop ALL -p 127.0.0.1::8080`, kiểm bằng `curl`, luôn dừng container khi thoát:
  - từng dòng của bảng trên, đúng mã, đúng `Cache-Control`; `<title>` đúng app (`Đặt vé xem phim`, `Quản trị rạp`, `Quản trị nền tảng`).
  - đủ năm header ở `/`, ở một file JS và ở một 404; `frame-ancestors 'none'` có mặt; `Permissions-Policy` đúng app.
  - `Accept-Encoding: gzip` ⇒ `Content-Encoding: gzip`, `Vary: Accept-Encoding`.
  - `index.html` không có `<script>` viết thẳng, không có `onload=`; mọi file JS, CSS, phông trong image có mã băm; không có file `.map`.
  - `docker image inspect` ⇒ ≤ 40 MB, `User` là `101`.
- [ ] **Step 2:** `npm run build && deploy/build-image.sh booking-web cinema-fe-booking-web:dev` ⇒ FAIL vì chưa có Dockerfile.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Build và kiểm cả ba app ⇒ không có dòng `SAI`.
- [ ] **Step 5:** Commit `deploy: image nginx cho ba app, header bảo mật, cache theo mã băm`.

### Task 3: cinema-fe — chart, script triển khai, script kiểm qua ingress — *Review Focus 3*

**Files:**
- Create `deploy/helm/cinema-web/{Chart.yaml,values.yaml,templates/{_helpers.tpl,deployment,service,ingress,networkpolicy,pdb}.yaml}`, `deploy/values/{booking-web,cinema-admin,platform-admin}.yaml`, `deploy/values/{k3d,gcp}/{booking-web,cinema-admin,platform-admin}.yaml`, `deploy/{deploy,dev-deploy,smoke-web,seed-cluster}.sh`, `deploy/{test-render,test-deploy}.sh`

**Interfaces:**
- Consumes: image ở Task 2.
- `deploy/deploy.sh <app> <tag> <k3d|gcp>`: chép từ `cinema-be/deploy/deploy.sh`, đổi chart sang `cinema-web`; image `<registry>/cinema-fe-<app>` hoặc `cinema-fe/<app>` khi không có `IMAGE_REGISTRY`. Giữ nguyên `SKIP_IF_OLDER`, tự quay về, chặn nhầm context.
- Values:

  | | `booking-web` | `cinema-admin` | `platform-admin` |
  |---|---|---|---|
  | `ingress.priority` | 1 | 2 | 2 |
  | host k3d | `*.cinema.localhost` | `admin.cinema.localhost` | `platform.cinema.localhost` |
  | host gcp | `*.DOMAIN`, `DOMAIN` | `admin.DOMAIN` | `platform.DOMAIN` |

  `ingress.priority` ra annotation `traefik.ingress.kubernetes.io/router.priority`. Mọi route API có độ ưu tiên mặc định bằng độ dài luật (trên 30) nên luôn thắng.
- Deployment: `maxUnavailable: 0`, `maxSurge: 100%` để hai bản cũ mới cùng phục vụ chỉ vài giây; `preStop` chờ 5 giây như `cinema-service`; `readOnlyRootFilesystem`, `runAsNonRoot`, `runAsUser: 101`, bỏ hết capability, `automountServiceAccountToken: false`; readiness và liveness ở `/healthz`; trải nút và `tolerationSeconds: 30` ở gcp như `cinema-service`.
- NetworkPolicy: vào chỉ từ Traefik (`kube-system`), ra không cho đi đâu. PDB `maxUnavailable: 1`.
- `deploy/smoke-web.sh <http|https> <X> <rạp>`; biến `ACCESS=1` khi có Cloudflare Access. In `OK`/`SAI` cho bảng dưới:

  | Gọi | Mong đợi |
  |---|---|
  | `<rạp>.X/`, `<rạp>.X/don/x/ve` | 200, `Đặt vé xem phim`, `no-cache`, có CSP |
  | `admin.X/` | 200, `Quản trị rạp` |
  | `platform.X/` | 200, `Quản trị nền tảng`; `ACCESS=1` ⇒ 302 về `*.cloudflareaccess.com` |
  | `X/` (chỉ gcp) | 200, `Đặt vé xem phim` |
  | file JS đầu tiên trong `index.html` của `<rạp>.X` | 200, `immutable`, có nén |
  | `<rạp>.X/chunk-KHONGCO0.js` | 404, `no-store` |
  | `<rạp>.X/api/v1/core/public/tenant` kèm `X-Tenant: <rạp>` | 200, JSON |
  | `admin.X/api/v1/core/admin/cinemas` không token | 401, không phải HTML; `platform.X/api/v1/core/platform/tenants` cũng vậy khi không có Access |
  | `<rạp>.X/ws` kèm header nâng cấp WebSocket | 101 |
  | `pay.X/assets/tokens.css` | 200, `text/css` (cần Task 5) |
  | `pay.X/admin/chaos` | 401; `ACCESS=1` ⇒ 302 về Access |
  | `/internal/x`, `/actuator/health` ở `<rạp>.X`, `admin.X`, `pay.X` | 404 |

- `deploy/seed-cluster.sh <k3d|gcp>`: lấy email và mật khẩu chủ nền tảng từ `cinema-infra/secrets/<env>.env` bằng hàm `val` như `smoke-k3d.sh`; `SEED_STAFF_PASSWORD` sinh bằng `openssl rand -hex 12`, ghi vào `cinema-infra/secrets/seed-<env>.env` quyền 600 (đã nằm trong `.gitignore`), có rồi thì dùng lại; gọi thẳng `node scripts/seed-dev.mjs` với `CORE_URL`, `BOOKING_URL` = `admin.X`. Chỉ in đường dẫn file, không in mật khẩu.
- `deploy/dev-deploy.sh`: `npm run build`, build ba image tag `dev`, `k3d image import -c cinema`, deploy kèm `podAnnotations.rev`.

- [ ] **Step 1: Test đỏ.** `test-render.sh` (`ENV=k3d|gcp`; miền gcp đọc từ `values/gcp/cinema-admin.yaml`, để điền tên miền thật rồi vẫn chạy): đúng số bản, host, độ ưu tiên từng app; độ ưu tiên của ba app đều nhỏ hơn 30; không app nào có path `/api` hay `/ws`; đủ thiết lập bảo mật; NetworkPolicy không mở cho cả namespace. `test-deploy.sh` với `helm` giả: ca của bản `cinema-be`, thêm tên image và `KUBE_CONTEXT` sót ⇒ dừng.
- [ ] **Step 2:** Chạy hai script ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** `deploy/test-render.sh` cả hai `ENV`, `deploy/test-deploy.sh`, `helm lint deploy/helm/cinema-web -f deploy/values/booking-web.yaml` ⇒ không `SAI`, không lỗi.
- [ ] **Step 5:** Commit `deploy: chart cinema-web, script triển khai và kiểm qua ingress`.

### Task 4: cinema-fe — CI build image, workflow deploy bấm tay; PR

**Files:**
- Modify `.github/workflows/ci.yml`, `CLAUDE.md` (mục Triển khai), `PROGRESS.md`
- Create `.github/workflows/deploy.yml`, `.github/actionlint.yaml`, `scripts/ci/{pick-apps,resolve-tag,test-workflow}.sh`, `scripts/ci/{pick-apps,resolve-tag}.test.sh`

**Interfaces:**
- `ci.yml`: job `ci` giữ tên và các bước cũ, thêm `deploy/test-render.sh`, `deploy/test-deploy.sh`, `scripts/ci/*.test.sh`, `test-workflow.sh`, rồi build và `test-image.sh` ba app; đẩy `dist` làm artifact. Job `image` chỉ chạy khi push `main`, cần `ci`, `packages: write`: build từ artifact, đẩy `ghcr.io/dungtran1504/cinema-fe-<app>:<12 ký tự SHA>` cho ba app. `concurrency` như `cinema-be`: PR mới hủy bản cũ, push `main` không hủy nhau.
- `deploy.yml`: ô `env` (`gcp`, `k3d`), ba ô tick `booking-web`, `cinema-admin`, `platform-admin`, ô `tag` (trống là bản mới nhất, điền tag cũ là quay về). Job `plan` rồi job `deploy` trên `[self-hosted, cinema-<env>]`, chép từ `cinema-be`, mỗi app một nhóm `concurrency`.
- `resolve-tag.sh` chép từ `cinema-be`, đổi tên gói thành `cinema-fe-<app>`.

- [ ] **Step 1: Test đỏ.** `pick-apps.test.sh` (tick một, tick ba, không tick ⇒ lỗi); `resolve-tag.test.sh` theo bản `cinema-be`; `test-workflow.sh`: deploy chỉ chạy tay, đủ ba ô tick và ô `tag`, job deploy trên runner tự host, `ci.yml` không có `self-hosted`, chỉ job `image` có `packages: write` và chỉ khi push `main`.
- [ ] **Step 2:** Chạy ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Các script ở Step 1 và `actionlint` ⇒ sạch.
- [ ] **Step 5:** Commit `CI: build image ba app, triển khai bấm tay từng app`. Review độc lập cả nhánh, sửa một lượt, push, mở PR `Đưa ba app lên cụm: image, chart, triển khai bấm tay`. CI xanh ⇒ merge theo câu 4. Sau merge: job `image` xanh, và kéo ẩn danh được: `docker manifest inspect ghcr.io/dungtran1504/cinema-fe-booking-web:<tag>` với `DOCKER_CONFIG` trỏ thư mục trống ⇒ có `amd64`, `arm64`. Bị từ chối ⇒ nhờ người dùng đặt gói thành public (việc B).

### Task 5: cinema-be — script kiểm và nút vặn chạy được trên tên miền thật; PR — *Review Focus 5*

**Files:**
- Modify `deploy/test-render.sh`, `deploy/smoke-k3d.sh`, `scripts/smoke.sh`, `experiments/lib/{chaos,test-chaos}.sh`, `experiments/README.md`
- Create `deploy/smoke-cluster.sh`, `deploy/test-smoke-cluster.sh`

**Interfaces:**
- `smoke.sh`: `RETURN_URL_TEMPLATE` mặc định `http://{slug}.localhost:4200/`; `PW` mặc định sinh ngẫu nhiên; `LOCK_AFTER=1` ⇒ sau `PASS` khóa rạp vừa tạo bằng `PATCH /api/v1/core/platform/tenants/{id}`.
- `deploy/smoke-cluster.sh <k3d|gcp>`: gom phần đang có của `smoke-k3d.sh`; gcp dùng context `cinema-gcp`, `https`, miền đọc từ `values/gcp/core-api.yaml`, `RETURN_URL_TEMPLATE=https://{slug}.<miền>/`, `LOCK_AFTER=1`. `smoke-k3d.sh` còn một dòng gọi sang.
- `chaos.sh` với `TARGET=gcp`: tự gọi qua `kubectl port-forward svc/payment-mock 18094:8080` thay cho `https://pay.<miền>`, vì `/admin` nằm sau Access; người gọi đặt sẵn `PAY` thì dùng `PAY` đó; k3d giữ nguyên. Đóng đường nối khi thoát. Giữ nguyên mọi phép kiểm câu trả lời của bước 7.
- `test-render.sh` với `ENV=gcp` đọc miền từ values thay vì viết cứng `DOMAIN`.

- [ ] **Step 1: Test đỏ.** `test-render.sh`: `ENV=gcp` chạy trên bản sao đã thay `DOMAIN` bằng `example.vn` ⇒ không `SAI`. `test-chaos.sh` thêm ca với `curl`, `kubectl` giả, ca cũ giữ nguyên: gcp gọi `localhost:18094` và không gọi `pay.`; gcp có `PAY` đặt sẵn thì gọi đúng `PAY`, không mở đường nối; k3d gọi `pay.cinema.localhost:8088`; đường nối được đóng cả khi `curl` lỗi. `test-smoke-cluster.sh` với `smoke.sh` giả: gcp truyền đúng bốn biến; còn `DOMAIN` ⇒ dừng; không in mật khẩu.
- [ ] **Step 2:** Chạy ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Ba script trên, `deploy/test-deploy.sh`, `experiments/lib/test-*.sh` ⇒ không `SAI`. Compose đang bật thì chạy thêm `scripts/smoke.sh` ⇒ `PASS`.
- [ ] **Step 5:** Commit `Lên cụm: smoke và nút vặn sự cố chạy được trên tên miền thật`. Review độc lập, push, mở PR.

### Task 6: cinema-infra — runner thứ hai, tên miền cho cả hai repo, sinh lại mật khẩu, sổ tay; PR — *câu 2*

**Files:**
- Modify `gcp/runner-install.sh`, `gcp/up.sh`, `scripts/set-domain.sh`, `gcp/{CLOUDFLARE,RUNBOOK,README}.md`, `README.md`, `scripts/test-scripts.sh`, `gcp/test-gcp-scripts.sh`, `scripts/verify-gcp-cluster.sh`
- Create `scripts/rotate-secrets.sh`

**Interfaces:**
- `gcp/runner-install.sh <owner/repo>`: `cinema-be` ở `~/actions-runner` như cũ, repo khác ở `~/actions-runner-<repo>`; hai runner chạy song song trên node-1, cùng nhãn `cinema-gcp`.
- `scripts/set-domain.sh <miền>`: thay `DOMAIN` ở `deploy/values/gcp/*.yaml` của **cả** `cinema-be` và `cinema-fe`; thiếu thư mục nào thì dừng trước khi sửa file đầu tiên.
- `scripts/rotate-secrets.sh <file> <SECRET.KEY>…`: thay giá trị bằng `openssl rand -hex 24`, giữ nguyên các dòng khác và quyền 600, ghi qua file tạm rồi đổi tên; một khóa không có ⇒ thoát 1, không sửa gì. Chỉ in tên khóa.
- `up.sh`: câu cuối nhắc cả hai repo, backend trước.
- `CLOUDFLARE.md`:
  - Mục 2 thêm cách dự phòng khi `*` không chạy (danh sách ở mục "Đường vào").
  - Mục 4 (Access của `pay.<miền>/admin`, đã có) thêm `platform.<miền>`, phiên 24 giờ, kèm cách nhận ra phiên hết hạn: trang báo mất mạng thì tải lại trang.
  - Mục mới `Cài đặt trang` như A6, mỗi dòng một lý do. Rocket Loader và Web Analytics chèn script nên bị CSP chặn; Bot Fight Mode chặn `smoke.sh`, `seed.sh` và luồng thăm dò; `Browser Cache TTL` mặc định 4 giờ ghi đè `Cache-Control` của mình.
- `verify-gcp-cluster.sh`: thêm phép kiểm đồng hồ ba nút: `NTPSynchronized=yes` ở từng nút và lệch nhau dưới 1 giây, vì lời gọi nội bộ cũ hơn 4 giây bị từ chối. Sai thì `FAIL` kèm tên nút.
- `RUNBOOK.md`: mục mới `Triển khai và quay lui` chép bảng "Thứ tự triển khai" cùng phần quay lui của kế hoạch này; mục `Trước khi bán` (đã có) thêm gỡ `X-Robots-Tag`; mục `Dọn dẹp` thêm gỡ runner của `cinema-fe`, ba ứng dụng Access; mục 1 dùng `smoke-cluster.sh gcp`; đoạn chạy E7 bỏ bước mở đường nối bằng tay vì `chaos.sh` tự mở (Task 5); bảng `Sự cố thường gặp` thêm dòng tạo hoặc khóa rạp báo lỗi, log có `Bỏ lời gọi nội bộ gửi từ` ⇒ xem đồng hồ các nút.

- [ ] **Step 1: Test đỏ.** `test-gcp-scripts.sh` (`DRY_RUN=1`): hai repo ra hai thư mục khác nhau, `cinema-be` không đổi. `test-scripts.sh`: `set-domain` sửa cả hai repo, thiếu `cinema-fe` thì không repo nào bị sửa, chạy lần hai không đổi gì; `rotate-secrets` trên file giả: đúng khóa đổi, dòng khác giữ nguyên từng byte, giá trị có dấu `=` và dòng `@type` không hỏng, đầu ra không chứa giá trị cũ lẫn mới, khóa lạ ⇒ file không đổi, quyền vẫn 600. Phép kiểm đồng hồ với `ssh` giả: ba nút khớp ⇒ qua; một nút lệch 3 giây hoặc chưa đồng bộ ⇒ `FAIL` có tên nút.
- [ ] **Step 2:** Chạy ⇒ FAIL.
- [ ] **Step 3:** Viết theo Interfaces.
- [ ] **Step 4:** Hai script trên, `scripts/test-charts.sh` ⇒ không `SAI`.
- [ ] **Step 5:** Commit `Lên cụm: runner cho cinema-fe, tên miền cho cả hai repo, sinh lại mật khẩu không in ra`. Review độc lập, push, mở PR.

### Task 7: Diễn tập trên k3d — nâng cấp có dữ liệu cũ, rồi cả vòng demo — *Review Focus 1, 3, 4*

**Files:** Create `cinema-be/docs/superpowers/cinema-len-cum-STATUS.md` (nhánh `docs/len-cum-status`, PR ở Task 11)

**Interfaces:**
- Consumes: image trên GHCR của `main` sau Task 5 (`BE=<tag>`) và Task 4 (`FE=<tag>`). `cinema-be` chỉ build dịch vụ có đổi, nên bốn dịch vụ có thể khác tag: tìm như `scripts/ci/resolve-tag.sh` (gói public, hỏi `ghcr.io` bằng token ẩn danh được).
- Mọi lệnh triển khai: `IMAGE_REGISTRY=ghcr.io/dungtran1504 deploy/deploy.sh <phần> <tag> k3d`.

- [ ] **Step 1: Chuẩn bị.** `docker info`, `df -k /` (≥ 12 GB), `cinema-infra/scripts/check-tools.sh` ⇒ đủ, không báo lệch Helm. `docker compose --profile apps stop` ở `cinema-be`. `k3d-up.sh`; `kubectl --context k3d-cinema get nodes` ⇒ 3 `Ready`. `verify-postgres.sh`, `verify-redis.sh quick` ⇒ `PASS`. Ghi vào STATUS: bản đang chạy của bốn release, số đơn theo trạng thái, số vé, `experiments/lib/check-invariants.sh` ⇒ đạt.
- [ ] **Step 2: Nâng backend** theo bảng "Thứ tự triển khai", dòng 1 đến 4. Suốt lúc đó một vòng `curl` 5 lần mỗi giây gọi danh sách phim và sơ đồ ghế của một rạp thí nghiệm, đếm lỗi 5xx. Sau mỗi dòng: `rollout status` xong, log không có `ERROR` lặp lại sau 1 phút, `flyway_schema_history` có đủ migration với `success = t`, ghi `execution_time` từng cái. Mong đợi: 5xx chỉ xuất hiện trong lúc thay pod rồi về 0.
- [ ] **Step 3: Kiểm backend.** Số đơn, số vé bằng trước Step 2; `check-invariants.sh` đạt; `deploy/smoke-cluster.sh k3d` ⇒ `PASS`. Liệt kê phim cần lưu lại, chạy bằng `psql_cinema` của `experiments/lib/env.sh`:
  ```sql
  select distinct m.tenant_id, m.id, m.title from core.movie m join core.showtime s on s.movie_id = m.id
  where m.status = 'STOPPED' and s.status = 'ON_SALE' and s.starts_at > now();
  ```
  Có dòng nào thì lưu lại phim đó ở trang Phim sau Step 4, rồi kiểm khách không giữ được ghế.
- [ ] **Step 4: Triển khai giao diện:** `booking-web` → `cinema-admin` → `platform-admin`, tag `FE`. `deploy/seed-cluster.sh k3d`, chạy hai lần đều không lỗi. `deploy/smoke-web.sh http cinema.localhost:8088 may-xanh` ⇒ không `SAI`.
- [ ] **Step 5: Vòng demo bằng trình duyệt** (`playwright-core` theo `cinema-fe/CLAUDE.md`, mỗi vai trò một phiên, ảnh `cdp-frontend/.playwright-mcp/8-t7-*.png`):
  1. Chủ nền tảng tạo rạp `Diễn tập`, tên miền con `dien-tap`; chủ rạp đăng nhập bằng mật khẩu tạm, đổi mật khẩu; `dien-tap.cinema.localhost:8088` mở được ngay, không sửa gì ở cụm.
  2. Chủ rạp tạo cụm, phòng, giá, phim có poster, suất; mở bán.
  3. Khách và quầy cùng giành một ghế: một bên được, bên kia thấy ghế đổi màu trong 2 giây.
  4. Khách trả tiền ở `pay.cinema.localhost:8088` (trang có đủ định dạng), về trang xác nhận, lưu ảnh vé.
  5. Soát vé quét ảnh QR bằng camera giả: hợp lệ, rồi đã dùng.
  6. Chủ nền tảng khóa rạp: trang khách ngừng bán, vé cũ vẫn xem được; mở khóa.
- [ ] **Step 6: CSP.** Cả Step 5 nghe `securitypolicyviolation` và lỗi console ⇒ **0** ở cả ba app. Máy không có WebKit của Playwright nên Safari để ở việc C, không cài thêm.
- [ ] **Step 7: Thay bản lúc có khách.** Giữ hai ghế ở màn chọn ghế, chưa sang thanh toán. Triển khai lại `booking-web` bằng image build từ nhánh thử có đổi một chữ ở `booking-web` (`deploy/build-image.sh`, `k3d image import`). Bấm tiếp ⇒ trang tự tải lại đúng màn thanh toán, hai ghế và đồng hồ còn nguyên. Suốt lúc thay bản, một vòng lặp mở trang như khách mới: lấy `/`, giữ cookie `cb-web`, rồi lấy đủ các file JS, CSS mà `/` trỏ tới ⇒ 0 lượt thiếu file. Chỉ gọi `/` thì không thấy lỗi trang trắng, vì `/` luôn 200 ở cả hai bản. Chạy thêm một vòng không giữ cookie để so.
- [ ] **Step 8: Quay lui.** `booking-web` về tag `FE` ⇒ `smoke-web.sh` đạt. `booking-service` về `4419d8a692fd` ⇒ khởi động được trên DB đã có migration mới hơn; đưa lại bản mới. Tag không tồn tại ⇒ lệnh thoát khác 0, Helm tự quay về, trang vẫn chạy.
- [ ] **Step 9: Sức chứa.** `kubectl top pod` lúc vòng demo chạy: pod giao diện dưới 32 Mi. Ghi kết quả từng step vào STATUS. Lỗi tìm ra: mỗi lỗi một PR nhỏ có test, sửa xong chạy lại đúng step đó. Xong thì `k3d cluster stop cinema`.

### Task 8: Trước khi dựng cụm thật — *chờ "lên cụm"; câu 1*

**Files:** Modify `cinema-be/deploy/values/gcp/*.yaml`, `cinema-fe/deploy/values/gcp/*.yaml` (tên miền `dungttt.dpdns.org`, **đã điền**: cinema-be#39, cinema-fe#19)

- [ ] **Step 1: Soát việc A.** Người dùng xác nhận A1–A8 (trừ A5 đã bỏ), riêng A7 hỏi rõ "đã chạy lệnh sinh lại mật khẩu chưa". Tự kiểm được: `gcloud config get project`; `gcloud compute regions describe asia-southeast1` ⇒ hạn mức `CPUS` ≥ 8, `IN_USE_ADDRESSES` ≥ 4, `SSD_TOTAL_GB` ≥ 180; `dig +short NS <miền>` ⇒ `*.ns.cloudflare.com`; `gh api repos/DungTran1504/cinema-fe/actions/permissions/fork-pr-contributor-approval` ⇒ `all_external_contributors`. Thiếu việc nào thì báo người dùng đúng việc đó, không làm thay.
- [ ] **Step 2: Chạy khô.** `DRY_RUN=1 gcp/up.sh` ⇒ đúng project, kho sao lưu, 4 máy, đúng vùng. Báo ô nào của `gcp.env` còn thiếu thì nhờ người dùng điền.
- [ ] **Step 3: Tên miền.** `scripts/set-domain.sh <miền>`; chạy lại `deploy/test-render.sh` với `ENV=gcp` ở hai repo ⇒ không `SAI`, không còn chữ `DOMAIN`. Mở PR ở `cinema-be`, `cinema-fe`, `cinema-infra`; CI xanh ⇒ merge. Workflow deploy đọc values từ repo, nên phải merge trước khi deploy.

### Task 9: Dựng cụm GCP và triển khai backend

**Interfaces:** Consumes: `gcp/up.sh`, `gcp/RUNBOOK.md` mục 1, `cinema-plan5-STATUS.md` phần "Khi bắt đầu chạy thật".

- [ ] **Step 1: Dựng.** `cinema-infra` ở máy đúng `origin/main` (có bảng Grafana của cinema-infra#4), rồi `YES=1 gcp/up.sh` chạy nền, ghi log. `up.sh` tự chạy `verify-gcp-cluster.sh`, `verify-postgres.sh`, `verify-redis.sh quick` ⇒ cả ba `PASS`, rồi chờ sao lưu chạy (`ContinuousArchiving`). Hỏng ở bước nào thì sửa rồi chạy lại từ đầu script; `destroy.sh` phải hỏi người dùng.
- [ ] **Step 2: Hai runner.** `gcp/runner-install.sh DungTran1504/cinema-be`, rồi `DungTran1504/cinema-fe`; người dùng dán token. `gh api repos/DungTran1504/<repo>/actions/runners -q '.runners[].status'` ⇒ `online` ở cả hai repo. Chạy lại lệnh lần hai với token trống ⇒ không hỏng gì.
- [ ] **Step 3: Backend.** `gh workflow run deploy -R DungTran1504/cinema-be -f env=gcp -f core-api=true -f booking-service=true -f realtime-gateway=true -f payment-mock=true` ⇒ xanh; `helm --kube-context cinema-gcp -n cinema list` ⇒ 4 release `deployed`, số bản 3, 3, 3, 2.
- [ ] **Step 4: Kiểm.** `deploy/smoke-cluster.sh gcp` ⇒ `PASS`, rạp thử bị khóa. Đăng nhập chủ nền tảng được bằng mật khẩu mới (script dùng, không in). Ba kiểm của Task 8 kế hoạch 4 (deploy qua runner, quay về tag cũ, deploy hỏng tự quay về) và các mục chỉ kiểm được trên GCP của cinema-infra#3. `scripts/verify-backup.sh` ⇒ có một bản `completed`.
- [ ] **Step 5: `*` của tunnel** (spec §19): `curl -sI https://bat-ky-ten-nao.<miền>/api/v1/core/public/tenant` tới được `core-api` (trả JSON, không phải trang lỗi của Cloudflare). Không được ⇒ dùng cách dự phòng, nhờ người dùng khai từng tên, ghi STATUS.

### Task 10: Giao diện trên cụm thật, vòng demo, theo dõi — *Review Focus 2, 3; câu 2*

- [ ] **Step 1: Triển khai** bằng workflow `deploy` của `cinema-fe`, ba lần riêng: `booking-web`, `cinema-admin`, `platform-admin`. Chưa kéo được image ⇒ gói còn private, nhờ việc B.
- [ ] **Step 2: Kiểm đường vào.** `deploy/seed-cluster.sh gcp`; `ACCESS=0 deploy/smoke-web.sh https <miền> may-xanh` ⇒ không `SAI`. `https://pay.<miền>/admin/chaos` không mật khẩu ⇒ 401; trả 200 thì **dừng, báo người dùng ngay**.
- [ ] **Step 3: Bộ nhớ đệm Cloudflare.** Gọi hai lần, mang cookie `cb-web` (lượt không có cookie thì Traefik gắn `Set-Cookie`, Cloudflare có thể không nhớ): file JS có mã băm ⇒ lần hai `cf-cache-status: HIT`, `max-age=31536000`; `index.html` ⇒ không bao giờ `HIT`; `/chunk-KHONGCO0.js` ⇒ 404, không `HIT`, không bị đổi thành 4 giờ. `http://` ⇒ chuyển sang `https://`. HTML nhận được giống hệt file trong image, tức Cloudflare không chèn gì.
- [ ] **Step 4: Vòng demo** như Task 7 Step 5 trên `https://`, rạp thử mới, ảnh `8-t10-*.png` che mật khẩu tạm. Phần đăng nhập `platform.<miền>` do người dùng làm; agent tạo và khóa rạp thử qua API ở `admin.<miền>`. 0 vi phạm CSP, WebSocket giữ được quá 2 phút không thao tác.
- [ ] **Step 5: Theo dõi.** Grafana có đủ năm bảng; bảng Nghiệp vụ đặt vé có ô đơn chờ hoàn tiền quá 10 phút (cinema-infra#4), đang là 0. Pod giao diện hiện ở bảng cụm. `kubectl top node` ⇒ mỗi nút dưới 75% RAM; vượt thì ghi STATUS và hạ `replicas` giao diện xuống 1 trước khi chạy thí nghiệm.
- [ ] **Step 6: Quay lui thật một lần:** `booking-web` về tag liền trước nếu có, hoặc thay bằng `helm rollback booking-web` về revision 1 sau khi deploy lại ⇒ trang vẫn chạy, rồi đưa lại bản mới.
- [ ] **Step 7: Mời người dùng thử** (việc C): gửi link, nơi lấy mật khẩu (`cinema-infra/secrets/seed-gcp.env`), danh sách cần thử trên Safari và điện thoại: chọn ghế bằng tay, phóng sơ đồ, thanh toán rồi về lại vé, lưu ảnh vé, camera soát vé có tiếng. Lỗi người dùng báo thì tái hiện, sửa bằng PR có test.

### Task 11: Bàn giao; PR tài liệu

**Files:** Modify `cinema-be/docs/superpowers/cinema-len-cum-STATUS.md`, `cinema-be/docs/superpowers/cinema-plan5-STATUS.md`, `cinema-fe/PROGRESS.md`, `~/Workspace/cinema-booking/HANDOFF-2026-12-17-fe.md`

- [ ] **Step 1:** STATUS ghi: tag đang chạy của bảy phần, thời gian từng bước, thời gian migration, lỗi tìm ra và PR sửa, việc chưa kiểm được, chi phí tới hôm đó (người dùng xem ở trang Billing).
- [ ] **Step 2:** `cinema-plan5-STATUS.md`: đánh dấu bước 1–3 xong, thí nghiệm bắt đầu từ E4. Nhắc: mỗi lần tắt máy ban đêm rồi bật lại thì chạy `gcp/power.sh start all`, mở lại đường hầm, `smoke-web.sh`.
- [ ] **Step 3:** Commit, push, mở PR `Lên cụm: kết quả diễn tập k3d và cụm GCP`. Báo người dùng: link ba trang, việc còn lại của người dùng, ngày phải xóa tài nguyên (**trước 08/02/2027**).
