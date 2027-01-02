# Kế hoạch 5 — trạng thái

Cập nhật: 02/01/2027. Kế hoạch: `plans/2026-12-08-cinema-gcp-cluster.md`. Ledger: `cinema-be/.superpowers/sdd/2026-12-08-cinema-gcp-cluster/progress.md`. Sổ tay: `cinema-infra/gcp/RUNBOOK.md`.

Tài liệu (spec, kế hoạch, STATUS) nằm trong repo `cinema-be` ở `cinema-be/docs/` (chuyển từ `cinema-booking/docs/` ngày 08/12); báo cáo thí nghiệm ghi vào `cinema-be/docs/experiments/`.

## Hiện trạng

- **Code xong 9 task.** Cụm GCP dựng 30/12, backend và ba trang giao diện chạy đạt 31/12 và 02/01; kết quả, số đo và cách bật lại ở `cinema-len-cum-STATUS.md`.
- **Còn lại:** thí nghiệm trên GCP (bước 4 ở cuối file), một lần khôi phục thử từ bản sao lưu, dọn tài nguyên.
- **Đã kiểm trước khi có cụm:**
  - `cinema-be`: `./mvnw -q verify` 283/283 (thêm `publishedAt` trên delta, độ trễ giao tin realtime, đếm ghế job nhả).
  - Chart: `deploy/test-render.sh` k3d + gcp, `cinema-infra/scripts/test-charts.sh` 8/8, `helm lint`, render chart chính thức Alloy 1.16.0 + kube-state-metrics 9.1.1.
  - Cấu hình: `alloy validate` (image v1.22.0, bản thường + bản nhẹ), `promtool check config`, `loki -verify-config`, `docker compose config`, `ops/dashboards/test_gen.py` 5/5.
  - Script: chạy khô (`DRY_RUN=1`) mạng/VM/k3s; `lib/test-outage-window.sh` 5/5; `test_ceiling` 7/7; `seed.sh --showtimes`, `paid_lost`, `image_of` thử bằng dữ liệu giả.

## Review cuối (kế hoạch 4 bản 2 + 5) — đã sửa 08/12

- Reviewer kết luận "Not ready". Đã sửa hết 5 Critical + 12 Important + 3 minor được nâng hạng (M1, M4, M10), mỗi lỗi có test đỏ trước rồi xanh. Chi tiết từng lỗi và quyết định: các dòng `Final:` trong ledger.
  - Critical: C1 IAP tới API 6443, C2 Traefik giữ IP nguồn, C3 seed k6 trên VM4, C4 E4 bỏ nút bị tắt, C5 NetworkPolicy cho Alloy.
  - Important đáng chú ý: E3 không cạn ghế + CPU VM4 quanh điểm gãy + `LIGHT=1` giám sát nhẹ; CI so với lần chạy thành công gần nhất (`scripts/ci/base-sha.sh`) và không để bản cũ ghi đè bản mới; Redis master quay lại nhanh chờ failover; `kubeconfig.sh` thay CA khi dựng lại cụm; E8 có bước đối chứng.
- 15 minor để lại (M2, M3, M5–M9, M11–M18): danh sách trong ledger (`Final: minor (deferred)`). Trạng thái 16/12:
  - **Đã sửa:**
    - cinema-be#13: M13 (context kube theo `TARGET`, kể cả `deploy.sh`), M15, M16.
    - cinema-infra#3: M3, M6, M7, M9 (lỗi nằm ở `gcp/tunnel.sh`), M11, M14, M18.
    - Từ trước: M8 (cinema-be#2, `--force-conflicts`).
  - **Không phải lỗi:** M2. Helm 4.3.3 giữ đúng chuỗi tag toàn chữ số; Helm 3 chỉ đổi thành số khi giá trị không bắt đầu bằng 0, và số in ra vẫn giữ nguyên các chữ số.
  - **Còn lại, cần cụm hoặc cần thiết kế:**
    - M5: node exporter không dùng hostNetwork.
    - M12: luồng thăm dò ~5 req/s qua Cloudflare trong lúc gây sự cố.
    - M17: k3s áp lại manifest CoreDNS làm mất tolerations. **Đã sửa 31/12** ở cinema-infra#11 (bỏ phần vá đó).
  - **Kiểm khi lên cụm:** các mục của cinema-infra#3 phần "Chưa kiểm được offline" (k3s đọc `K3S_TOKEN_FILE`, runner chạy lại, `tunnel.sh` thả cổng, bản sao lưu `immediate`, 2 biến checksum của R2). **Đã kiểm trên cụm thật 30–31/12**; R2 không còn dùng.
- Bộ kiểm offline sau lượt sửa (tất cả xanh, chạy lại được bất cứ lúc nào):
  - `cinema-be`: `deploy/test-render.sh` (ENV=k3d|gcp), `deploy/test-deploy.sh`, `scripts/ci/{changed-modules,base-sha}.test.sh`, `scripts/ci/test-workflow.sh`, `experiments/lib/test-{steady,k6run,outage-window}.sh`, `experiments/e8/test-scan.sh`, `node experiments/k6/lib/test-{api,e3}.mjs`, `cd experiments/lib && python3 -m unittest test_ceiling`.
  - `cinema-infra`: `scripts/test-{charts,scripts,redis-start}.sh`, `gcp/test-gcp-scripts.sh`, `monitoring/test-monitoring.sh` (cần Docker cho `alloy validate`), `cd ops/dashboards && python3 -m unittest test_gen`.

## Chạy thật trên GCP

**Bước 1–3 xong 27/12–31/12. Làm tiếp từ bước 4, thí nghiệm bắt đầu ở E4.** Trước E4, khôi phục thử một lần từ bản sao lưu (RUNBOOK mục 3).

1. **Xong 30/12.** Người dùng: cài `gcloud`, đăng nhập, chọn project, kiểm hạn mức vCPU; tên miền + Cloudflare theo `cinema-infra/gcp/CLOUDFLARE.md`; điền `secrets/gcp.env`.
2. **Xong 30/12.** `cinema-infra/gcp/up.sh` → kiểm theo RUNBOOK mục 1. Máy ở hai khu b và c, không phải ba khu.
3. **Xong 31/12.** Runner GCP (`gcp/runner-install.sh`) → Actions → deploy → Run workflow (env `gcp`, tick 4 service).
   Gồm luôn các bước kiểm của Task 8 kế hoạch 4 (chuyển sang đây ngày 15/12):
   - Job deploy chạy trên runner, `helm -n cinema list` có 4 release dùng image `ghcr.io/dungtran1504/…:<tag>`, `smoke` PASS.
   - Run workflow chỉ tick `payment-mock`, điền tag cũ ⇒ pod quay về tag đó.
   - Deploy hỏng: `IMAGE_REGISTRY=ghcr.io/dungtran1504 deploy/deploy.sh payment-mock khong-ton-tai gcp` ⇒ thoát ≠ 0, `helm history` có dòng quay về, smoke vẫn PASS.
   - Không cần token GHCR (4 gói image public). Repo đã bật duyệt workflow từ mọi người ngoài, vì runner tự host trên repo public.
4. Thí nghiệm `TARGET=gcp`: E4 → E6 → E3 → E5 → E10, rồi E1, E7; báo cáo `docs/experiments/E<n>.md`. Xong trước 03/02.
   - Mỗi lần tắt máy rồi bật lại: `gcp/power.sh start all`, mở lại đường hầm bằng `gcp/tunnel.sh start`, rồi `smoke-web.sh`. Lệnh đủ ở `cinema-len-cum-STATUS.md`, mục "Bật lại sau khi tắt".
   - Node-1 và node-2 chung khu b: tắt cả khu b là mất quorum etcd, chỉ thử tắt từng máy.
5. Xong thí nghiệm: tắt VM; trước 08/02/2027 dọn theo RUNBOOK mục 7.
