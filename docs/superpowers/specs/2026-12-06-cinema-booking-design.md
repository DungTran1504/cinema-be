# Hệ thống đặt vé xem phim đa rạp — Bản thiết kế

- Ngày: 06/12/2026
- Trạng thái: bản nháp, chờ duyệt
- Phạm vi: bản đầu tiên (v1) + phòng thí nghiệm DevOps trên Google Cloud

---

## 1. Mục đích

Hai giai đoạn nối tiếp:

1. **Phòng thí nghiệm DevOps.** Dùng một hệ thống đặt vé thật làm "bài thi" để dựng và quan sát Kubernetes, CI/CD, HA trên 3 VM Google Cloud: hệ thống phản ứng ra sao khi tải tăng vọt, khi một thành phần chết, khi deploy bản mới.
2. **Sản phẩm bán cho rạp** (phần mềm dạng dịch vụ, nhiều rạp dùng chung một hệ thống) nếu giai đoạn 1 chạy ổn.

Bài toán được chọn vì hội tụ cả hai mặt: giao diện trực quan (sơ đồ ghế) và độ khó phân tán (giữ ghế tạm, chống bán trùng giữa nhiều máy, sơ đồ ghế realtime, CI/CD tách riêng FE/BE).

**Thành công nghĩa là:**

- Không bao giờ bán trùng một ghế, ở mọi mức tải và mọi sự cố đã thử.
- Không mất đơn đã thanh toán khi một VM chết.
- Đo được trần tải thật của cụm 3 VM và chỉ ra được điểm nghẽn.
- Deploy FE/BE độc lập, không gián đoạn người dùng (trừ việc kết nối realtime tự nối lại).
- Đủ tính năng để demo trọn vòng cho một rạp: rạp tạo suất chiếu → khách online và quầy tranh ghế → trả tiền → soát vé vào phòng.

**Khi thiếu thời gian, đủ tính năng demo trọn vòng được ưu tiên hơn số thí nghiệm chạy trên cụm** (người dùng chọn). Thí nghiệm trên cụm bị cắt theo thứ tự ưu tiên ở §16; mốc lên cụm ở §17.

## 2. Mục tiêu, không làm, phản mục tiêu

**Mục tiêu v1**

- Trang bán vé riêng cho từng rạp (khách xem phim).
- Trang quản trị rạp, gồm màn hình bán vé tại quầy và soát vé bằng QR.
- Trang quản trị nền tảng (chủ hệ thống tạo/khóa rạp).
- Cổng thanh toán giả lập, có các "nút vặn" tạo sự cố.
- Cụm k3s HA trên 3 VM, CI/CD tách FE/BE (GitHub Actions + Helm), tự scale theo tải (HPA), giám sát, bộ thí nghiệm tải + sự cố có tiêu chí đạt/không đạt.

**Không làm trong v1** (để sau, không làm đổi kiến trúc)

- Combo bắp nước, voucher/khuyến mãi, thành viên tích điểm, hoàn/đổi vé theo yêu cầu khách.
- Tài khoản khách hàng (v1 khách đặt vé không cần đăng nhập — xem §8.1), gửi email/SMS vé.
- App mobile (chỉ chuẩn bị API — xem §15), sàn chung nhiều rạp, tên miền riêng của rạp.
- Cổng thanh toán thật (VNPay/MoMo).
- Bán tại quầy khi mất mạng.
- Luật chọn ghế kiểu "không được để trống 1 ghế lẻ".
- Mức tải trên ~10.000 người cùng lúc, phòng chờ ảo.
- Môi trường staging riêng trên cloud (RAM không đủ — thử trên máy local).

**Phản mục tiêu** (xảy ra là thất bại, dù mọi thứ khác chạy)

- Khách đã trả tiền mà không có ghế, và không được hoàn tiền tự động.
- Hai vé hợp lệ cho cùng một ghế của cùng một suất.
- Một rạp nhìn thấy hoặc sửa được dữ liệu của rạp khác.
- Tốn tiền thật ngoài tên miền và phần tín dụng 300 USD.
- Hệ thống chỉ chạy được trên đúng 3 VM này — không chuyển được sang GKE / Cloud SQL / Memorystore khi bán thật.

## 3. Ràng buộc

- **Ngân sách:** gói dùng thử Google Cloud 300 USD, đã kích hoạt, **hết hạn 10/02/2027**. Hết hạn mà không nâng cấp thì tài khoản dùng thử tự đóng. Mọi phần mềm phải miễn phí/mã nguồn mở; dịch vụ ngoài chỉ dùng gói miễn phí (Cloudflare, GitHub, GHCR). Chi phí túi duy nhất: tên miền.
- **Lịch:** Tết Đinh Mùi 06/02/2027 ⇒ các thí nghiệm trên cụm phải xong trước ~03/02/2027.
- **Người làm:** một người, code chủ yếu bằng AI.
- **Ngôn ngữ:** backend Java Spring Boot (người làm thạo nhất). Frontend Angular.
- **Redis:** dùng Redis (không thay bằng Valkey) — Redis 8 theo giấy phép AGPLv3, dùng nguyên bản không sửa.
- **Mobile sau này:** API phải dùng chung được cho web và app mobile.
- **Máy nhỏ:** cụm là 3 VM 2 vCPU / 8 GB ⇒ mọi thành phần chọn bản nhẹ, có giới hạn RAM rõ ràng.

## 4. Các phương án đã cân nhắc

| Quyết định | Các phương án | Chọn | Ai chọn, vì sao |
|---|---|---|---|
| Chia backend | A. Một ứng dụng chia module · **B. Tách 3 service theo tải** · C. Microservices đầy đủ + Kafka | **B** | Người dùng. Deploy từng phần độc lập; khách không rớt realtime khi deploy API; đường nóng (đặt vé) tách riêng. Chấp nhận: tốn RAM gần gấp đôi A, gọi nhau qua mạng, nhiều pipeline. C bị loại vì nhiều JVM + Kafka không vừa 3 máy 8 GB. |
| Nơi lưu "ghế đang giữ" | **A. PostgreSQL là chốt cuối** · B. Redis giữ ghế, Postgres chốt khi thanh toán | **A** | Người dùng. Redis Sentinel sao chép bất đồng bộ ⇒ đổi máy chủ có thể mất lượt giữ ghế ⇒ khách trả tiền xong mới biết mất ghế. Chấp nhận: mọi lượt giữ ghế dồn vào Postgres. |
| Mô hình bán | **A. Mỗi rạp một trang bán vé riêng** · B. Sàn chung | **A** | Người dùng. Khớp mô hình rạp trả tiền; dữ liệu mỗi rạp tách bạch; dữ liệu thiết kế đa rạp nên sau vẫn mở sàn được. |
| Cổng vào | Google Load Balancer · Tự cài Nginx/HAProxy · **Cloudflare Tunnel** | **Cloudflare Tunnel** | Người dùng (để miễn phí). Nginx/HAProxy trên 1 VM bị loại vì thành điểm chết duy nhất, phá bài test HA. |
| Kho image | Artifact Registry · **GHCR** | **GHCR, image private** | Người dùng. Private vì image chứa `.jar`, public thì ai cũng dịch ngược được mã sản phẩm. |
| Phân giai đoạn hạ tầng | Cụm chạy suốt · 1 VM 4 GB lúc code rồi bung cụm · **Code trên máy local rồi bung cụm** | **Local → cụm** | Người dùng chọn hướng phân giai đoạn; mình chỉnh: 1 VM e2-medium 4 GB không chạy nổi 4 JVM + Postgres + Redis + k3s. |
| Cách deploy | ArgoCD kéo từ repo GitOps (pull) · **GitHub Actions + Helm đẩy qua runner tự host (push)** | **Actions + Helm** | Người dùng chọn 08/12 (cách phổ biến ngoài thực tế, ít thành phần hơn: bỏ ArgoCD và Sealed Secrets). Runner tự host nằm trong mạng nội bộ, tự kết nối ra GitHub nên cụm vẫn không mở cổng vào. Chấp nhận: không tự sửa khi ai đó chỉnh tay trong cụm; rollback bằng `helm rollback`. 09/12: giống GitLab của công ty — CI tự build image sau mỗi merge vào `main`, **deploy bấm tay theo từng service** (workflow `deploy`, form Run workflow: môi trường + tick service + tag, để trống = bản mới nhất, điền tag cũ = quay về). Code đi qua nhánh + PR; chỉ merge vào `main` khi CI xanh và người dùng duyệt (repo public để bật luật bảo vệ nhánh miễn phí). |
| Bản Kubernetes | **k3s** · kubeadm gốc · GKE | **k3s** | Lựa chọn của mình. Nhẹ, vẫn là k8s chuẩn, HA với etcd nhúng (2/3). kubeadm nặng hơn, dựng lâu hơn; GKE giấu phần điều khiển cụm — mất ý nghĩa học vận hành. |

## 5. Kiến trúc tổng quan

```
Khách / Thu ngân / Soát vé / Quản trị rạp / Quản trị nền tảng
            │  HTTPS + WSS
            ▼
  Cloudflare (DNS, TLS *.<domain>, Tunnel)  ◄── kết nối ra ──  cloudflared ×3 (mỗi VM một bản)
                                                                     │
┌────────────── Cụm k3s HA — asia-southeast1, 3 VM ở 2 zone ─────────┼──────────────┐
│ Traefik                                                                           │
│   <rạp>.<domain>     /           → booking-web (nginx)                            │
│                      /api/v1/core/**    → core-api ×3                             │
│                      /api/v1/booking/** → booking-service ×3                      │
│                      /ws                → realtime-gateway ×3                     │
│   admin.<domain>     → cinema-admin (gồm Bán tại quầy, Soát vé) + cùng /api, /ws  │
│   platform.<domain>  → platform-admin + /api                                      │
│   pay.<domain>       → payment-mock ×2                                            │
│                                                                                   │
│ PostgreSQL — CloudNativePG: 1 chính + 2 phụ (≥1 phụ đồng bộ)                       │
│ Redis 8 — Sentinel: 1 master + 2 replica + 3 sentinel                             │
│ Runner GitHub Actions tự host (chỉ chạy bước deploy) · Grafana Alloy (metric + log) │
└───────────────────────────────────────────────────────────────────────────────────┘
      ▲ k6 bắn thẳng qua mạng nội bộ          │ metric + log qua mạng nội bộ
      │                                       ▼
  VM4 (ngoài cụm, chỉ bật khi thí nghiệm): k6 · Prometheus · Loki · Grafana
  (Grafana mở qua Cloudflare Tunnel, chỉ có mật khẩu)
```

Giao tiếp giữa các service:

- `core-api` → `booking-service`: gọi HTTP nội bộ khi mở bán suất chiếu (§7.2).
- `booking-service` → Redis Pub/Sub: phát thay đổi ghế sau khi commit.
- `realtime-gateway` ← Redis Pub/Sub; lấy ảnh chụp sơ đồ ghế từ `booking-service` (qua cache Redis).
- `booking-service` ↔ `payment-mock`: tạo thanh toán, nhận webhook, hỏi trạng thái, hoàn tiền.
- Endpoint `/internal/**` không đi qua Traefik; chặn thêm bằng NetworkPolicy + token nội bộ.

**Nguyên tắc dữ liệu:** PostgreSQL là nguồn sự thật duy nhất. **Mất toàn bộ Redis không được mất dữ liệu nghiệp vụ** — chỉ chậm realtime và mất cache; Redis không bật lưu đĩa.

## 6. Mô hình đa rạp

- **Khách hàng của nền tảng (tenant)** = một doanh nghiệp rạp (chuỗi hoặc rạp độc lập). Cấu trúc: Tenant → Cụm rạp → Phòng chiếu → Sơ đồ ghế. Phim và suất chiếu thuộc tenant; suất chiếu gắn vào phòng. Rạp độc lập = tenant có đúng một cụm.
- **Một database dùng chung, mỗi bảng có `tenant_id`.** Ép ở tầng ứng dụng (mọi truy vấn đều lọc theo tenant) và **Row-Level Security của PostgreSQL làm lưới an toàn thứ hai** (đặt `app.tenant_id` trong mỗi giao dịch). Job nền chạy qua nhiều rạp (quét hết hạn, đối soát, đo bất biến) dùng một role DB riêng được bỏ qua RLS, chỉ cấp cho job nền. *(Lựa chọn của mình.)*
- **Xác định tenant:** web khách đi qua `<slug>.<domain>`; FE đọc slug từ Host và gửi kèm header `X-Tenant` trong mọi lời gọi công khai. Lời gọi của nhân viên lấy tenant từ JWT; header khác JWT ⇒ từ chối. App mobile sau này gửi `X-Tenant` y như vậy. *(Lựa chọn của mình.)*
- Slug dành riêng, rạp không được dùng: `admin`, `platform`, `pay`, `grafana`, `www`, `api`.
- Tên miền con chỉ một cấp (`<slug>.<domain>`) để chứng chỉ miễn phí của Cloudflare phủ được.

## 7. Thành phần

### 7.1 Frontend — một workspace Angular, 3 ứng dụng

| Ứng dụng | Người dùng | Chức năng v1 |
|---|---|---|
| `booking-web` | Khách xem phim | Chọn cụm rạp → phim → suất chiếu → sơ đồ ghế realtime → giữ ghế → nhập thông tin → thanh toán giả lập → trang vé có QR; tra cứu vé bằng mã đơn + SĐT |
| `cinema-admin` | Chủ rạp, quản lý cụm, thu ngân, soát vé | Cụm rạp; phòng chiếu + **trình vẽ sơ đồ ghế** (thường / VIP / đôi, lối đi, ghế hỏng); phim; suất chiếu + giá; đơn hàng; doanh thu cơ bản; **Bán tại quầy**; **Soát vé** (quét QR bằng camera trình duyệt); quản lý nhân viên |
| `platform-admin` | Chủ nền tảng | Tạo / khóa / mở tenant; cấu hình merchant thanh toán giả lập theo tenant; xem tình trạng |

Thư viện dùng chung: component sơ đồ ghế (dùng cho cả khách, quầy, trình vẽ), client API, client WebSocket (tự nối lại, đồng bộ theo phiên bản). Mỗi ứng dụng build thành một image nginx riêng.

Giao diện được thiết kế bằng Claude Design theo bản yêu cầu UI/UX `2026-12-07-cinema-booking-ui-ux-brief.md` (cùng thư mục). Màn nào đã chốt thiết kế mới code giao diện màn đó.

### 7.2 `core-api` — danh mục và quản trị

- Tenant, cụm rạp, phòng, sơ đồ ghế, phim, suất chiếu, bảng giá, người dùng nhân viên, phân quyền, báo cáo doanh thu (đọc từ `booking-service` qua API).
- Phát JWT cho nhân viên (§11).
- **Vòng đời suất chiếu:** `DRAFT` → (rạp bấm Mở bán) → `ON_SALE` → `CLOSED` (hết giờ bán) / `CANCELLED` (chỉ khi chưa bán vé nào trong v1).
  - Mở bán: `core-api` gọi `PUT /internal/showtimes/{id}/inventory` của `booking-service` với danh sách ghế + giá đã chụp lại tại thời điểm mở bán. Lời gọi **idempotent**; thành công mới chuyển `ON_SALE`; thất bại thì giữ `DRAFT` và cho thử lại.
  - Sau khi mở bán, sửa sơ đồ phòng không ảnh hưởng suất đã mở (đã chụp lại).
- **Giá:** mỗi cụm rạp có bảng giá mặc định theo loại ghế; khi tạo suất chiếu, giá được chép sang và sửa được cho suất đó. Ghế đôi là **một đơn vị bán**, chiếm 2 ô, một giá. *(Lựa chọn của mình.)*

### 7.3 `booking-service` — đường nóng

Giữ ghế, nhả ghế, đơn hàng, thanh toán, vé, soát vé, bán tại quầy. Chi tiết ở §8. Chạy job nền (quét hết hạn, đối soát thanh toán) với **khóa chạy một bản** (ShedLock trên Postgres) để 3 bản không chạy trùng.

### 7.4 `realtime-gateway` — WebSocket

Chi tiết ở §9. Không có database riêng; chỉ đọc Redis và gọi `booking-service` lấy ảnh chụp.

### 7.5 `payment-mock` — cổng thanh toán giả lập

Chi tiết ở §10. Có schema riêng trong cùng cụm Postgres.

### 7.6 Chung cho các service Spring

- Spring Boot bản ổn định mới nhất, Java 21+ LTS, bật virtual threads.
- Mỗi service một schema Postgres riêng, **không service nào đọc schema của service khác**.
- Flyway chạy migration lúc khởi động. Quy tắc deploy không gián đoạn: thay đổi schema theo kiểu mở rộng trước – thu hẹp sau (không xóa/đổi tên cột trong cùng bản phát hành với code dùng nó).
- Image build bằng Jib (không cần Dockerfile), giới hạn RAM 768 Mi mỗi pod, `MaxRAMPercentage=50` *(13/12, sau E2: ngoài heap đo được ~320 MB — metaspace + code cache ~143 MB, native ~175 MB — nên heap 75% của 640 Mi có thể vượt giới hạn và bị OOMKilled; heap 384 MB gấp ~3 lần heap dùng lúc đỉnh)*.
- Tắt êm: `server.shutdown=graceful`, `preStop` chờ vài giây để Traefik bỏ pod khỏi danh sách trước khi tắt.
- Log JSON, luôn có `tenant`, `showtimeId`, `holdId`, `orderId` khi có.

## 8. Giữ ghế và chống bán trùng

### 8.1 Ai giữ ghế

- **Khách online không cần tài khoản.** Lần giữ ghế đầu tiên trả về một `holdToken` (chuỗi ngẫu nhiên, lưu băm trong DB, FE giữ trong `sessionStorage`). Mọi thao tác tiếp theo trên lượt giữ đó phải có token này. Thông tin liên hệ (họ tên, SĐT, email) nhập ở bước thanh toán. *(Lựa chọn của mình — tài khoản khách để sau, làm cùng app mobile.)*
- **Thu ngân** giữ ghế bằng chính API đó, chủ lượt giữ là tài khoản thu ngân. ⇒ Online và quầy **tranh nhau trên cùng một đường**, ai giữ trước được trước; quầy không được giành ghế khách online đang giữ.

### 8.2 Dữ liệu chính (schema `booking`)

- `seat_inventory(tenant_id, showtime_id, seat_id, seat_label, seat_type, price, status, hold_id, hold_expires_at, updated_at)` — khóa chính `(showtime_id, seat_id)`.
  - `status`: `AVAILABLE` · `HELD` · `PENDING_PAYMENT` · `SOLD` · `BLOCKED`.
- `showtime_state(showtime_id, version, sales_status)` — `version` tăng trong **cùng giao dịch** với mỗi thay đổi ghế.
- `hold(id, tenant_id, showtime_id, owner_type ONLINE|COUNTER, owner_ref, token_hash, status ACTIVE|CONVERTED|EXPIRED|RELEASED, expires_at)`.
- `orders(id, tenant_id, code, showtime_id, hold_id, channel ONLINE|COUNTER, status, amount, customer_name, phone, email, created_by)`.
  - `status`: `PENDING_PAYMENT` · `PAID` · `EXPIRED` · `PAID_NO_SEAT` · `REFUNDED` · `CANCELLED`.
- `payment(id, order_id, provider_txn_id UNIQUE, status, amount)` và `payment_event(provider_event_id UNIQUE, …)` để webhook idempotent.
- `ticket(id, tenant_id, order_id, showtime_id, seat_id, qr_payload, status VALID|USED|VOID, used_at)` với **chỉ mục unique một phần `(showtime_id, seat_id) WHERE status <> 'VOID'`** — chốt chặn cuối cùng, kể cả khi logic phía trên sai.

### 8.3 Luồng online

1. **Bấm vào ghế = giữ ghế ngay** (người khác thấy ghế đổi màu ngay). Bấm lại = nhả ghế đó. *(Lựa chọn của mình: đẹp hơn cho demo realtime, và tạo nhiều tranh chấp hơn cho thí nghiệm.)*
   ```sql
   UPDATE seat_inventory
      SET status='HELD', hold_id=:holdId, hold_expires_at=:holdExpiresAt
    WHERE showtime_id=:sid AND seat_id = ANY(:seatIds)
      AND (status='AVAILABLE' OR (status='HELD' AND hold_expires_at < now()))
   RETURNING seat_id;
   ```
   Số dòng trả về khác số ghế yêu cầu ⇒ ROLLBACK, trả 409 kèm danh sách ghế đã bị lấy. Khi giữ nhiều ghế một lúc (quầy), khóa dòng theo thứ tự `seat_id` để tránh deadlock.
2. Thời hạn giữ: **10 phút tính từ ghế đầu tiên**, bấm thêm ghế không gia hạn. Tối đa **8 ghế** một lượt. Cả hai cấu hình được theo tenant.
3. **Bắt đầu thanh toán:** tạo đơn `PENDING_PAYMENT`, ghế chuyển `PENDING_PAYMENT`, hạn mới = bây giờ + **15 phút** (cửa sổ thanh toán). Ghế ở trạng thái này **không ai giữ đè được**, kể cả khi đã quá hạn — chỉ job đối soát mới được nhả (bước 5).
4. **Webhook thanh toán thành công** (idempotent theo `provider_event_id`), trong một giao dịch:
   - Đơn còn `PENDING_PAYMENT` và ghế vẫn thuộc lượt giữ ⇒ ghế `SOLD`, tạo vé, đơn `PAID`.
   - Đơn đã `EXPIRED` (ghế đã bị nhả): thử lấy lại đúng các ghế đó nếu còn trống ⇒ `PAID`; không lấy được ⇒ `PAID_NO_SEAT` ⇒ tự gọi hoàn tiền ⇒ `REFUNDED`, trang vé báo rõ cho khách.
   - Thanh toán **thất bại hoặc khách bấm Hủy** ⇒ đơn `CANCELLED`; nếu hạn 10 phút của lượt giữ ban đầu còn thì ghế quay lại `HELD` (lượt giữ `ACTIVE` lại, khách thử thanh toán lại được), hết hạn thì `AVAILABLE`. *(Lựa chọn của mình.)*
5. **Job quét hết hạn** (mỗi ~15 giây, chạy một bản):
   - Ghế `HELD` quá hạn ⇒ `AVAILABLE`, phát sự kiện (chỉ để giao diện cập nhật kịp; tính đúng đã nằm ở câu UPDATE bước 1).
   - Đơn `PENDING_PAYMENT` quá cửa sổ + 2 phút ân hạn ⇒ **hỏi trạng thái bên cổng thanh toán trước**: đã trả ⇒ xử lý như bước 4; chưa ⇒ đơn `EXPIRED`, ghế `AVAILABLE`.

### 8.4 Bán tại quầy

Thu ngân chọn ghế (giữ như bước 1, chủ là thu ngân) → chọn hình thức **Tiền mặt / Thẻ tại quầy** → bấm Xác nhận ⇒ trong một giao dịch: ghế `SOLD`, tạo vé, đơn `PAID`, kênh `COUNTER`. In vé qua hộp thoại in của trình duyệt.

### 8.5 Soát vé

Mã QR chứa `ticketId` + chữ ký HMAC. Quét ⇒ `UPDATE ticket SET status='USED' WHERE id=:id AND status='VALID'` (một lần duy nhất, an toàn khi quét trùng ở hai cửa). Vé sai suất / sai rạp / đã dùng ⇒ báo rõ.

### 8.6 Bất biến phải luôn đúng (được đo liên tục — §13)

- Mỗi `(suất, ghế)` có tối đa một vé không `VOID`.
- Mọi đơn `PAID` có đủ vé; mọi đơn `PAID_NO_SEAT` được hoàn tiền trong vài phút.
- Không đơn nào nằm `PENDING_PAYMENT` quá cửa sổ + 5 phút.

## 9. Realtime

- **Giao thức:** WebSocket thuần, thông điệp JSON — app mobile nối được, không phụ thuộc thư viện riêng của framework.
- Client gửi `{"type":"subscribe","showtimeId":…}`. Gateway trả `snapshot` (toàn bộ trạng thái ghế + `version`), sau đó đẩy `delta` `{version, changes:[{seatId,status}]}`.
- `booking-service` phát `delta` lên kênh Redis `seat:{showtimeId}` **sau khi commit**. Mỗi bản gateway đăng ký `PSUBSCRIBE seat:*` một lần và phát cho các client đang theo dõi suất đó.
- **Redis Pub/Sub có thể rơi tin** (kể cả khi Sentinel đổi máy chủ) ⇒ client so `version`: lệch (không phải `cũ + 1`) ⇒ xin lại `snapshot`. Thêm đồng bộ định kỳ mỗi ~30 giây cho chắc.
- Ảnh chụp sơ đồ ghế cache trong Redis kèm `version`; `booking-service` xóa cache sau mỗi commit.
- Ping mỗi ~25 giây (Cloudflare cắt kết nối im lặng ~100 giây).
- **Khi pod gateway bị tắt** (deploy, VM chết): gửi `{"type":"reconnect"}` rồi đóng; client tự nối lại với độ trễ ngẫu nhiên tăng dần, rồi `subscribe` lại và nhận `snapshot`.
- Sơ đồ ghế là thông tin công khai, không cần đăng nhập để theo dõi; có giới hạn số kết nối và số tin theo IP.

## 10. Cổng thanh toán giả lập

- Service Spring riêng (`payment-mock`), 2 bản, mô phỏng luồng kiểu VNPay:
  1. `booking-service` gọi `POST /api/payments` (số tiền, mã đơn, `returnUrl`, `ipnUrl`, chữ ký) → nhận `payUrl`.
  2. Khách sang `pay.<domain>/pay/{id}`, bấm **Thanh toán thành công** hoặc **Hủy**.
  3. Mock chuyển khách về `returnUrl` (có chữ ký) và gửi **webhook** có chữ ký HMAC-SHA256 tới `ipnUrl`, thử lại có giãn cách đến khi nhận 200.
  4. `GET /api/payments/{id}` — hỏi trạng thái (dùng cho đối soát). `POST /api/payments/{id}/refund` — hoàn tiền.
- **Nút vặn sự cố** (đặt chung trên trang quản trị của mock, hoặc ghi đè theo từng giao dịch khi chạy thí nghiệm): trễ webhook (ms), tỉ lệ thất bại (%), gửi trùng N lần, không gửi webhook, gửi sai thứ tự, sai chữ ký.
- `POST /api/payments/{id}/simulate?result=success|fail` để k6 thanh toán không cần trình duyệt (chỉ bật ở chế độ thí nghiệm).
- Mỗi tenant có mã merchant + khóa bí mật riêng, cấu hình ở `platform-admin` — giống thực tế mỗi rạp có merchant VNPay riêng. *(Lựa chọn của mình.)*
- `returnUrl` cấu hình được theo lời gọi ⇒ app mobile sau này dùng deep link.

## 11. Xác thực và phân quyền

- **Nhân viên:** email + mật khẩu (bcrypt). `core-api` phát JWT ký bất đối xứng (access ~15 phút, refresh ~7 ngày xoay vòng, lưu DB); `booking-service` và `realtime-gateway` tự kiểm bằng khóa công khai (JWKS).
- **Vai trò:** `PLATFORM_ADMIN` · `TENANT_OWNER` · `CINEMA_MANAGER` (giới hạn theo cụm rạp) · `CASHIER` · `TICKET_CHECKER`.
- **Khách:** không đăng nhập ở v1, quyền trên lượt giữ dựa vào `holdToken`; tra cứu vé bằng mã đơn + SĐT.
- Token đi qua header `Authorization: Bearer`, không dựa vào cookie (để mobile dùng chung).
- Chống spam giữ ghế: giới hạn tốc độ theo IP và theo `holdToken` bằng Redis. IP thật lấy từ `CF-Connecting-IP` (đi qua Cloudflare) hoặc `X-Forwarded-For` do Traefik gắn (đi đường nội bộ). Ở chế độ thí nghiệm, nới giới hạn cho dải IP nội bộ của VM4 (k6 bắn từ một máy), trừ khi thí nghiệm chính là kiểm chống spam. *(Lựa chọn của mình.)*

## 12. Hạ tầng Google Cloud

| Máy | Loại | Vai trò | Khi nào bật |
|---|---|---|---|
| VM1, VM2, VM3 | e2-standard-2 (2 vCPU, 8 GB), đĩa 50 GB pd-balanced, Ubuntu LTS | Nút k3s (vừa điều khiển vừa chạy ứng dụng) | Từ tuần dựng cụm đến hết thí nghiệm |
| VM4 | e2-medium (2 vCPU, 4 GB) | k6, Prometheus, Loki, Grafana (Docker Compose) | Khi thí nghiệm |

- Vùng **asia-southeast1 (Singapore)**, **3 VM ở 2 zone** (b, b, c) ⇒ chịu được mất một máy, **không** chịu được mất zone b. Thiết kế đầu là 3 zone; ngày 30/12 zone a hết ổ đĩa SSD nên người dùng chọn dựng ở hai zone còn lại.
- IP ngoài tạm thời để VM ra internet (kéo image, `cloudflared`). Tường lửa **chặn mọi kết nối vào từ internet**; SSH qua IAP. Không mở cổng web nào — mọi truy cập vào đi qua Cloudflare Tunnel.
- **k3s HA:** 3 server, etcd nhúng; tắt ServiceLB; giữ Traefik; lưu trữ local-path.
- **PostgreSQL:** CloudNativePG, 3 instance (mỗi nút một), **≥1 bản phụ đồng bộ** — giao dịch chỉ xác nhận khi đã có ở ít nhất một bản phụ. Ứng dụng nối qua service `-rw` (luôn trỏ bản chính) và tự thử lại khi mất kết nối lúc đổi bản chính. Sao lưu (base backup + WAL) lên **Google Cloud Storage** (29/12 đổi từ Cloudflare R2 vì R2 đòi khai thẻ). *(Lựa chọn của mình.)*
- **Redis 8 Sentinel:** 1 master + 2 replica + 3 sentinel, mỗi nút một bộ; không lưu đĩa. Tránh các chart/image Bitnami (danh mục image miễn phí của Bitnami đã thu hẹp từ 2025) — dùng image Redis chính thức + một operator hoặc manifest tự viết.
- **cloudflared:** Deployment 3 bản, mỗi nút một bản, cùng một tunnel; trỏ `*.<domain>` và `<domain>` về Traefik. Thêm một `cloudflared` trên VM4 cho `grafana.<domain>`, chỉ có mật khẩu (29/12 bỏ Cloudflare Access vì đòi khai thẻ).
- **Secret:** không nằm trong git và không nằm trong GitHub. Giá trị gốc giữ ở file env ngoài repo trên máy quản trị; script tạo thẳng Secret trong cụm; chart Helm chỉ tham chiếu tên Secret. *(Lựa chọn của mình, đi cùng quyết định Actions + Helm.)*
- **Lưu ý RAM mỗi nút (ước):** k3s+etcd ~0,8 GB · 3 service Spring ~1,6–1,9 GB · Postgres ~1 GB · Redis+Sentinel ~0,3 GB · Traefik, cloudflared, Alloy, nginx FE ~0,4 GB · runner GitHub Actions ~0,2 GB ⇒ ~4–4,5 GB / 8 GB. Mọi pod phải đặt `requests/limits`.

- **Lựa chọn khi lập kế hoạch 5 (08/12):** hạ tầng GCP dựng bằng `gcloud` trong bash (không Terraform, ít công cụ); API k3s chỉ truy cập qua đường hầm IAP; Traefik 3 bản, Service NodePort 30080 để VM4 bắn thẳng vào 3 nút; CoreDNS 3 bản; pod ứng dụng rời nút chết sau 30 giây; runner GitHub Actions chạy systemd trên node-1 (node-1 chết thì tạm không deploy, ứng dụng vẫn chạy); sao lưu Postgres dùng Barman sẵn có của CNPG 1.30 (ngừng phát triển, gỡ ở 1.32 — chuyển sang plugin khi nâng bản, khỏi cài cert-manager lúc này). *(Lựa chọn của mình.)*

**Máy local (giai đoạn code):** Docker Compose trong repo backend chạy Postgres, Redis, 4 service; FE chạy `ng serve` có proxy. Dùng k3d trên máy để thử chart Helm, runner tự host và thí nghiệm tính đúng trước khi lên cloud. Cần ~8–10 GB RAM trống.

## 13. CI/CD

- **3 repo private trên GitHub:**
  - `cinema-fe` — workspace Angular (3 ứng dụng + thư viện dùng chung).
  - `cinema-be` — Maven nhiều module: `common`, `core-api`, `booking-service`, `realtime-gateway`, `payment-mock`.
  - `cinema-infra` — script dựng cụm, chart hạ tầng trong cụm (CNPG, Redis, cloudflared, Alloy), script tạo Secret. Chart của từng ứng dụng nằm trong repo ứng dụng đó (`cinema-be/deploy/`, `cinema-fe/deploy/`).
- **GitHub Actions**, lọc theo đường dẫn: chỉ ứng dụng/service nào đổi mới build (đổi `common` ⇒ build lại cả 4 service). Các bước: lint → test (Testcontainers cho Postgres/Redis) → build image → đẩy lên GHCR gắn tag theo commit SHA → `helm upgrade` service đó (chỉ bước này chạy trên runner tự host). Hạn mức miễn phí 2.000 phút/tháng cho repo private — cần cache Maven/npm.
- **Helm:** mỗi service là một release riêng (deploy và rollback độc lập). `helm upgrade --wait` kèm tự quay về bản trước khi deploy hỏng. **Rollback = `helm rollback <service>`.** Runner chết ⇒ tạm không deploy được, ứng dụng vẫn chạy. *(Người dùng chọn 08/12, thay ArgoCD.)*
- **Tự scale:** HPA theo CPU cho `booking-service` và `realtime-gateway` (metrics-server có sẵn trong k3s); `core-api`, `payment-mock` số bản cố định. Số VM cố định 3 ⇒ chỉ scale pod trong sức chứa 3 máy, không tự thêm máy. *(Người dùng yêu cầu 08/12.)*
- **Deploy không gián đoạn:** RollingUpdate `maxUnavailable: 0`, readiness chỉ gồm trạng thái ứng dụng — không gồm DB/Redis *(13/12, sau E1: pool DB cạn ⇒ cả 2 pod rút khỏi Service ⇒ 503; DB dùng chung nên rút pod không cứu được gì; lúc khởi động Flyway đã buộc DB phải kết nối được)*, PodDisruptionBudget giữ ≥2/3 bản, tắt êm (§7.6).
- Kéo image private từ GHCR bằng token GitHub chỉ có quyền đọc package.

## 14. Giám sát

- **Trong cụm:** Grafana Alloy chạy trên mọi nút — thu metric (pod, kubelet/cAdvisor, node, kube-state-metrics, CNPG, Redis exporter) và log, đẩy sang VM4 qua mạng nội bộ.
- **VM4:** Prometheus (nhận remote-write), Loki, Grafana. Đặt ngoài cụm để **khi giết một VM vẫn nhìn thấy nó chết**.
- **Bảng điều khiển:**
  - Cụm và nút (CPU, RAM, mạng, pod khởi động lại).
  - Từng service: số request, tỉ lệ lỗi, độ trễ p50/p95/p99.
  - Nghiệp vụ đặt vé: lượt giữ/giây, lượt giữ bị từ chối/giây, giữ → thanh toán → thành công, webhook trùng, đơn `PAID_NO_SEAT`, ghế được job nhả.
  - PostgreSQL: độ trễ sao chép, lần đổi bản chính, kết nối. Redis: đổi master, kết nối.
  - Realtime: số kết nối, độ trễ từ commit đến lúc gateway gửi tin.
- **Đo bất biến (§8.6)** bằng một job định kỳ xuất metric: `double_sold_seats` (phải luôn = 0), `paid_orders_missing_tickets`, `stuck_pending_orders`, `stuck_refunds` (từ bước 6c: vé đã hủy hoặc không giữ được ghế mà quá 10 phút chưa hoàn tiền).
- Truy vết phân tán (OpenTelemetry/Tempo): để sau vì RAM.

## 15. Chuẩn bị cho app mobile

- Mọi API có phiên bản `/api/v1`, chỉ dùng Bearer token, không dựa cookie/session.
- Tenant gửi qua header `X-Tenant`, không suy ra từ Host.
- Realtime là WebSocket thuần, JSON.
- Thanh toán nhận `returnUrl` tùy ý (deep link).
- Tài khoản khách hàng và thông báo đẩy làm cùng app mobile.

## 16. Thí nghiệm và tiêu chí đạt

k6 chạy trên VM4, **bắn thẳng vào Traefik của 3 nút qua mạng nội bộ** (gắn Host `<slug>.<domain>`), không qua Cloudflare — để gói miễn phí không chặn và số đo không lẫn độ trễ Cloudflare. Song song có một luồng thăm dò nhẹ (~5 request/giây) **đi qua Cloudflare** để thấy trải nghiệm thật của khách khi có sự cố.

**Máy tạo tải có thể là nút cổ chai** (e2-medium chỉ ~1 vCPU chạy bền, lại gánh cả Prometheus/Loki/Grafana): luôn theo dõi CPU của VM4 khi đo. Khi đo E3, tạm ngừng thu log vào Loki và giãn chu kỳ thu metric; nếu hạn mức vCPU cho phép, tạm nâng VM4 lên 4 vCPU trong vài giờ đo. Nếu VM4 vẫn chạm trần trước cụm, E3 báo dưới dạng "trần ≥ X" và ghi rõ giới hạn nằm ở máy tạo tải, không ở cụm. *(Lựa chọn của mình.)*

**Chạy ở đâu:** các thí nghiệm về tính đúng (E1, E2, E7, E8, E9) chạy được trên k3d ở máy local (k6 chạy trên máy local) ngay khi backend xong — đo đúng/sai, không đo hiệu năng. Thời gian trên cụm dành cho thí nghiệm hạ tầng, **thứ tự ưu tiên khi thiếu thời gian: E4 → E6 → E3 → E5 → E10**, sau đó chạy lại nhanh E1 và E7 trên cụm. *(Lựa chọn của mình.)*

| # | Thí nghiệm | Tiêu chí đạt |
|---|---|---|
| E1 | 1.000 người ảo cùng giành ~20 ghế giữa của một suất | Mỗi ghế một người giữ; `double_sold_seats = 0`; không lỗi 5xx |
| E2 | 500 người online + 5 "thu ngân" tự động bán liên tục cùng suất | Như E1; ghế quầy bán được hiện ngay trên sơ đồ khách |
| E3 | Tăng tải đến khi lỗi > 1% hoặc p95 > 1 giây | Ghi lại trần (số người, request/giây) và điểm nghẽn (CPU nút / Postgres / JVM / Redis) |
| E4 | Tắt cứng một VM giữa lúc tải (kể cả VM chứa Postgres chính) | Phục vụ lại trong ≤ 60 giây; 0 đơn `PAID` bị mất; client realtime tự nối lại, sơ đồ ghế đúng |
| E5 | Giết riêng lẻ: pod Postgres chính, Redis master, các pod gateway | Như E4 cho từng thành phần; ghi lại thời gian phục hồi |
| E6 | Deploy bản mới từng service giữa lúc tải | Tỉ lệ lỗi HTTP ≈ 0; chỉ có nối lại WebSocket |
| E7 | Thanh toán hỗn loạn: webhook trễ quá hạn, trùng 3 lần, mất hẳn, sai chữ ký | Không vé trùng; không đơn treo; mọi `PAID_NO_SEAT` được hoàn tiền tự động |
| E8 | Token rạp A đọc/sửa dữ liệu rạp B (quét tự động mọi endpoint) | Luôn bị từ chối |
| E9 | Tắt toàn bộ Redis giữa lúc tải | Đặt vé vẫn đúng (realtime chậm/ngưng); Redis về thì client đồng bộ lại |
| E10 | Cắt mạng một nút với hai nút còn lại | Không có hai bản Postgres chính cùng lúc; etcd giữ đa số; hệ thống phục vụ tiếp |

Mỗi thí nghiệm lưu ảnh chụp Grafana, bản tóm tắt k6 và nhận xét vào `docs/experiments/E<n>.md`. Kết quả E3 là con số dùng khi chào bán.

## 17. Lộ trình 70 ngày và ngân sách

| Thời gian | Việc | Nơi chạy |
|---|---|---|
| 07/12 – 20/12 | Repo, Docker Compose, `core-api` (tenant → phòng → sơ đồ ghế → suất chiếu), `booking-service` (giữ ghế, đơn, thanh toán), `realtime-gateway`, `payment-mock`; `booking-web` luồng chính. Song song: thiết kế giao diện bằng Claude Design — đợt 1–2 (trang khách) xong trong tuần đầu, đợt 3–5 (quầy, soát vé, quản trị) xong trước 20/12 | Máy local |
| 21/12 – 10/01 | `cinema-admin` (gồm trình vẽ sơ đồ ghế, Bán tại quầy, Soát vé), `platform-admin`; đối soát + hoàn tiền; CI GitHub Actions + GHCR; chart Helm + runner tự host + HPA trên k3d; thí nghiệm tính đúng E1, E2, E7, E8, E9 trên k3d | Máy local |
| **Cổng lên cụm** — mục tiêu 11/01, **muộn nhất 20/01** | Điều kiện: demo trọn vòng chạy được trên local (rạp tạo suất → online + quầy tranh ghế → trả tiền → soát vé). Quá 20/01 mà chưa đạt thì vẫn lên cụm với phần đã có và làm nốt demo song song trên local — nếu không sẽ mất trắng giai đoạn cụm lẫn tín dụng. *(Lựa chọn của mình.)* | — |
| ~1 tuần sau cổng | Dựng cụm: 3 VM, k3s HA, CNPG, Redis Sentinel, Cloudflare Tunnel, runner tự host, Alloy; VM4 giám sát; deploy | GCP |
| còn lại đến 03/02 | Thí nghiệm hạ tầng theo thứ tự E4 → E6 → E3 → E5 → E10; chạy lại nhanh E1, E7; sửa lỗi, đo lại; tổng hợp báo cáo. Xong thì tắt VM (chỉ còn trả tiền đĩa) | GCP |
| trước 08/02 | Sao lưu dữ liệu + bảng điều khiển, **xóa tài nguyên GCP** trước khi tín dụng hết hạn (10/02) | GCP |

**Ước tính chi phí** (giá vùng Singapore, chạy 24/7): cụm 3 VM + VM4 + đĩa + IP ≈ 55–60 USD/tuần ⇒ lên cụm 11/01 và chạy đến 03/02 ≈ **190 USD** (lên muộn thì ít hơn); tắt VM4 và tắt cụm ban đêm những hôm không thí nghiệm thì còn ~130 USD. Ngoài tín dụng: tên miền ~1–2 USD năm đầu (gia hạn ~10–15 USD/năm). Sau 10/02, giữ cụm chạy sẽ tốn tiền thật ~200–250 USD/tháng.

## 18. Để lại cho người dựng

- Hình dạng chi tiết từng API, schema chi tiết ngoài các bảng ở §8.2, cấu trúc package trong từng service.
- Cấu trúc chart Helm; operator Redis cụ thể.
- Phiên bản cụ thể của Angular, Spring Boot, k3s, CNPG.
- Kịch bản k6 chi tiết; ngưỡng cảnh báo.
- Giao diện cụ thể — do Claude Design thiết kế theo bản yêu cầu UI/UX; người dựng code theo thiết kế đã chốt.

## 19. Cần kiểm ngay khi bắt đầu

- Số dư tín dụng thực tế và hạn mức vCPU thật của dự án (trang Quotas trong console) — tài liệu hiện tại của Google không ghi rõ giới hạn vCPU cho gói dùng thử.
- Cloudflare Tunnel với tên miền wildcard `*.<domain>` trên gói miễn phí, kèm WebSocket — thử trong ngày đầu dựng cụm. Không được thì khai tên miền con riêng cho từng rạp.
- GHCR vẫn miễn phí lưu trữ và băng thông cho image private (trang billing của GitHub ghi "hiện miễn phí, báo trước ≥1 tháng nếu đổi").
- Mua tên miền và chuyển DNS sang Cloudflare.
