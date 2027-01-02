# Kế hoạch 5/5 — Cụm GCP (k3s HA 3 VM), giám sát, thí nghiệm hạ tầng

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **Cách chạy (08/12/2026):** người dùng yêu cầu "code cho đến khi xong luồng BE"; giống kế hoạch 4, **code trước, chạy thật sau** — không tạo tài nguyên GCP nào cho tới khi người dùng yêu cầu (tốn tín dụng). Bước nào kiểm được trên máy (test Java, `helm lint/template`, cú pháp script, generator dashboard) thì chạy ngay; bước cần GCP/Cloudflare ghi **[Chạy sau]**.

> **Đã đổi khi làm (29–30/12/2026):** cụm nằm ở hai khu b và c (node-1, node-2 ở b; node-3, VM4 ở c) vì khu a hết đĩa SSD; sao lưu lên Google Cloud Storage thay cho R2; không dùng Cloudflare Access. Chỗ nào bên dưới còn ghi ba zone, R2 hay Access thì theo dòng này.

**Goal:** Từ máy quản trị, một bộ script dựng được cụm k3s HA trên 3 VM GCP (3 zone Singapore) + VM4 giám sát, nối ra internet bằng Cloudflare Tunnel, deploy 4 service bằng CI qua runner tự host, sao lưu Postgres lên Cloudflare R2, giám sát bằng Alloy → Prometheus/Loki/Grafana trên VM4, và chạy được các thí nghiệm hạ tầng E3, E4, E5, E6, E10 (cùng chạy lại E1, E7) theo tiêu chí spec §16.

**Architecture:** Hạ tầng GCP dựng bằng `gcloud` trong bash (không Terraform — ít công cụ). k3s cài qua SSH-qua-IAP (không mở cổng nào ra internet); máy quản trị nói chuyện với API k3s qua đường hầm IAP. Mọi thành phần trong cụm cài bằng Helm: chart chính thức (CNPG, Alloy, kube-state-metrics) + chart của dự án (`cinema-data`, `cinema-edge` cho cloudflared, `cinema-service` cho 4 service). Traefik của k3s chỉnh thành 3 bản, Service NodePort 30080 để VM4 bắn k6 thẳng vào 3 nút qua mạng nội bộ. VM4 chạy Docker Compose (Prometheus nhận remote-write, Loki, Grafana, cloudflared riêng cho `grafana.<domain>`). Thí nghiệm hạ tầng = một tải đều chạy trên VM4 + một hành động gây sự cố (tắt VM, xóa pod, deploy, cắt mạng) + đo cửa sổ lỗi từ dữ liệu k6.

**Tech Stack:** gcloud CLI, Compute Engine (e2-standard-2 ×3, e2-medium), IAP TCP forwarding, k3s HA (etcd nhúng), Helm, CloudNativePG (Barman sẵn có → R2), Redis 8 + Sentinel + redis_exporter, cloudflared (tunnel quản lý từ xa bằng token), Grafana Alloy, kube-state-metrics, Prometheus, Loki, Grafana, k6, GitHub Actions runner (systemd).

**Spec:** `docs/superpowers/specs/2026-12-06-cinema-booking-design.md` — §5, §12, §13, §14, §16, §17, §19. Kế hoạch 4 bản 2 (`plans/2026-12-07-cinema-cicd-gitops-k3d.md`) là nền: chart `cinema-service`, `cinema-data`, `deploy.sh`, `apply-secrets.sh`, bộ thí nghiệm `cinema-be/experiments/`.

## Global Constraints

- Không commit, không push — chỉ `git add`. Không tạo/xóa tài nguyên GCP hay Cloudflare khi chưa được người dùng yêu cầu; script tạo tài nguyên luôn in ra việc sẽ làm và hỏi `[y/N]` (trừ khi `YES=1`).
- Vùng `asia-southeast1`; VM1–3 ở zone `-a`, `-b`, `-c`; VM4 ở `-a`. Tên: `cinema-node-1..3`, `cinema-ops`. VPC riêng `cinema-vpc`, subnet `cinema-subnet` `10.10.0.0/24`; IP nội bộ cố định: node 1–3 = `10.10.0.11–13`, ops = `10.10.0.20`.
- Máy: node `e2-standard-2`, đĩa 50 GB `pd-balanced`, Ubuntu 24.04 LTS (`ubuntu-os-cloud/ubuntu-2404-lts-amd64`); ops `e2-medium`, đĩa 30 GB. IP ngoài tạm thời (để ra internet), **tường lửa không cho vào từ internet**: chỉ cho trong subnet và SSH từ dải IAP `35.235.240.0/20`.
- k3s: bản trùng k3d (`versions.env` `K3S_IMAGE` ⇒ `v1.37.3+k3s1`); 3 server `--cluster-init`/`--server`, `--disable servicelb`, `--node-ip` nội bộ; token k3s sinh ở máy quản trị, nằm trong `cinema-infra/secrets/gcp.env`.
- Truy cập API: `gcloud compute start-iap-tunnel cinema-node-1 6443 --local-host-port=localhost:16443`; context kubectl `cinema-gcp`. Mọi script GCP dùng `--context cinema-gcp` (qua `KUBE_CONTEXT`).
- Chịu lỗi nút (E4 ≤ 60 s): pod ứng dụng có toleration `node.kubernetes.io/not-ready` và `node.kubernetes.io/unreachable` `tolerationSeconds: 30`; Traefik 3 bản trải 3 nút; CoreDNS 3 bản trải 3 nút.
- Số bản trên GCP: core-api 3, payment-mock 2, booking-service HPA 3–6, realtime-gateway HPA 3–4 (CPU 70%). Hạ tầng: Postgres 3 bản (≥1 phụ đồng bộ), Redis 3 + Sentinel 3, cloudflared 3, Traefik 3.
- Bí mật: `cinema-infra/secrets/gcp.env` (gitignore, cùng định dạng `k3d.env`, khóa JWT **mới** sinh riêng cho GCP — không dùng khóa dev), áp bằng `apply-secrets.sh` với `KUBE_CONTEXT=cinema-gcp`. Thêm secret `cloudflared-token`, `r2-backup`.
- Chế độ thí nghiệm bật trên GCP trong giai đoạn lab: `paymock.simulate-enabled: true`, `ratelimit.exempt-cidrs: 10.10.0.20/32` (chỉ VM4). Ghi rõ trong values phải tắt khi bán.
- Tên miền: placeholder `DOMAIN` trong values GCP; `cinema-infra/scripts/set-domain.sh <domain>` thay một lần.
- Phiên bản ghim thêm vào `versions.env` (kế hoạch 4 có 11 khóa ⇒ 19): `ALLOY_CHART_VERSION`, `KSM_CHART_VERSION`, `CLOUDFLARED_IMAGE`, `REDIS_EXPORTER_IMAGE`, `PROMETHEUS_IMAGE`, `LOKI_IMAGE`, `GRAFANA_IMAGE`, `K6_IMAGE` (image theo digest).
- Comment ngắn, tiếng Việt. `export JAVA_HOME=$(/usr/libexec/java_home -v 21)` trước Maven.

## Review Focus

1. **Nút chết mang theo Traefik/CoreDNS duy nhất** ⇒ cả hệ thống mất ingress/DNS dù ứng dụng còn 2/3 ⇒ Task 3: kiểm 3 bản trải 3 nút sau khi k3s khởi động lại; E4 đo thực tế.
2. **Đường hầm IAP/kubeconfig trỏ nhầm cụm** (máy có context công việc) ⇒ deploy/xóa nhầm ⇒ mọi script dùng context tường minh; Task 3 kiểm `kubectl --context cinema-gcp get nodes` ra đúng 3 nút `cinema-node-*`.
3. **Chênh giờ giữa pod làm số đo độ trễ realtime âm/sai** ⇒ Task 1: đồng hồ dùng epoch ms của nguồn; số âm bị kẹp về 0 và đếm riêng.
4. **Sao lưu R2 âm thầm hỏng** (sai khóa, sai endpoint) mà không ai biết tới khi cần khôi phục ⇒ Task 5: `verify-backup.sh` kiểm `ScheduledBackup` có bản `completed` và WAL đang đẩy (`ContinuousArchiving` = True).
5. **k6 trên VM4 thành nút cổ chai** ⇒ E3 báo trần sai ⇒ Task 8: `run-e3.sh` ghi CPU của VM4 cùng lúc; CPU VM4 > 85% thì báo "trần ≥ X, giới hạn ở máy tạo tải" (spec §16).

---

### Task 1: Số đo giám sát còn thiếu trong `cinema-be`

**Files:**
- Modify: `booking-service/.../seatmap/SeatsChanged.java` (thêm `long publishedAt`), `SeatChangePublisher.java`, `hold/HoldService.java` (đếm ghế job nhả)
- Modify: `realtime-gateway/.../RedisSeatListener.java`
- Modify: `deploy/helm/cinema-service/templates/deployment.yaml` (annotation scrape), `values.yaml`
- Modify: `cinema-infra/charts/cinema-data/templates/redis.yaml` (sidecar redis_exporter), `values.yaml`
- Test: `booking-service/.../SeatChangePublishTest.java`, `HoldExpiryJobTest.java`; `realtime-gateway/.../SeatSocketTest.java`

**Interfaces:**
- Delta trên Redis và gửi client có thêm `publishedAt` (epoch ms lúc publisher gửi sau commit).
- Metric mới: `booking.holds.expired.seats` (counter, số ghế job nhả); `realtime.delivery.latency` (timer, `now - publishedAt` lúc gateway nhận delta, âm ⇒ 0 và tăng `realtime.delivery.clock_skew`).
- Pod 4 service có annotation `prometheus.io/scrape: "true"`, `prometheus.io/port: "8080"`, `prometheus.io/path: /actuator/prometheus`; Redis pod có sidecar `redis-exporter` cổng 9121 + cùng bộ annotation.

- [ ] **Step 1: Test đỏ** — `SeatChangePublishTest.deltaCarriesPublishedAt` (giữ ghế, đọc tin trên kênh `seat:{id}`, `publishedAt` nằm trong [trước, sau]); `HoldExpiryJobTest.expiredSeatsAreCounted` (2 ghế hết hạn ⇒ counter tăng 2); `SeatSocketTest.deliveryLatencyIsRecorded` (gửi delta có `publishedAt = now - 50` ⇒ timer count +1, tổng ≥ 50 ms). Chạy — Expected: FAIL.
- [ ] **Step 2: Code** cho 3 test xanh; `./mvnw -q verify` — Expected: toàn bộ PASS.
- [ ] **Step 3: Chart** — annotation scrape (bật mặc định qua `metrics.scrape: true`), sidecar exporter (`REDIS_EXPORTER_IMAGE`). `deploy/test-render.sh` thêm ca: pod có `prometheus.io/scrape`; `helm template cinema-data` có container `redis-exporter`. Expected: OK.
- [ ] **Step 4:** `git add -A` hai repo.

---

### Task 2: Hạ tầng GCP bằng gcloud

**Files:**
- Create: `cinema-infra/gcp/{config.sh, network.sh, vms.sh, power.sh, destroy.sh, ssh.sh, README.md}`

**Interfaces:**
- `config.sh` (source chung): `PROJECT` (từ `gcloud config get project`), `REGION`, `ZONES`, tên/IP/loại máy như Global Constraints; hàm `confirm "<việc>"`.
- `network.sh`: tạo VPC + subnet + 2 luật tường lửa (`cinema-allow-internal` từ `10.10.0.0/24` mọi cổng; `cinema-allow-iap-ssh` từ `35.235.240.0/20` tcp:22). Idempotent (bỏ qua cái đã có).
- `vms.sh`: tạo 4 VM (bỏ qua cái đã có), nhãn `cinema`, tag mạng `cinema-node` / `cinema-ops`.
- `power.sh stop|start [all|nodes|ops]`: tắt/bật để tiết kiệm (spec §17).
- `destroy.sh`: xóa VM, luật tường lửa, subnet, VPC (hỏi 2 lần, gõ `cinema` để xác nhận).
- `ssh.sh <vm> [lệnh]`: `gcloud compute ssh --tunnel-through-iap`.

- [ ] **Step 1:** viết script; `bash -n` từng file — Expected: không lỗi. Chạy `DRY_RUN=1 gcp/network.sh` và `DRY_RUN=1 gcp/vms.sh` (in lệnh gcloud sẽ chạy, không gọi) — Expected: đúng 2 luật tường lửa, 4 lệnh `instances create` với zone/IP/loại máy như Global Constraints.
- [ ] **Step 2 [Chạy sau]:** [Người dùng] cài `gcloud`, `gcloud auth login`, chọn project, kiểm hạn mức vCPU (spec §19). Chạy thật `network.sh`, `vms.sh` — Expected: 4 VM `RUNNING`, không VM nào có cổng mở ra internet (`gcloud compute firewall-rules list`).
- [ ] **Step 3:** `git add -A`.

---

### Task 3: k3s HA, đường hầm IAP, cứng hóa thành phần hệ thống

**Files:**
- Create: `cinema-infra/gcp/{k3s-install.sh, kubeconfig.sh, tunnel.sh, harden-system.sh}`, `cinema-infra/gcp/manifests/traefik-config.yaml` (HelmChartConfig)
- Create: `cinema-infra/scripts/verify-gcp-cluster.sh`

**Interfaces:**
- `k3s-install.sh`: cài server đầu (`--cluster-init`) trên node-1 rồi node-2, node-3 (`--server https://10.10.0.11:6443`), token từ `secrets/gcp.env` (`k3s.K3S_TOKEN`), truyền qua biến môi trường của lệnh SSH (không ghi metadata VM).
- `kubeconfig.sh`: lấy `/etc/rancher/k3s/k3s.yaml` từ node-1, đổi server thành `https://localhost:16443`, đổi tên context/cluster/user thành `cinema-gcp`, gộp vào `~/.kube/config`.
- `tunnel.sh`: mở đường hầm IAP 6443 → `localhost:16443` (chạy nền, in PID).
- `traefik-config.yaml`: `replicas: 3`, anti-affinity theo hostname, PDB `maxUnavailable: 1`, toleration 30 s, `service.type: NodePort` với `web.nodePort: 30080`.
- `harden-system.sh`: apply `traefik-config.yaml` vào `/var/lib/rancher/k3s/server/manifests/` của node-1; CoreDNS lên 3 bản + anti-affinity (`kubectl patch`). Toleration 30 s bỏ ngày 31/12 (cinema-infra#11): k3s đặt lại mục này mỗi lần khởi động.
- `verify-gcp-cluster.sh`: 3 nút `Ready` đều là control-plane+etcd; Traefik 3 bản ở 3 nút khác nhau; CoreDNS 3 bản ở 3 nút; `curl` từ VM4 tới `10.10.0.1{1,2,3}:30080` trả 404 của Traefik.

- [ ] **Step 1:** viết script + manifest; `bash -n`; kiểm manifest bằng `kubectl apply --dry-run=client -f gcp/manifests/traefik-config.yaml` trên cụm k3d (CRD HelmChartConfig có sẵn trong k3s) — Expected: hợp lệ.
- [ ] **Step 2 [Chạy sau]:** chạy cài đặt; `verify-gcp-cluster.sh` — Expected: `PASS`. Khởi động lại k3s trên node-1 (`systemctl restart k3s`), chạy lại — Expected: CoreDNS vẫn 3 bản (nếu k3s đặt lại thì ghi ruling, chuyển sang `--disable coredns` + tự cài).
- [ ] **Step 3:** `git add -A`.

---

### Task 4: Cloudflare Tunnel (chart `cinema-edge`)

**Files:**
- Create: `cinema-infra/charts/cinema-edge/{Chart.yaml, values.yaml, templates/cloudflared.yaml}`
- Create: `cinema-infra/gcp/CLOUDFLARE.md`

**Interfaces:**
- Deployment `cloudflared` (3 bản, anti-affinity, toleration 30 s, PDB), image `CLOUDFLARED_IMAGE`, lệnh `tunnel --no-autoupdate --metrics 0.0.0.0:2000 run`, env `TUNNEL_TOKEN` từ secret `cloudflared-token`; readiness `/ready` cổng 2000; request 20m/48Mi, limit 128Mi.
- `CLOUDFLARE.md`: [Người dùng] mua tên miền, chuyển DNS về Cloudflare; tạo tunnel quản lý từ xa trong Zero Trust → lấy token; Public Hostnames: `*.<domain>` và `<domain>` → `http://traefik.kube-system.svc.cluster.local:80` (bật WebSocket mặc định); tunnel thứ hai cho `grafana.<domain>` → `http://grafana:3000` (VM4) + Cloudflare Access (email của người dùng); kiểm wildcard + WebSocket ngày đầu (spec §19).

- [ ] **Step 1:** viết chart; `helm lint` + `helm template … | grep -c 'kind: Deployment'` — Expected: lint sạch, 1.
- [ ] **Step 2 [Chạy sau]:** cài, kiểm `https://admin.<domain>/api/v1/core/public/...` qua Cloudflare trả JSON, `wss://<slug>.<domain>/ws` nhận snapshot.
- [ ] **Step 3:** `git add -A`.

---

### Task 5: Values GCP, sao lưu R2, runner tự host, CI theo môi trường

**Files:**
- Create: `cinema-be/deploy/values/gcp/{core-api,booking-service,realtime-gateway,payment-mock}.yaml`
- Create: `cinema-infra/charts/cinema-data/values-gcp.yaml`, `templates/postgres-backup.yaml`
- Create: `cinema-infra/secrets/gcp.env.example`, `cinema-infra/scripts/{set-domain.sh, gen-jwt.sh, verify-backup.sh}`, `cinema-infra/gcp/runner-install.sh`, `cinema-infra/gcp/up.sh`
- Modify: `cinema-be/.github/workflows/ci.yml` (deploy theo `vars.DEPLOY_ENVS`), `cinema-be/deploy/helm/cinema-service` (values `tolerationSeconds`)

**Interfaces:**
- values GCP: số bản/HPA như Global Constraints; host `admin.DOMAIN`, `*.DOMAIN`, `pay.DOMAIN`; `allowed-return-url-prefixes: [https://{slug}.DOMAIN/, cinemaapp://]`; `paymock.public-base-url: https://pay.DOMAIN`; chế độ thí nghiệm (simulate + exempt VM4) có comment "tắt khi bán"; `tolerationSeconds: 30`.
- `values-gcp.yaml` (cinema-data): `postgres.storage: 10Gi`, `postgres.backup.enabled: true`, `destinationPath: s3://<bucket>/cinema-pg`, `endpointURL: https://<account>.r2.cloudflarestorage.com`, secret `r2-backup` (khóa `ACCESS_KEY_ID`, `ACCESS_SECRET_KEY`); `ScheduledBackup` hằng ngày 02:00 giờ VN, giữ 7 ngày. Dùng `barmanObjectStore` sẵn có của CNPG 1.30 (đã ngừng phát triển, gỡ ở 1.32 — ghi chú chuyển sang plugin khi nâng bản).
- `gen-jwt.sh`: sinh cặp RSA 2048 vào `secrets/gcp-jwt/` (quyền 600).
- `set-domain.sh <domain>`: thay `DOMAIN` trong values GCP (cinema-be) — in danh sách file đã sửa.
- `runner-install.sh <registration-token>`: [Người dùng lấy token ở GitHub] cài runner (systemd) trên node-1 với nhãn `cinema-gcp`, kubeconfig của k3s, Helm bản ghim.
- CI: job `deploy` thêm chiều `env` lấy từ `fromJSON(vars.DEPLOY_ENVS || '["k3d"]')`, `runs-on: [self-hosted, cinema-${{ matrix.env }}]`, gọi `deploy.sh <service> <tag> <env>`; `KUBE_CONTEXT` cho gcp = `default` (kubeconfig của k3s trên node-1).
- `up.sh`: một lệnh dựng trọn (network → vms → k3s → kubeconfig/tunnel → harden → CNPG → secrets → cinema-data → cinema-edge → giám sát (Task 6) → 4 service) có xác nhận ở bước tạo tài nguyên.
- `verify-backup.sh`: `Cluster` có điều kiện `ContinuousArchiving=True`; có `Backup` `completed` trong 26 giờ.

- [ ] **Step 1:** `ENV=gcp SECRETS=… deploy/test-render.sh` (thêm chế độ gcp: HPA 3–6 / 3–4, core 3, paymock 2, toleration 30, host `DOMAIN`) — Expected trước khi viết values: SAI; sau: OK. `helm template cinema-data -f values-gcp.yaml` có `barmanObjectStore` + `ScheduledBackup`. `actionlint` [Chạy sau nếu chưa cài].
- [ ] **Step 2 [Chạy sau]:** `up.sh`; smoke qua tên miền thật (`CORE=https://admin.<domain> … smoke.sh`) — Expected: `PASS`; `verify-backup.sh` sau 1 ngày — Expected: `PASS`.
- [ ] **Step 3:** `git add -A`.

---

### Task 6: Giám sát trong cụm — Alloy + kube-state-metrics

**Files:**
- Create: `cinema-infra/monitoring/{alloy-values.yaml, config.alloy, ksm-values.yaml, install.sh}`

**Interfaces:**
- Alloy (chart `grafana/alloy`, DaemonSet, request 50m/128Mi, limit 256Mi): thu metric — kubelet + cAdvisor, `prometheus.exporter.unix` (node), kube-state-metrics, pod có annotation `prometheus.io/scrape`, CNPG (cổng 9187), cloudflared (2000); gắn nhãn `namespace`, `pod`, `app` (từ `app.kubernetes.io/name`), `node`; `prometheus.remote_write` → `http://10.10.0.20:9090/api/v1/write`. Thu log pod ns `cinema`, `kube-system`, `cnpg-system` → `loki.write` `http://10.10.0.20:3100/loki/api/v1/push`, tách trường JSON `level`, `tenant`, `showtimeId`, `holdId`, `orderId` thành nhãn có cấu trúc (không làm nhãn chỉ mục).
- `install.sh`: `helm upgrade --install` 2 chart với phiên bản ghim vào ns `monitoring`.

- [ ] **Step 1:** `helm template` cả hai với values — Expected: không lỗi; `alloy fmt config.alloy` [nếu có alloy CLI, không thì Chạy sau].
- [ ] **Step 2 [Chạy sau]:** trên Grafana thấy metric `up{app="booking-service"}` = 1 cho mọi pod, log có `orderId`.
- [ ] **Step 3:** `git add -A`.

---

### Task 7: VM4 — Prometheus, Loki, Grafana, cloudflared, k6; dashboard

**Files:**
- Create: `cinema-infra/ops/{compose.yaml, prometheus.yml, loki.yaml, grafana/provisioning/datasources/ds.yaml, grafana/provisioning/dashboards/dash.yaml, install.sh}`
- Create: `cinema-infra/ops/dashboards/{gen.py, *.json}`

**Interfaces:**
- `compose.yaml`: `prometheus` (`--web.enable-remote-write-receiver`, giữ 15 ngày, cổng 9090 chỉ nghe IP nội bộ), `loki` (lưu file, 3100), `grafana` (3000, không mở ra ngoài; datasource + dashboard tự nạp), `cloudflared` (token tunnel grafana). Giới hạn RAM: prometheus 1g, loki 512m, grafana 256m.
- `gen.py` (python3 thuần) sinh 5 dashboard từ danh sách panel gọn: **Cụm & nút** (CPU, RAM, mạng theo nút; pod khởi động lại), **Service** (request/s, % lỗi 5xx, p50/p95/p99 theo `app`), **Đặt vé** (lượt giữ/s theo `result`, giữ→đơn→PAID, webhook theo `result`, `PAID_NO_SEAT`, ghế job nhả, 3 chỉ số bất biến, HPA số bản), **Postgres & Redis** (độ trễ sao chép, bản chính hiện tại, kết nối; Redis role/replica, kết nối), **Realtime** (kết nối, tin gửi/s, `realtime_delivery_latency` p50/p95/p99, fanout).
- `install.sh`: SSH tới VM4, cài Docker + k6 (bản ghim), chép `ops/`, `docker compose up -d`.

- [ ] **Step 1:** test `ops/dashboards/test_gen.py` (mỗi dashboard có `uid` cố định, mọi panel có `targets[0].expr` không rỗng, không trùng `gridPos`) — Expected trước: FAIL; viết `gen.py`; chạy lại — PASS; sinh JSON. `docker compose -f ops/compose.yaml config` — Expected: hợp lệ.
- [ ] **Step 2 [Chạy sau]:** `ops/install.sh`; mở `https://grafana.<domain>` (qua Access) thấy 5 dashboard có dữ liệu.
- [ ] **Step 3:** `git add -A`.

---

### Task 8: Thí nghiệm hạ tầng E3, E4, E5, E6, E10 (+ chạy lại E1, E7)

**Files:**
- Modify: `cinema-be/experiments/k6/lib/api.js` (nhiều đích `BASES`, hậu tố host `HOST_SUFFIX`), `lib/env.sh` (cấu hình theo `TARGET=k3d|gcp`)
- Create: `cinema-be/experiments/k6/{steady.js, e3-ramp.js}`, `cinema-be/experiments/lib/{outage-window.sh, vm4-cpu.sh}`, `cinema-be/experiments/run-{e3,e4,e5,e6,e10}.sh`

**Interfaces:**
- `TARGET=gcp`: `BASES=http://10.10.0.11:30080,http://10.10.0.12:30080,http://10.10.0.13:30080` (k6 chạy trên VM4), `HOST_SUFFIX=<domain>`, `CORE/BOOK/PAY=https://admin|pay.<domain>` cho seed, `KUBE_CONTEXT=cinema-gcp`, `psql_cinema` qua context đó.
- `steady.js`: tải đều `RATE` hành trình/giây (xem sơ đồ → giữ → 70% trả tiền / 30% nhả), xuất `--out json` để tính cửa sổ lỗi; ghi orderId đã PAID ra log (`console.log` dạng `PAID <id>`).
- `outage-window.sh <k6.json>`: từ các điểm `http_reqs` có `status` ≥ 500 hoặc 0 ⇒ in `first_error`, `last_error`, `window_s`, `error_rate`.
- `e3-ramp.js`: `ramping-arrival-rate` 10 → 600 hành trình/s trong 20 phút trên 20 suất; ngưỡng `http_req_failed rate<0.01` và `p(95)<1000` với `abortOnFail`; in mức tải cuối trước khi dừng.
- `run-e3.sh`: seed 20 suất, chạy `e3-ramp.js`, song song `vm4-cpu.sh` ghi CPU VM4 mỗi 5 s; kết luận "trần = X" hoặc "trần ≥ X (giới hạn ở VM4)" nếu CPU VM4 > 85%.
- `run-e4.sh`: tải đều 10 phút; phút 3 tìm nút chứa Postgres chính, tắt cứng (`sysrq o` qua `gcp/ssh.sh`); kiểm `window_s ≤ 60`, mọi orderId `PAID` trong log k6 đều `PAID` trong DB, bất biến = 0, observer realtime (dùng lại logic E9) khớp sơ đồ; cuối cùng bật lại VM (`power.sh start`) và chờ nút `Ready`.
- `run-e5.sh`: tải đều 12 phút; lần lượt xóa cứng pod Postgres chính (phút 2), Redis master (phút 5), mọi pod realtime-gateway (phút 8); ghi thời gian phục hồi từng thành phần (cửa sổ lỗi quanh mỗi mốc).
- `run-e6.sh`: tải đều 10 phút; deploy lần lượt 4 service bằng `deploy.sh` (đổi annotation để rollout); kiểm `error_rate ≤ 0.001`, chỉ có nối lại WebSocket.
- `run-e10.sh`: tải đều 10 phút; phút 3 cô lập một nút bằng luật tường lửa GCP ưu tiên cao (`deny` vào/ra subnet cho tag `cinema-isolated`, gắn tag vào VM); mỗi 5 s đếm số pod `cnpg.io/instanceRole=primary` (phải ≤ 1), API k3s vẫn trả lời qua nút khác; phút 6 gỡ cô lập; kiểm hệ thống phục vụ tiếp và bất biến = 0.

- [ ] **Step 1:** `outage-window.sh` có test bằng file JSON mẫu (`lib/test-outage-window.sh`: 3 lỗi ở giây 10, 25, 40 ⇒ `window_s=30`) — Expected trước: FAIL; viết; PASS. `node --check` mọi file k6; `bash -n` mọi script.
- [ ] **Step 2:** chạy lại `run-e1.sh` trên k3d sau khi sửa `api.js` [Chạy sau cùng lúc kiểm kế hoạch 4].
- [ ] **Step 3 [Chạy sau]:** trên GCP theo thứ tự spec E4 → E6 → E3 → E5 → E10, rồi E1, E7; mỗi cái viết `docs/experiments/E<n>.md` (kèm ảnh Grafana).
- [ ] **Step 4:** `git add -A`.

---

### Task 9: Sổ tay vận hành và dọn dẹp

**Files:**
- Create: `cinema-infra/gcp/RUNBOOK.md`; Modify: `docs/superpowers/cinema-plan4-STATUS.md` → thêm mục kế hoạch 5 (hoặc file `cinema-plan5-STATUS.md`)

- [ ] **Step 1:** RUNBOOK: dựng (`up.sh`), bật/tắt (`power.sh`, tắt VM4 khi không thí nghiệm, tắt cụm ban đêm), chi phí ước (spec §17), sao lưu/khôi phục (khôi phục thử từ R2 vào cụm mới bằng `bootstrap.recovery`), xử lý sự cố thường gặp (đường hầm IAP rớt, runner offline), **dọn trước 08/02/2027** (`destroy.sh`, xóa bucket R2 nếu không giữ).
- [ ] **Step 2:** file STATUS kế hoạch 5 (đã code gì, đã kiểm gì, thứ tự chạy thật); `git add -A`.
