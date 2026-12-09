# Kế hoạch 4 (bản 2) — trạng thái

Cập nhật: 08/12/2026. Kế hoạch: `plans/2026-12-07-cinema-cicd-gitops-k3d.md`. Ledger chi tiết: `cinema-be/.superpowers/sdd/2026-12-07-cinema-cicd-gitops-k3d/progress.md`.

Tài liệu (spec, kế hoạch, STATUS) nằm trong repo `cinema-be` ở `cinema-be/docs/` (chuyển từ `cinema-booking/docs/` ngày 08/12); báo cáo thí nghiệm ghi vào `cinema-be/docs/experiments/`.

## Hiện trạng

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

Repo đã có trên GitHub (`DungTran1504/cinema-be`, `DungTran1504/cinema-infra`, 08/12). Còn: cài runner tự host (nhãn `cinema-k3d`) trên máy chạy k3d; tạo token đọc GHCR rồi chạy `GHCR_USER=… GHCR_TOKEN=… cinema-infra/scripts/ghcr-secret.sh`. Kiểm: CI xanh, image đa kiến trúc trên GHCR, Actions → deploy → Run workflow (env `k3d`, tick service) chạy trên runner, điền tag cũ để quay về, deploy hỏng tự quay về.
