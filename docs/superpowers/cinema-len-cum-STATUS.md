# Lên cụm — trạng thái

Kế hoạch: `plans/2026-12-26-cinema-fe-len-cum.md`. Bốn câu đã chốt theo đề xuất 26/12; 29/12 bỏ Access và R2. **Cụm chỉ bật và chỉ tắt khi người dùng bảo.**

| Task | Trạng thái |
|---|---|
| 1–4 cinema-fe | cinema-fe#17, merge 27/12 (main `8029e75`) |
| 5 cinema-be | cinema-be#38, merge 27/12 |
| 6 cinema-infra | cinema-infra#6, merge 27/12 |
| 7 diễn tập k3d | **đạt 27/12**; lỗi tìm ra sửa ở cinema-fe#18, merge 27/12 (main `81c49a6`) |
| 8 kiểm trước khi dựng | **đạt 30/12** |
| 9 dựng cụm, backend | **đạt 31/12** |
| 10 ba trang giao diện, vòng demo | **đạt 02/01**, người dùng đang thử trên điện thoại |
| 11 bàn giao | **xong 02/01** |

**Tín dụng GCP hết 10/02/2027; xóa tài nguyên trước 08/02.**

## Kết quả (02/01/2027)

Bảy phần chạy đạt trên cụm GCP, qua tên miền thật. Lúc viết, cụm đang **bật** (từ 11:33 ngày 02/01).

| Trang | Địa chỉ |
|---|---|
| Khách | `https://may-xanh.dungttt.dpdns.org`, `https://hai-dang.dungttt.dpdns.org` |
| Quản trị rạp, soát vé | `https://admin.dungttt.dpdns.org` |
| Nền tảng | `https://platform.dungttt.dpdns.org` |
| Cổng thanh toán giả lập | `https://pay.dungttt.dpdns.org` |
| Theo dõi | `https://grafana.dungttt.dpdns.org` |

**Bản đang chạy**

| Phần | Tag | Số pod |
|---|---|---|
| `core-api`, `booking-service`, `realtime-gateway` | `ef017aeedc70` | 3, 3, 3 |
| `payment-mock` | `221b503d0b1e` | 2 |
| `booking-web` | `c2333db09d77` | 2 |
| `cinema-admin`, `platform-admin` | `ea64a9f1c26f` | 2, 2 |

**Thời gian**

| Việc | Mất |
|---|---|
| Bật lại cụm, chưa có backend (31/12) | khoảng 100 giây tới khi đủ 25 pod |
| Bật lại cụm, có backend (02/01) | bốn máy chạy, thêm 3 phút 40 giây thì đủ 40 pod |
| Triển khai một dịch vụ backend (riêng job `deploy`) | 43–46 giây |
| Triển khai một trang giao diện (riêng job `deploy`) | 15–20 giây |
| Đổi bản `booking-web`, tính từ lúc bấm | về bản cũ 29 giây, lên lại 47 giây |
| Bản hỏng, Helm tự quay về | hết `DEPLOY_TIMEOUT` (mặc định 10 phút) cộng vài giây; bản cũ vẫn phục vụ. Lần thử đặt 45 giây nên mất 48 giây |
| Migration trên DB trống | `core` 10 bản 165 ms, `booking` 9 bản 158 ms, `paymock` 3 bản 54 ms; chậm nhất 80 ms |

**Chi phí tới 13:48 ngày 02/01:** còn 7.699.709 đ trong 7.754.701 đ, tức đã dùng khoảng 55.000 đ (khoảng 2 USD). Google trừ chậm vài giờ. Để bật liên tục thì khoảng 57 USD mỗi tuần, tắt máy còn khoảng 5 USD mỗi tuần tiền ổ đĩa (ước tính).

**Lỗi tìm ra trên cụm thật**

| Lỗi | Sửa ở |
|---|---|
| Khu `asia-southeast1-a` hết đĩa SSD, không tạo được máy | cinema-infra#9, dời sang khu b và c |
| Prometheus, Loki, Grafana không đọc được cấu hình; Grafana hết bộ nhớ | cinema-infra#10 |
| CoreDNS dồn hai bản vào một nút sau khi bật lại | cinema-infra#11 |
| Trang "Không tìm thấy rạp" còn chữ giữ chỗ `«tên-miền»` | cinema-fe#21 |
| Nút Lưu vé không lưu được trên điện thoại | cinema-fe#22 |

**Chưa kiểm được**

- Nút Lưu vé trên iPhone, Zalo, Telegram thật, và iPhone cũ hơn iOS 18.4: mới thử bằng Chrome giả từng loại máy.
- Quét vé bằng camera: vé người dùng tự mua đã soát được, nhưng hệ thống không ghi là quét camera hay gõ mã.
- Máy in nhiệt thật.
- Xem Grafana bằng mắt: mới kiểm qua API.
- Gửi form Tạo rạp mới trên tên miền thật: đã mở xem, chưa bấm gửi; rạp mới chỉ tạo qua API.
- Khôi phục dữ liệu từ bản sao lưu.
- Nút chết đột ngột, tải lớn: thuộc thí nghiệm của kế hoạch 5.
- Nhiều bản Traefik cập nhật lệch nhau lúc đổi bản giao diện: chưa thí nghiệm nào đo. Ngày 02/01 đổi bản `booking-web` trong lúc mở trang 252 lượt, lượt nào cũng đủ file.
- Thay bản lúc nhân viên đang dùng hai trang quản trị: chỉ có câu báo tải lại trang.

**Để sau:** nút Back của Android khi hộp thoại hay tấm ảnh vé đang mở thì rời trang; trang mẫu `/_ds` mở được trên bản thật (không lộ dữ liệu); `booking-service` khởi động nguội lâu hơn 120 giây của `startupProbe` (xem Task 10); `runner-install.sh` không gắn lại được runner đã bị GitHub gỡ (xem dưới).

**Bật lại sau khi tắt** (chạy trong `cinema-infra`, `PATH` có `/opt/homebrew/bin` đứng đầu):

1. `gcp/power.sh start all`; khoảng một phút sau thì `gcp/tunnel.sh start` (báo chưa lên thì chạy lại). Chờ thêm 3–4 phút, tới khi `kubectl --context cinema-gcp get pods -A` sẵn sàng hết. Phút đầu lệnh này còn hiện trạng thái trước khi tắt, nên thấy đủ ngay thì chưa tin được; kiểm sớm có thể báo hỏng oan.
2. `scripts/verify-gcp-cluster.sh`, `scripts/verify-backup.sh`; thêm `KUBE_CONTEXT=cinema-gcp` cho `scripts/verify-postgres.sh` và `scripts/verify-redis.sh quick`.
3. Trong `cinema-be`: `deploy/smoke-cluster.sh gcp`. Trong `cinema-fe`: `ACCESS=0 deploy/smoke-web.sh https dungttt.dpdns.org may-xanh`.

Hai runner tự lên cùng máy. GitHub gỡ runner không kết nối quá 14 ngày. Khi đó chạy lại `runner-install.sh` là **chưa đủ**: script thấy file `.runner` cũ thì giữ nguyên mà vẫn báo đã cài. Xóa file đó trước, rồi chạy lại với token mới (cách này theo tài liệu GitHub, chưa chạy thử):

```bash
gcp/ssh.sh cinema-node-1 'rm -f ~/actions-runner/.runner ~/actions-runner-cinema-fe/.runner'
```

## Việc A của người dùng

**A1 xong 27/12** (xem trên Console):

| Mục | Cần | Có |
|---|---|---|
| Tín dụng | từ 270 USD | còn 100%, 7.754.701 đ (khoảng 300 USD) |
| CPU vùng `asia-southeast1` / toàn dự án | 8 | 32 / 12 |
| Đĩa SSD | 180 GB | 250 GB |
| IP ngoài | 4 | 4, không dư cho máy thứ năm |
| Compute Engine API, IAP API | bật | đã bật |

**Tới 30/12: xong hết.** A5 bỏ (không dùng Access). A4: người dùng đã chép hai token và tự kiểm đúng đường hầm. A7: đã sinh lại hai mật khẩu.

## Task 8 — kiểm trước khi dựng (30/12, đạt)

Không tạo gì trên GCP.

- **Step 1.** Hạn mức còn nguyên (CPU vùng 32, toàn dự án 12; IP 4; SSD 250 GB), thanh toán gắn với project, chưa có máy, đĩa, IP hay kho nào. IAM API chưa bật, `up.sh` tự bật. NS của tên miền là Cloudflare; sáu địa chỉ có bản ghi, trả 530 vì cụm chưa chạy. Cả ba repo bắt duyệt workflow của người ngoài.
- **Step 2.** `DRY_RUN=1 gcp/up.sh` mã 0: một kho, bốn máy, ba khu `asia-southeast1-a/b/c`; không in bí mật.
- **Step 3.** Tên miền đã điền từ trước (cinema-be#39, cinema-fe#19). `test-render.sh` với Helm 4.3.3: 39 và 72 OK, 0 SAI, không còn chữ `DOMAIN`. `cinema-infra`: 11, 55, 64 OK.
- **Image có sẵn trên GHCR:** `core-api`, `booking-service`, `realtime-gateway` ở `ef017aeedc70`; `payment-mock` ở `221b503d0b1e`; ba app giao diện ở `ea64a9f1c26f`.
- **Lưu ý khi dựng:** máy có hai bản Helm và shell lấy bản cũ 3.12.3 trước. Chạy `export PATH="/opt/homebrew/bin:$HOME/.local/bin:$PATH"` rồi `scripts/check-tools.sh` trước `up.sh`.
- **Chưa kiểm được:** số dư tín dụng (chỉ xem trên Console, lần cuối 27/12 còn 100%).

## Task 9 — dựng cụm và backend (30–31/12, đạt)

Người dùng cho dựng sớm hơn 05/01 với điều kiện: **dựng xong thì tắt, chỉ bật khi họ yêu cầu.** Tắt máy còn tiền ổ đĩa, ước khoảng 5 USD mỗi tuần (bật 24/7 khoảng 57 USD, mỗi giờ bật khoảng 0,3 USD).

- **Khu:** `asia-southeast1-a` hết đĩa SSD mọi cỡ (`ZONE_RESOURCE_POOL_EXHAUSTED`). Người dùng chọn hai khu còn lại: node-1 và node-2 ở b, node-3 và `cinema-ops` ở c (cinema-infra#9). Mất khu b là mất cụm.
- **Step 1 đạt:** `up.sh` mã 0; `verify-gcp-cluster`, `verify-postgres`, `verify-redis quick`, `verify-backup` đều `PASS`; Grafana qua tên miền trả 200.
- **Lỗi tìm ra, đã sửa ở cinema-infra#10:** Prometheus, Loki và phần cấu hình Grafana không đọc được file (`umask 077`); Grafana hết bộ nhớ ở 256 MB, nay 512 MB. `ops/install.sh` giờ chờ cả ba sẵn sàng.
- **IAP báo `4033 not authorized` một lần** khi SSH, thử lại thì được. Gặp lại thì chạy lại lệnh, chưa cần sửa quyền.
- **Bật lại lần đầu (31/12, 13:26):** bốn máy chạy sau khoảng 30 giây, thêm khoảng một phút thì 25/25 pod sẵn sàng, không phải sửa tay. `verify-postgres`, `verify-redis quick`, `verify-backup` `PASS`; `verify-gcp-cluster` báo CoreDNS dồn hai bản vào một nút.
- **CoreDNS dồn nút, sửa ở cinema-infra#11** (chính là M17 của kế hoạch 5): `harden-system.sh` vá `tolerations`, mà k3s đặt lại mục này mỗi lần khởi động, nên CoreDNS bị thay bản và dồn nút. Nay chỉ vá `replicas` với `affinity`, rồi xóa bản thừa nếu có. Khởi động lại k3s trên node-3: ba pod giữ nguyên.
- **Sao lưu:** lịch 02:00 rơi vào lúc cụm tắt; bật lên thì CNPG tự chụp bù (13:27, `completed`).
- **Step 2 đạt:** hai runner `online`, tự lên cùng máy; chạy lại script với token trống thì giữ nguyên. GitHub gỡ runner không kết nối quá 14 ngày.
- **Step 3 đạt:** [lượt deploy đầu](https://github.com/DungTran1504/cinema-be/actions/runs/52919176922), mỗi dịch vụ 43–46 giây. Bốn release `deployed`, số bản 3, 3, 3, 2, trải đều các nút, không pod nào khởi động lại.
- **Step 4 đạt:** `smoke-cluster.sh gcp` `PASS` hai lần, trước và sau khi thử quay lui; đăng nhập chủ nền tảng bằng mật khẩu mới được; hai rạp thử đã khóa.
  - `payment-mock` về `ef017aeedc70` rồi lên lại `221b503d0b1e` qua workflow.
  - Tag không tồn tại: mã 1, Helm tự quay về bản trước sau 48 giây (`DEPLOY_TIMEOUT=45s`).
  - Gọi `pay.<miền>/admin` liên tục 298 lượt suốt ba lần thử: lượt nào cũng có trả lời (401, vì chưa đăng nhập).
- **Step 5 đạt:** tên bất kỳ trả JSON của `core-api` (403 `TENANT_NOT_FOUND`) ⇒ tunnel nhận `*`, không phải khai từng tên.
- **Số đo:** nhật ký bốn dịch vụ 0 `ERROR`, 0 `WARN`. Postgres cao nhất 312/512 MB, kể cả lúc chụp bản đầy đủ. Mỗi nút dùng khoảng 3/8 GB. HPA đưa `booking-service` từ 3 lên 6 bản lúc chạy smoke rồi hạ dần.
- **Tắt lúc 14:08 ngày 31/12**, bật tổng cộng 42 phút. Lần bật sau (02/01) là lần đầu backend khởi động nguội cùng Postgres và Redis: đạt, xem Task 10.
- **Bật lại có thể bị Google báo hết máy** (giống lỗi khu a). Dữ liệu vẫn còn, chờ rồi thử lại; cần demo thì bật từ hôm trước.

## Task 10 — ba trang giao diện trên cụm thật (02/01)

Người dùng dặn giữa chừng: **chưa tắt cụm, chỉ tắt khi họ bảo.** Cụm bật từ 11:33.

- **Khởi động nguội cả cụm (đạt):** bốn máy chạy lúc 11:33:12, 40/40 pod sẵn sàng lúc 11:36:52, không sửa tay. Bốn script kiểm và `smoke-cluster.sh gcp` `PASS`; CoreDNS giữ mỗi nút một bản (cinema-infra#11 chạy đúng khi tắt bật cả cụm). Hai pod `booking-service` bị dừng sau 124 và 125 giây (mã 143) rồi tự lên lại, khớp với giới hạn 120 giây của `startupProbe`.
- **Step 1 đạt:** ba lượt deploy `cinema-fe` xanh, mỗi app hai pod ở hai nút.
- **Step 2 đạt:** `seed-cluster.sh gcp` tạo hai rạp, 322 suất; `smoke-web.sh` với `ACCESS=0`: 20 OK, 0 SAI; `pay.<miền>/admin/chaos` không có mật khẩu trả 401.
- **Step 3 đạt:** file JS lần đầu `MISS`, sau đó `HIT`, `immutable`; `/` và `/index.html` không lưu đệm; file JS không tồn tại trả 404 và không lưu đệm; `http` chuyển sang `https`. Cloudflare không chèn gì: HTML ba app giống hệt trong image.
- **Step 4 đạt:**
  - Khách: mua vé, trả tiền hỏng rồi trả lại, lưu ảnh vé, tra cứu ở máy khác. Ghế đổi màu ở máy kia sau 96–134 ms; bốn lần hai máy bấm cùng lúc, mỗi ghế đúng một người được. Để yên 125 giây vẫn cập nhật.
  - Rạp: bán tại quầy, thối tiền, gọi lệnh in vé đúng một lần (chưa in ra giấy); soát vé nhập tay: sai suất, hợp lệ, đã dùng.
  - Nền tảng: khóa Hải Đăng thì trang khách báo tạm ngưng, giữ ghế qua API trả 409, Mây Xanh vẫn bán; mở khóa bán lại ngay. Màn Tạo rạp mới đã mở xem, không bấm gửi, vì `smoke-cluster.sh` đã tạo rạp qua API.
  - 0 vi phạm CSP, 0 `pageerror`, 0 lỗi 5xx.
- **Step 5 đạt:** Grafana đủ năm bảng, mọi mục tiêu đo `up`, không cảnh báo, `booking_stuck_refunds` bằng 0. Mỗi nút dùng 42–44% RAM, pod giao diện 2 Mi. Kiểm qua API, chưa xem bằng mắt.
- **Step 6 đạt:** `booking-web` về bản cũ rồi lên lại, 29 và 47 giây tính từ lúc bấm; khách mở trang liên tục 252 lượt, lượt nào cũng đủ file.
- **Step 7 (người dùng thử):** tự đăng nhập trang quản trị và trang nền tảng, tạo tài khoản soát vé. Vé họ tự mua (E4, G6) đã soát lúc 12:25. Trên điện thoại báo không lưu được ảnh vé, đã sửa và đưa lên lúc 13:29. Lúc 13:45 có thêm một đơn online (E5, F8), có thể là họ thử lại; chưa nghe họ báo kết quả.
- **Lỗi Lưu vé:** nút chỉ có cách tải file, mà iPhone không đưa file vào Ảnh, còn trang mở trong Zalo thì bấm không ra gì. Nay iPhone mở bảng chia sẻ, Android tải về, trong Zalo hay Telegram thì nhấn giữ vào ảnh. Chrome giả bảy loại máy trên trang thật: 35/35.
- **Nhật ký từ lúc bật:** 0 `ERROR`. Năm `WARN`: bốn của `realtime-gateway` lúc 11:35, khi Redis Sentinel chưa lên, tự hết sau 11 giây; một của `booking-service` lúc 13:10, do lệnh thử gửi sai header.

## Task 7 — diễn tập trên k3d

**Step 1 — chuẩn bị (đạt).** Ổ còn 16 GB. Cụm bật lại sau 9 ngày tắt, đang chạy `0109ad9eba63`. `verify-postgres.sh`, `verify-redis.sh quick`: `PASS`. Trước khi nâng: 1.759 đơn `PAID`, 255 `CANCELLED`, 145 `EXPIRED`; 2.156 vé `VALID`, 8 `USED`; 42 rạp; bốn bất biến đều 0.

- `k3d cluster start cinema` báo `Address already in use`: container `k3d-cinema-tools` còn sót lên trước và chiếm IP cố định `172.24.0.2` của bộ cân bằng tải. Chữa: `docker stop k3d-cinema-tools && docker start k3d-cinema-serverlb`.

**Step 2 — nâng backend lên `66a04055d7e0` (đạt).** Vòng đo 5 lượt mỗi giây vào danh sách phim và sơ đồ ghế, tổng 3.096 lượt:

| # | Dịch vụ | Thời gian | Lỗi | Migration mới, chậm nhất |
|---|---|---|---|---|
| 1 | `booking-service` | 22 giây | 0 | V3–V9, 6 ms |
| 2 | `payment-mock` | 12 giây | 0 | V2–V3, 12 ms |
| 3 | `core-api` | 12 giây | 1 lượt 500 | V6–V10, 5 ms |
| 4 | `realtime-gateway` | 22 giây | 0 | không có |

Sau mỗi lần 60 giây: 0 lỗi, 0 dòng log `ERROR`. Lượt chậm nhất 285 ms. Dữ liệu ở đây ít (khoảng 2.000 đơn), nên thời gian khóa bảng không đại diện cho bảng lớn.

**Step 3 — kiểm backend (đạt).** Số đơn, tiền, vé, rạp khớp từng dòng với trước khi nâng; bất biến vẫn 0; `smoke-cluster.sh k3d` `PASS`. Không có phim ngừng chiếu nào còn suất mở bán, nên không phải lưu lại phim.

**Step 4 — giao diện (đạt).** Image chính thức `8029e759c7af` (amd64, arm64, kéo ẩn danh được), mỗi app 5 giây. `seed-cluster.sh k3d` chạy nhiều lần không lỗi. `smoke-web.sh`: 19 phép kiểm đạt. Lần cài đầu tiên có thể gặp 503 trong một hai giây, vì Traefik chưa kịp thấy pod.

**Step 5 — vòng demo (đạt cả sáu bước).** Chrome, máy tính 1440×900 và điện thoại 390×844:
- Rạp mới mở được ngay sau khi tạo. Quầy giữ ghế thì trang khách đổi màu sau 14–49 ms. Giành cùng một ghế 4 lần, lần nào cũng đúng một bên được.
- Trả tiền qua cổng thật, về trang vé sau 2,1 giây; lưu ảnh vé, in vé 80 mm (kiểm qua PDF), camera giả quét ảnh vé: hợp lệ rồi đã dùng.
- Khóa rạp: ngừng bán, vé cũ vẫn xem được; mở khóa bán lại ngay.
- WebSocket để yên hơn 2 phút vẫn cập nhật.

**Step 6 — CSP (đạt).** 0 vi phạm, 0 lỗi 5xx, 0 `pageerror` ở cả ba app. 20 lỗi console đều do kịch bản gây ra (409 khi giành ghế, 404 khi mở rạp chưa có hoặc file bản cũ).

**Step 7 — thay bản lúc có khách (đạt).**
- Khách giữ hai ghế, thay bản, bấm tiếp: trang tự tải lại, tới màn thanh toán bản mới sau khoảng 130 ms, hai ghế và đồng hồ còn nguyên (cả khi mất cookie giữ pod).
- Khách mới mở trang trong lúc thay bản, 6 lần thay, 2 pod: có cookie `cb-web` thiếu file 0/1.056 lượt; không có cookie 220/1.074 lượt. Trước khi có cookie, lỗi này là trang trắng.

**Step 8 — quay lui (đạt).**
- `booking-service` về `4419d8a692fd` trên DB đã có V9: chạy được, Flyway báo DB mới hơn và bỏ qua. Đưa lại bản mới, rồi thử tag không tồn tại: Helm tự quay về. Cả ba lượt: 0 lỗi trên 987 lượt gọi.
- `booking-web` đổi qua lại hai bản, và tag không tồn tại: tự quay về, trang vẫn chạy.

**Step 9 — sức chứa (đạt).** Pod giao diện dùng 2 Mi RAM mỗi pod.

### Lỗi tìm ra

| Lỗi | Xử lý |
|---|---|
| Vé tách in mã của cả đơn; gõ tay mã đó là soát luôn vé người đi cùng | cinema-fe#18 |
| Lịch chiếu hở nền bên phải khi khung rộng hơn trục giờ | cinema-fe#18 |
| Thẻ phim trên điện thoại: thể loại dài xuống dòng thì dấu chấm nằm trơ cuối dòng trên | để lại, đúng bản thiết kế |

### Chưa kiểm được trên k3d

- Nhiều bản Traefik (GCP có 3): cập nhật lệch nhau vài trăm mili giây thì khách mới vẫn có thể gặp trang trắng, tải lại là hết. Nút chết đột ngột: khách đang gắn với pod ở nút đó lỗi khoảng 20 giây (ước tính).
- Tên miền gốc, Cloudflare, workflow `deploy` của `cinema-fe`: đã kiểm trên cụm thật ở Task 9, 10. Phần còn lại ở mục Kết quả.
