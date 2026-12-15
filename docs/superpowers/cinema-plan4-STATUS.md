# Kế hoạch 4 (bản 2) — trạng thái

Cập nhật: 15/12/2026. Kế hoạch: `plans/2026-12-07-cinema-cicd-gitops-k3d.md`. Ledger chi tiết: `cinema-be/.superpowers/sdd/2026-12-07-cinema-cicd-gitops-k3d/progress.md`.

Tài liệu (spec, kế hoạch, STATUS) nằm trong repo `cinema-be` ở `cinema-be/docs/` (chuyển từ `cinema-booking/docs/` ngày 08/12); báo cáo thí nghiệm ghi vào `cinema-be/docs/experiments/`.

## Kết quả chạy kiểm trên k3d (11–14/12/2026)

Máy: Mac ARM, Docker Desktop 10 CPU / ~11,7 GB. Công cụ: k3d 5.9.0, kubectl 1.36.2, Helm v4.3.3, k6 2.4.0, actionlint 1.7.12.

| Bước | Kết quả |
|---|---|
| Task 3 | `actionlint` không lỗi |
| Task 4 | `k3d-up.sh` 56 giây, `verify-secrets.sh` PASS |
| Task 5 | `infra-up.sh` 2 phút 45 giây, `verify-postgres.sh` PASS |
| Task 6 | `verify-redis.sh` PASS: đổi master 7 giây; khởi động nguội có một master sau 6 giây |
| Task 7 | 4 release `deployed`; `smoke-k3d.sh` PASS; `/internal` và `/actuator` qua ingress trả 404; WebSocket nhận snapshot rồi delta; NetworkPolicy chặn gọi từ namespace khác (xem ghi chú); 2 HPA có số đo CPU |
| Task 9 — E1 | PASS, xem `docs/experiments/E1.md` |
| Task 10 — E2 | PASS, xem `docs/experiments/E2.md` |
| Task 11 — E7 | PASS, xem `docs/experiments/E7.md` |
| Task 12 — E8 | PASS, xem `docs/experiments/E8.md` |
| Task 13 — E9 | PASS, xem `docs/experiments/E9.md` |
| Task 8 | **chuyển sang GCP** (15/12, người dùng chọn): kiểm workflow deploy bằng runner trên node-1 ở kế hoạch 5 (xem `cinema-plan5-STATUS.md` bước 3). Không cần token đọc GHCR: 4 gói image đã public, kéo ẩn danh được. Repo đã bật "duyệt workflow từ mọi người ngoài" |

Lỗi tìm ra khi chạy kiểm, mỗi lỗi một PR (base `main`):

| PR | Sửa |
|---|---|
| #2 | `deploy.sh`: Helm 4 dùng server-side apply, nên trường bị sửa tay trong cụm gây xung đột ⇒ thêm `--force-conflicts` |
| #3 | `seed.sh`: lệnh `seq` của macOS đếm lùi khi đầu > cuối (`seq 2 1` ra "2 1") |
| #4 | E8: `/actuator/mappings` cần token; phép quét tính nhầm id do chính rạp A gửi là lộ dữ liệu; sửa 2 lỗi 500 (sao chép suất thiếu ngày, upload media không phải multipart) |
| #6 | Bỏ `db` khỏi readiness: khi pool kết nối cạn, cả 2 pod bị rút khỏi Service ⇒ 503 (spec §13) |
| #7 | `dev-deploy.sh` build image đúng kiến trúc của máy: image amd64 chạy giả lập Rosetta trên Mac ARM, tốn thêm ~128 MB mỗi pod và chạy chậm |
| #8 | Giữ ghế: ghế đã có người giữ thì trả 409 ngay, không phải xếp hàng chờ khóa suất |
| #9 | Heap `MaxRAMPercentage=50`, giới hạn RAM pod 768Mi: phần ngoài heap đo được ~320 MB (spec §7.6) |
| #10 | Kịch bản E2, E9: khách chỉ mua khi phòng còn ≥ nửa ghế trống, vì phòng từng hết ghế trong 5 giây đầu |
| #5 | Báo cáo thí nghiệm và file STATUS này |

Ghi chú:
- NetworkPolicy trên k3s do kube-router thực thi bằng `REJECT`. Vì vậy gọi từ namespace khác nhận "Connection refused" ngay, chứ không timeout như kế hoạch ghi.
- Task 7 Step 5: kế hoạch mong thấy "replicas 3", nhưng con số này phụ thuộc thời điểm, vì HPA có thể đã scale xuống. Chart không giữ `spec.replicas` (`managedFields` của helm không có `f:replicas`), nên HPA scale xuống là hợp lệ.
- Sau khi Docker Desktop khởi động lại, cụm k3d có thể không tự lên: k3s trong các node không chạy, load balancer báo `no live upstreams`. Cách xử lý: chạy `k3d cluster stop cinema && k3d cluster start cinema`. Lệnh `start` có thể treo dù cụm đã lên, nên kiểm bằng `kubectl get nodes`.
- Ổ đầy (Docker chiếm ~65 GB) đã làm hỏng lần chạy `infra-up.sh` đầu tiên. Nên giữ ổ trống ≥ 20 GB. Sau mỗi lần `dev-deploy.sh`, dọn image cũ trong node bằng `crictl rmi --prune`.
- E7: lần chạy không phát sinh đơn `PAID_NO_SEAT` nào, nên đường hoàn tiền tự động chưa được thử thật.
- Đo bộ nhớ booking-service: đọc cgroup (`memory.current`, `memory.peak`, `anon`) và `/actuator/prometheus` mỗi 4 giây. Kết quả nằm ở `docs/experiments/raw/E*-mem-*.txt`.

## Hiện trạng (08/12, trước khi chạy kiểm)

- **Code xong cả 13 task**, chưa commit (chỉ stage): `cinema-be` 352 file, `cinema-infra` 26 file.
- **Đã kiểm (không cần cụm):** `./mvnw -q verify` 280/280 · smoke trên Compose · `deploy/test-render.sh` 15/15 · `helm lint` hai chart · `scripts/ci/changed-modules.test.sh` 12/12 · `seed.sh`, SQL bất biến, `chaos.sh`, `checksum.sql` (trên Compose) · `apply-secrets.sh` với kubectl giả.
- **Chưa kiểm:** mọi thứ cần cụm k3d, `actionlint`, và vòng CI trên GitHub.
- 09/12: CI/CD đổi kiểu GitLab: `ci.yml` chỉ kiểm + build image (+ job `ci-ok` cho luật nhánh), deploy bấm tay theo service ở `.github/workflows/deploy.yml` (không còn `DEPLOY_ENVS`); code qua nhánh + PR.
- 08/12: review cuối chung với kế hoạch 5 đã sửa xong (xem `cinema-plan5-STATUS.md` mục "Review cuối"). Thay đổi chạm kế hoạch 4: CI tìm BASE qua `scripts/ci/base-sha.sh` (cần quyền `actions: read`), push không xếp hàng chung, job deploy `timeout-minutes: 20`; `deploy.sh` đọc phiên bản Helm qua `helm version` và bỏ qua khi bản đang chạy mới hơn; `k3d-up.sh` không đổi context của máy; payment-mock chỉ mở `/pay`, `/api/payments`, `/admin`.
- Người dùng chọn **để sau** (08/12). Chỉ làm tiếp khi người dùng yêu cầu.

## Khi bắt đầu chạy kiểm

### 1. Chuẩn bị máy (hỏi người dùng trước)

```bash
brew install k3d k6 actionlint
```

- Nâng Helm local từ 3.12 lên **v4.3.3** (`versions.env`).
- Docker Desktop → Settings → Resources → Memory ≥ 12 GB; tắt bớt container công việc khi chạy k3d.
- Tắt stack Compose của cinema: `docker compose --profile apps down` trong `cinema-be`.

```bash
cinema-infra/scripts/check-tools.sh
```

### 2. Thứ tự kiểm

| Bước | Lệnh | Mong đợi |
|---|---|---|
| Task 3 | `cd cinema-be && actionlint` | không lỗi |
| Task 4 | `cinema-infra/scripts/k3d-up.sh` rồi `scripts/verify-secrets.sh` | `PASS` |
| Task 5 | `cinema-infra/scripts/infra-up.sh` rồi `scripts/verify-postgres.sh` | `PASS` |
| Task 6 | `cinema-infra/scripts/verify-redis.sh` | `PASS` (ghi thời gian đổi master) |
| Task 7 | `cinema-be/deploy/dev-deploy.sh` rồi `deploy/smoke-k3d.sh`; kiểm 404 `/internal`, NetworkPolicy, `kubectl get hpa`, HPA không bị deploy kéo về | xem Task 7 Step 4–5 |
| Task 9 | `cinema-be/experiments/run-e1.sh` | `E1 PASS` |
| Task 10 | `run-e2.sh` | `E2 PASS` (có scale lên) |
| Task 11 | `run-e7.sh` (~40 phút) | `E7 PASS` |
| Task 12 | `run-e8.sh` | `E8 PASS` |
| Task 13 | `run-e9.sh` | `E9 PASS` |

Mỗi thí nghiệm viết báo cáo `docs/experiments/E<n>.md`.

### 3. Task 8 — cần GitHub của người dùng

> 15/12: không chạy trên k3d nữa, chuyển sang cụm GCP (`cinema-plan5-STATUS.md` bước 3). Đoạn dưới giữ lại để tham khảo.

Repo đã có trên GitHub (`DungTran1504/cinema-be`, `DungTran1504/cinema-infra`, 08/12). Còn: cài runner tự host (nhãn `cinema-k3d`) trên máy chạy k3d; tạo token đọc GHCR rồi chạy `GHCR_USER=… GHCR_TOKEN=… cinema-infra/scripts/ghcr-secret.sh`. Kiểm: CI xanh, image đa kiến trúc trên GHCR, Actions → deploy → Run workflow (env `k3d`, tick service) chạy trên runner, điền tag cũ để quay về, deploy hỏng tự quay về.
