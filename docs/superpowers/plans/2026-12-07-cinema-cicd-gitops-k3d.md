# Kế hoạch 4/5 — CI/CD (GitHub Actions + Helm), tự scale trên k3d và thí nghiệm tính đúng — bản 2

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **Bản 2 (08/12/2026):** người dùng đổi cách deploy từ ArgoCD + Kustomize + Sealed Secrets sang **GitHub Actions + Helm + runner tự host**, và yêu cầu **tự scale (HPA)**. Code của bản 1 đã viết hôm 07/12 (chưa commit) được dùng lại phần không đổi; mỗi task ghi **Trạng thái** để biết phần nào giữ, sửa hay bỏ.

**Goal:** `cinema-be` có CI trên GitHub Actions (lint → test → image đa kiến trúc lên GHCR → `helm upgrade` service đã đổi); repo `cinema-infra` dựng cụm k3d 3 nút cùng PostgreSQL CNPG và Redis Sentinel bằng Helm; `booking-service` và `realtime-gateway` tự scale bằng HPA; 5 thí nghiệm E1, E2, E7, E8, E9 chạy đạt và có báo cáo.

**Architecture:** Mỗi service là một Helm release riêng, dùng chung chart `cinema-service` (trong `cinema-be/deploy/helm/`), nên deploy và rollback độc lập. Một script `cinema-be/deploy/deploy.sh <service> <tag> <env>` dùng chung cho CI lẫn máy local. Hạ tầng dữ liệu (operator CNPG bằng chart chính thức + chart `cinema-data` gồm Cluster Postgres và Redis Sentinel) và Secret (tạo thẳng bằng kubectl từ file env ngoài git) cài bằng script của `cinema-infra`. CI build/test trên máy GitHub; riêng job deploy chạy trên runner tự host đặt cạnh cụm — runner tự kết nối ra GitHub nên cụm không mở cổng vào. Thí nghiệm chạy k6 trên máy local, gọi Traefik của k3d ở `127.0.0.1:8088` kèm header `Host`, kiểm bất biến bằng SQL trên bản Postgres chính.

**Tech Stack:** GitHub Actions (máy GitHub + runner tự host), GHCR, Jib (đa kiến trúc), Checkstyle, Helm, k3d (k3s 3 server, etcd nhúng, metrics-server + Traefik có sẵn), CloudNativePG (chart chính thức), Redis 8 (image chính thức) + Sentinel, HPA `autoscaling/v2`, k6, bash + jq.

**Spec:** `docs/superpowers/specs/2026-12-06-cinema-booking-design.md` — §4 (dòng "Cách deploy"), §5, §7.6, §11, §12, §13, §16. Hình dạng request API theo `cinema-be/scripts/smoke.sh` và kế hoạch 1.

**Không thuộc kế hoạch này:** pipeline FE (kế hoạch 2/3 — dùng lại chart `cinema-service` hoặc chart riêng theo cùng khuôn), cụm GCP, Cloudflare Tunnel, Alloy/Prometheus/Grafana, runner cho cụm GCP, E3–E6, E10 (kế hoạch 5).

## Global Constraints

- Thư mục: `~/Workspace/cinema-booking/cinema-be/` (có sẵn, thêm `deploy/`), `~/Workspace/cinema-booking/cinema-infra/` (đổi tên từ `cinema-gitops` tạo hôm 07/12, chưa commit), báo cáo `~/Workspace/cinema-booking/docs/experiments/` (+ `raw/`).
- **Không commit, không push** ở repo của người dùng — bước cuối mỗi task chỉ `git add`.
- Bước **[Người dùng]** cần tài khoản GitHub, token thật, cài phần mềm hoặc chỉnh máy: người thực thi dừng, nêu đúng việc, chờ người dùng báo xong; không bao giờ nhập token/mật khẩu thật. Giá trị *dev* người thực thi tự sinh bằng `openssl rand -hex 16`.
- Task 8 cần GitHub của người dùng; chưa sẵn thì làm Task 9–13 trên đường dev trước.
- Phiên bản ghim ở `cinema-infra/versions.env` (máy đọc) + `VERSIONS.md` (nguồn, ngày tra), đúng 11 khóa: `K3S_IMAGE, HELM_VERSION, CNPG_CHART_VERSION, CNPG_PG_IMAGE, REDIS_IMAGE, BUSYBOX_IMAGE, K6_VERSION, CHECKSTYLE_VERSION, CHECKSTYLE_PLUGIN_VERSION, ACTIONS_CHECKOUT, ACTIONS_SETUP_JAVA`. Image hạ tầng ghim theo digest. Không dùng tag `latest`/`stable`.
- Image ứng dụng: `ghcr.io/<owner>/cinema-<service>:<12 ký tự đầu của SHA>`; đường dev: `cinema/<service>:dev` (import vào k3d).
- Namespace: `cinema` (4 service, Postgres, Redis, Secret ứng dụng) · `cnpg-system` (operator).
- k3d: cụm `cinema`, 3 server, cổng host `8088` → Traefik. Tên miền: `<slug>.cinema.localhost`, `admin.cinema.localhost`, `pay.cinema.localhost`. curl tự trỏ `*.localhost` về 127.0.0.1; k6 gọi `http://127.0.0.1:8088` kèm header `Host`.
- Ingress: mỗi release tự khai Ingress cho đường dẫn của mình (Traefik gộp theo host): `/api/v1/core` (core-api), `/api/v1/booking` (booking-service), `/ws` (realtime-gateway) trên host `admin.cinema.localhost` và `*.cinema.localhost`; `/` trên host `pay.cinema.localhost` (payment-mock). `/internal/**`, `/actuator/**` không bao giờ qua ingress.
- Mọi container có `requests` + `limits`. App Spring: bộ nhớ request 384Mi / limit 768Mi (13/12, xem spec §7.6), CPU request 100m, không giới hạn CPU. `RollingUpdate maxUnavailable: 0, maxSurge: 1`; PDB `maxUnavailable: 1`; `preStop.sleep.seconds: 5`; `terminationGracePeriodSeconds: 40`; `securityContext: {runAsNonRoot: true, runAsUser: 1000}`; `topologySpreadConstraints` theo `kubernetes.io/hostname` (`ScheduleAnyway`).
- Probe: liveness `/actuator/health/liveness`; readiness `/actuator/health/readiness` (**không gồm `db` lẫn Redis** — 13/12 bỏ `db` sau E1, xem spec §13); startupProbe trên liveness, `periodSeconds: 5`, `failureThreshold: 24`.
- **HPA** (`autoscaling/v2`, theo CPU 70% của request): `booking-service` và `realtime-gateway`, k3d min 2 / max 4; `core-api`, `payment-mock` không HPA (k3d: 1 bản). Khi HPA bật, chart **không** đặt `spec.replicas` (để `helm upgrade` không kéo số bản về).
- Cấu hình không bí mật = khối `config` trong values → ConfigMap `application.yml`, mount `/config/app/`, nạp bằng `SPRING_CONFIG_IMPORT=optional:file:/config/app/application.yml`; pod template có annotation `checksum/config` để đổi cấu hình là rollout. Khóa có dấu gạch nạp bí mật qua placeholder `${ENV}` (env `CINEMA_INTERNAL_TOKEN` tự bind sai thành `cinema.internal.token`).
- **Bí mật không nằm trong git và không nằm trong GitHub.** Giá trị gốc ở `cinema-infra/secrets/k3d.env` (gitignore, quyền 600); `cinema-infra/scripts/apply-secrets.sh` tạo/cập nhật Secret trong cụm; chart chỉ tham chiếu tên Secret. Secret kéo image GHCR (`ghcr-pull`) do người dùng tạo bằng `scripts/ghcr-secret.sh`.
- Deploy: `helm upgrade --install <service> … --namespace cinema --wait --timeout 10m --history-max 10` kèm cờ tự quay về bản trước khi hỏng của bản Helm ghim (`--rollback-on-failure` ở Helm 4, `--atomic` ở Helm 3 — kiểm bằng `helm upgrade --help`). Release name = tên service.
- CI: job `deploy` chỉ chạy khi push vào `main`, `runs-on: [self-hosted, cinema-k3d]`, `concurrency: deploy-<service>` (không hủy lần đang chạy).
- Docker Desktop ≥ 12 GB RAM; khi chạy k3d nên tắt bớt container công việc của người dùng. Tắt stack Compose của cinema trước khi bật k3d.
- `export JAVA_HOME=$(/usr/libexec/java_home -v 21)` trước mọi lệnh Maven.
- Comment ngắn (1–2 dòng), tiếng Việt; tên file/khóa/biến tiếng Anh.
- Thí nghiệm: tiêu chí đạt đúng bảng spec §16. Mỗi thí nghiệm có `docs/experiments/E<n>.md` (mục tiêu · cấu hình · lệnh chạy · số đo k6 · kết quả bất biến · nhận xét · **PASS/FAIL**) và tóm tắt k6 ở `docs/experiments/raw/`. Không đạt ⇒ superpowers:systematic-debugging, sửa `cinema-be` bằng TDD, dựng lại, chạy lại; báo cáo ghi cả lần không đạt.

## Review Focus

1. **Redis khởi động lạnh / đổi master** — 6 pod Redis + Sentinel cùng khởi động lại (như E9) phải bầu đúng một master ⇒ `verify-redis.sh` (Task 6) bước tắt hết rồi bật lại + bước xóa pod master.
2. **Deploy hỏng giữa chừng** (tag không kéo được, app không lên ready) — người dùng phải không thấy gián đoạn, Helm tự quay về bản trước ⇒ Task 8: deploy tag không tồn tại → lệnh thất bại, `helm history` có bản quay về, smoke vẫn PASS.
3. **`helm upgrade` kéo số bản về khi HPA đang scale** ⇒ mất pod giữa lúc tải ⇒ Task 7: render chart với HPA không có `replicas:`; live: ép HPA lên 3 bản, deploy lại, số bản vẫn 3.
4. **Pod bị OOMKilled/khởi động lại giữa thí nghiệm mà k6 vẫn báo đạt** ⇒ `check-invariants.sh` (Task 9) so tổng `restartCount` các pod `cinema` trước/sau.
5. **IP của k6 qua LB k3d + Traefik rơi vào giới hạn 60 lượt giữ/IP/phút** ⇒ 429 che mất tranh chấp ⇒ E1/E2 ngưỡng `http_429 count==0`.

---

### Task 1: Công cụ, phiên bản ghim, đổi `cinema-gitops` → `cinema-infra`

**Trạng thái:** bản 1 đã tạo repo `cinema-gitops` (chỉ stage) — đổi tên và dọn.

**Files:**
- Rename: `~/Workspace/cinema-booking/cinema-gitops/` → `~/Workspace/cinema-booking/cinema-infra/`
- Delete: `bootstrap/` (ArgoCD, Sealed Secrets, root-k3d), `clusters/`, `services/`, `infra/cnpg-operator/`, `scripts/{bump-image.sh, bump-image.test.sh, seal.sh, seal-k3d.sh, seal-ghcr.sh, verify-sealing.sh, bootstrap-argocd.sh, set-owner.sh, dev-deploy.sh, smoke-k3d.sh}`
- Modify: `scripts/check-tools.sh`, `scripts/latest-versions.sh`, `versions.env`, `VERSIONS.md`, `README.md`

**Interfaces:**
- Produces: `versions.env` 11 khóa (Global Constraints); mọi script sau `source "$(dirname "$0")/../versions.env"`.

- [ ] **Step 1:** `mv cinema-gitops cinema-infra`; xóa các file trong mục Delete (`git rm -r -f`); `git add -A`. Kiểm: `git status --short` không còn đường dẫn nào của mục Delete.
- [ ] **Step 2: `check-tools.sh`** kiểm `docker k3d kubectl helm k6 actionlint jq openssl` (bỏ kustomize, kubeseal, argocd), RAM Docker ≥ 12 GB, và `helm version --short` khớp `HELM_VERSION`. Chạy — Expected: FAIL (thiếu công cụ / RAM / Helm cũ v3.12).
- [ ] **Step 3: [Người dùng]** đồng ý `brew install k3d k6 actionlint`, nâng Helm lên bản ghim, nâng RAM Docker. Chạy lại — Expected: exit 0.
- [ ] **Step 4: `latest-versions.sh`** — bỏ ArgoCD, Sealed Secrets, Kustomize, bản operator CNPG; thêm `HELM_VERSION` (`helm/helm` releases/latest) và `CNPG_CHART_VERSION` (bản mới nhất của mục `cloudnative-pg` trong `https://cloudnative-pg.github.io/charts/index.yaml`; ghi kèm `appVersion` vào VERSIONS.md). Chạy, ghi `versions.env` + `VERSIONS.md`. Kiểm `grep -c '=' versions.env` — Expected: 11.
- [ ] **Step 5: README** viết lại: Yêu cầu máy · Dựng k3d (`k3d-up.sh`, `infra-up.sh`) · Bí mật (`apply-secrets.sh`, `ghcr-secret.sh`) · Runner tự host · Dọn dẹp. `git add -A`.

---

### Task 2: `cinema-be` sẵn sàng chạy trên k8s

**Trạng thái:** ĐÃ XONG 07/12 — `HealthProbesTest` 4 module RED→GREEN, `./mvnw -q verify` 280/280, `smoke.sh` nhận `METRICS/ADMIN_EMAIL/ADMIN_PASSWORD`, smoke Compose PASS. Không làm lại.

---

### Task 3: CI `cinema-be`

**Trạng thái:** `scripts/ci/changed-modules.sh` (+ test 12/12) và Checkstyle đã xong; `ci.yml` bản 1 có job `gitops` — thay bằng job `deploy`.

**Files:**
- Modify: `cinema-be/.github/workflows/ci.yml`
- Create: `cinema-be/.github/actionlint.yaml`

**Interfaces:**
- Consumes: `deploy/deploy.sh <service> <tag> <env>` (Task 7).
- Produces: job `deploy` (matrix service, runner `[self-hosted, cinema-k3d]`).

- [ ] **Step 1:** xóa job `gitops` và biến `KUSTOMIZE_VERSION`; thêm job:

```yaml
  deploy:
    needs: [changes, image]
    runs-on: [self-hosted, cinema-k3d]
    strategy:
      matrix:
        service: ${{ fromJSON(needs.changes.outputs.services) }}
    concurrency:
      group: deploy-${{ matrix.service }}
      cancel-in-progress: false
    steps:
      - uses: actions/checkout@v7
      - run: deploy/deploy.sh "${{ matrix.service }}" "${GITHUB_SHA::12}" k3d
        env:
          IMAGE_REGISTRY: ghcr.io/${{ github.repository_owner }}
```

  (`deploy.sh` tự viết thường `IMAGE_REGISTRY`.) `.github/actionlint.yaml`: `self-hosted-runner: labels: [cinema-k3d]`.
- [ ] **Step 2:** `actionlint` — Expected: không lỗi. `bash scripts/ci/changed-modules.test.sh` — Expected: 12 `OK`.
- [ ] **Step 3:** `git add -A`.

---

### Task 4: Cụm k3d và bí mật

**Trạng thái:** `k3d-up.sh`, `k3d-down.sh`, `secrets/k3d.env.example`, `secrets/k3d.env` có từ bản 1 — bỏ phần Sealed Secrets, thêm `apply-secrets.sh`.

**Files:**
- Modify: `cinema-infra/scripts/k3d-up.sh`
- Create: `cinema-infra/scripts/{apply-secrets.sh, ghcr-secret.sh, verify-secrets.sh}`

**Interfaces:**
- `k3d-up.sh`: idempotent; `k3d cluster create cinema --servers 3 --image "$K3S_IMAGE" -p "8088:80@loadbalancer" --wait` nếu chưa có; tạo namespace `cinema`; chờ `deploy/metrics-server` ở `kube-system` sẵn sàng.
- `apply-secrets.sh <env-file>`: mỗi dòng `SECRET.KEY=value` (`@` = file tương đối với env-file; `SECRET.@type=<type>`); mỗi SECRET: `kubectl create secret generic … --dry-run=client -o yaml | kubectl apply -f -` vào `cinema`. Chạy lại nhiều lần không lỗi.
- `ghcr-secret.sh` (người dùng chạy): đọc env `GHCR_USER`, `GHCR_TOKEN`, tạo `ghcr-pull` kiểu `kubernetes.io/dockerconfigjson` từ file tạm quyền 600 (token không lên argv).
- Bảng Secret giữ như bản 1: `cinema-internal`, `cinema-jwt`, `pg-owner`, `pg-core-app`, `pg-booking-app`, `pg-booking-jobs`, `pg-paymock-app`, `booking-qr`, `paymock-admin`, `core-bootstrap` (tên khóa trong `secrets/k3d.env.example`).

- [ ] **Step 1: Viết `verify-secrets.sh`**: chạy `apply-secrets.sh secrets/k3d.env` hai lần; với mọi dòng của env-file, đọc lại khóa tương ứng từ Secret (`base64 -d`) và so (dòng `@file` so với nội dung file); kiểm kiểu `kubernetes.io/basic-auth` cho `pg-*`. In `PASS`.
- [ ] **Step 2:** chạy — Expected: FAIL (chưa có `apply-secrets.sh`).
- [ ] **Step 3:** viết `apply-secrets.sh`, `ghcr-secret.sh`; sửa `k3d-up.sh`. Chạy `k3d-up.sh` rồi `verify-secrets.sh` — Expected: `PASS`.
- [ ] **Step 4:** `git add -A` (kiểm `git status --short secrets/` chỉ thấy `.example`).

---

### Task 5: Chart `cinema-data` — PostgreSQL (CNPG)

**Trạng thái:** `infra/postgres/base/{cluster.yaml, init.sql}` và `verify-postgres.sh` có từ bản 1 — chuyển vào chart.

**Files:**
- Create: `cinema-infra/charts/cinema-data/{Chart.yaml, values.yaml, values-k3d.yaml, files/init.sql, templates/postgres-cluster.yaml, templates/postgres-init.yaml}`
- Create: `cinema-infra/scripts/infra-up.sh`
- Delete: `cinema-infra/infra/postgres/`
- Keep: `cinema-infra/scripts/verify-postgres.sh`

**Interfaces:**
- `values.yaml`: `postgres.instances: 3`, `postgres.image: <CNPG_PG_IMAGE>`, `postgres.storage: 10Gi`, `postgres.resources` (request 100m/256Mi, limit 512Mi), `postgres.sharedBuffers: 128MB`, `postgres.maxConnections: 200`. `values-k3d.yaml`: `postgres.storage: 2Gi`.
- Template giữ đúng nội dung `cluster.yaml` bản 1 (synchronous `method: any, number: 1`; initdb `cinema`/`cinema_owner`/secret `pg-owner`; `postInitApplicationSQLRefs` → ConfigMap `pg-init` từ `files/init.sql`; managed roles 4 role, `booking_jobs` có `bypassrls: true`; anti-affinity theo hostname).
- `infra-up.sh`: `helm repo add cnpg https://cloudnative-pg.github.io/charts` → `helm upgrade --install cnpg cnpg/cloudnative-pg --version "$CNPG_CHART_VERSION" -n cnpg-system --create-namespace --wait` → `apply-secrets.sh secrets/k3d.env` → `helm upgrade --install cinema-data charts/cinema-data -n cinema -f charts/cinema-data/values-k3d.yaml` → `kubectl -n cinema wait cluster/cinema-pg --for=condition=Ready --timeout=600s` → chờ 2 StatefulSet Redis (Task 6).

- [ ] **Step 1:** `helm lint charts/cinema-data -f charts/cinema-data/values-k3d.yaml` — Expected trước khi viết: lỗi (chưa có chart).
- [ ] **Step 2:** viết chart; `helm lint` — Expected: `0 chart(s) failed`; `helm template … | grep -c 'kind: Cluster'` — Expected: 1; dòng `size: 2Gi` có mặt.
- [ ] **Step 3:** `scripts/infra-up.sh`; `scripts/verify-postgres.sh` — Expected: `PASS`.
- [ ] **Step 4:** `git add -A`.

---

### Task 6: Chart `cinema-data` — Redis 8 + Sentinel

**Trạng thái:** `infra/redis/{redis.yaml, sentinel.yaml, redis-start.sh, sentinel-start.sh}` và `verify-redis.sh` có từ bản 1 — chuyển vào chart.

**Files:**
- Create: `cinema-infra/charts/cinema-data/{files/redis-start.sh, files/sentinel-start.sh, templates/redis.yaml, templates/sentinel.yaml, templates/redis-scripts.yaml}`
- Delete: `cinema-infra/infra/redis/`
- Keep: `cinema-infra/scripts/verify-redis.sh`

**Interfaces:**
- `values.yaml`: `redis.image: <REDIS_IMAGE>`, `redis.replicas: 3`, `redis.resources` (50m/32Mi, limit 128Mi), `sentinel.resources` (20m/16Mi, limit 64Mi). Master name `cinema`; service headless `redis`, `redis-sentinel` (`publishNotReadyAddresses: true`). Pod template có annotation `checksum/scripts` để đổi script là rollout.

- [ ] **Step 1:** `helm template … | grep -c 'kind: StatefulSet'` — Expected trước: 0.
- [ ] **Step 2:** thêm template; chạy lại — Expected: 2; `helm lint` sạch.
- [ ] **Step 3:** `helm upgrade --install cinema-data …` (qua `infra-up.sh`); `scripts/verify-redis.sh` — Expected: `PASS` (ghi thời gian đổi master + khởi động lạnh vào README).
- [ ] **Step 4:** `git add -A`.

---

### Task 7: Chart `cinema-service`, HPA, deploy 4 service, smoke trên k3d

**Trạng thái:** bản 1 có manifest Kustomize (`cinema-gitops/services/…`) và cấu hình Spring k3d (`config/*.yml`) — nội dung chuyển vào chart/values; bỏ Kustomize.

**Files:**
- Create: `cinema-be/deploy/helm/cinema-service/{Chart.yaml, values.yaml, templates/_helpers.tpl, templates/deployment.yaml, templates/service.yaml, templates/pdb.yaml, templates/hpa.yaml, templates/configmap.yaml, templates/ingress.yaml, templates/networkpolicy.yaml}`
- Create: `cinema-be/deploy/values/{core-api,booking-service,realtime-gateway,payment-mock}.yaml` (chung mọi cụm), `cinema-be/deploy/values/k3d/{…4 file}.yaml` (riêng k3d)
- Create: `cinema-be/deploy/{deploy.sh, dev-deploy.sh, smoke-k3d.sh, test-render.sh}`

**Interfaces:**
- Values của chart: `name`, `image.repository`, `image.tag`, `replicas` (dùng khi `hpa.enabled=false`), `hpa: {enabled, min, max, cpuPercent}`, `resources`, `envFromSecrets: [{name, secret, key}]`, `jwt: {enabled, keys: [...]}`, `config` (nội dung `application.yml`), `ingress: {hosts: [], paths: []}`, `imagePullSecrets: [ghcr-pull]`, `podAnnotations`.
- `deploy.sh <service> <tag> <env>`: `helm upgrade --install <service> deploy/helm/cinema-service -n cinema -f deploy/values/<service>.yaml -f deploy/values/<env>/<service>.yaml --set image.repository=<IMAGE_REGISTRY>/<repo> --set image.tag=<tag> --wait --timeout 10m --history-max 10` + cờ tự quay về; `IMAGE_REGISTRY` có ⇒ repo `cinema-<service>`; không có ⇒ đường dev `cinema/<service>`. Thoát ≠ 0 khi deploy hỏng.
- `dev-deploy.sh`: build Jib → `k3d image import -c cinema cinema/<svc>:dev …` → `deploy.sh <svc> dev k3d` cho 4 service, kèm `--set podAnnotations.rev=$(date +%s)` (tag `dev` không đổi nên phải ép rollout).
- `smoke-k3d.sh`: như bản 1 (port-forward booking 18092, `smoke.sh` với host k3d, admin lấy từ `../cinema-infra/secrets/k3d.env`).
- Nội dung `config` theo service (lấy từ `config/*.yml` bản 1): datasource `jdbc:postgresql://cinema-pg-rw:5432/cinema`; sentinel master `cinema` + 3 node; JWT `file:/config/jwt/…`; base-url nội bộ; `allowed-return-url-prefixes` gồm `http://{slug}.cinema.localhost:8088/`; `ratelimit.exempt-cidrs` dải nội bộ (chế độ thí nghiệm, chỉ ở values k3d); `paymock.simulate-enabled: true` + `public-base-url` (values k3d); `management…include` thêm `mappings` cho core/booking (values k3d); placeholder bí mật như Global Constraints.
- HPA: values k3d `booking-service` và `realtime-gateway`: `hpa: {enabled: true, min: 2, max: 4, cpuPercent: 70}`; `core-api`, `payment-mock`: `replicas: 1`.

- [ ] **Step 1: Viết `test-render.sh`** (`helm template` từng service với values chung + k3d, kiểm bằng `grep`/`awk`): (a) `booking-service`: có `kind: HorizontalPodAutoscaler`, `minReplicas: 2`, `maxReplicas: 4`, Deployment **không** có dòng `replicas:`; (b) `core-api`: `replicas: 1`, không HPA; (c) mọi service có annotation `checksum/config`; (d) Ingress `booking-service` có path `/api/v1/booking` trên 2 host, `payment-mock` có `/` trên `pay.cinema.localhost`; (e) không bản render nào chứa giá trị nào của `secrets/k3d.env`. In `OK`/`SAI`, có `SAI` thì exit 1.
- [ ] **Step 2:** chạy — Expected: FAIL (chưa có chart).
- [ ] **Step 3:** viết chart + values + script. Chạy `test-render.sh` và `helm lint` — Expected: mọi dòng `OK`.
- [ ] **Step 4: Deploy + smoke** — `docker compose --profile apps down` (cinema-be); `dev-deploy.sh` — Expected: 4 release `deployed`; `smoke-k3d.sh` — Expected: `PASS`; `curl … -H 'Host: admin.cinema.localhost' localhost:8088/internal/tenants/x` và `/actuator/health` — Expected: `404`; `WsCheck.java` qua `ws://admin.cinema.localhost:8088/ws` nhận snapshot rồi delta; NetworkPolicy: `kubectl run np-probe -n default --rm -i --restart=Never --image=$BUSYBOX_IMAGE -- wget -T 3 -qO- http://booking-service.cinema:8080/actuator/health` — Expected: timeout; cùng lệnh `-n cinema` — Expected: `"status":"UP"`; `kubectl -n cinema get hpa` — Expected: 2 HPA có số đo CPU (không `<unknown>` sau ~1 phút).
- [ ] **Step 5: HPA không bị deploy kéo về (Review Focus 3)** — `kubectl -n cinema patch hpa booking-service -p '{"spec":{"minReplicas":3}}'`, chờ Deployment đủ 3 bản Ready; `deploy.sh booking-service dev k3d` (đưa HPA về min 2); ngay sau đó `kubectl -n cinema get deploy booking-service -o jsonpath='{.spec.replicas}'` — Expected: `3`.
- [ ] **Step 6:** `git add -A`.

---

### Task 8: CI deploy qua runner tự host, rollback, deploy hỏng

**Files:** Modify: `cinema-infra/README.md` (mục Runner tự host).

- [ ] **Step 1: [Người dùng] — repo và runner** (người thực thi nêu từng bước, chờ xác nhận): (a) tạo repo private `cinema-be`, `cinema-infra`; (b) commit + push cả hai; (c) cài runner tự host cho repo `cinema-be` trên chính máy chạy k3d (GitHub → Settings → Actions → Runners → New self-hosted runner → macOS ARM64), thêm nhãn `cinema-k3d`, chạy dạng service (`./svc.sh install && ./svc.sh start`); máy này cần `kubectl` context `k3d-cinema` và `helm`; (d) tạo token đọc GHCR (classic, `read:packages`) → `GHCR_USER=… GHCR_TOKEN=… scripts/ghcr-secret.sh`.
- [ ] **Step 2: Kiểm CI lần đầu** — push đầu tiên lên `main` (build cả 4). Expected: workflow xanh; GHCR có 4 package `cinema-<service>` tag 12 ký tự, manifest list `linux/amd64` + `linux/arm64`; job `deploy` chạy trên runner tự host; `helm -n cinema list` — 4 release với image `ghcr.io/<owner>/…:<tag>`; `smoke-k3d.sh` — Expected: `PASS`.
- [ ] **Step 3: Lọc theo đường dẫn + rollback** — [Người dùng] push thay đổi nhỏ chỉ trong `payment-mock/` (người thực thi đề xuất: sửa chữ trên `pay.html`). Expected: chỉ matrix `payment-mock` chạy, chỉ release `payment-mock` lên revision mới. `helm -n cinema rollback payment-mock` — Expected: pod về tag cũ, `smoke-k3d.sh` PASS. Ghi thời gian push → pod mới chạy vào README.
- [ ] **Step 4: Deploy hỏng (Review Focus 2)** — `IMAGE_REGISTRY=ghcr.io/<owner> deploy/deploy.sh payment-mock khong-ton-tai k3d` — Expected: thoát ≠ 0 sau khi hết thời gian chờ; `helm -n cinema history payment-mock` có dòng quay về bản trước; `smoke-k3d.sh` chạy trong lúc đó và sau đó — Expected: `PASS`.
- [ ] **Step 5:** `git add -A` (phần người thực thi viết).

---

### Task 9: Bộ công cụ thí nghiệm + E1 (1.000 người giành 20 ghế)

**Trạng thái:** code xong 07–08/12 (`experiments/lib/*`, `k6/lib/api.js`, `k6/e1-contention.js`, `run-e1.sh`); đã kiểm trên Compose: `seed.sh` (216 ghế, 20 ghế mục tiêu, thu ngân), SQL bất biến (bắt được đơn treo). Sửa đường dẫn `GITOPS` → `INFRA` (`../../cinema-infra`) trong `lib/env.sh` và các `run-e*.sh`.

**Interfaces / tiêu chí:** giữ nguyên bản 1 — `seed.sh --room big|small [--cashiers N] [--name …]` in JSON; `check-invariants.sh [--save-restarts F] [--restarts-baseline F]`; `invariants.sql` 4 chỉ số; `e1-contention.js` 1.000 VU × 1 lượt, 20 ghế hàng F–G cột 4–13, ngưỡng `http_5xx==0`, `http_429==0`, `checks>0.99`; `run-e1.sh` thêm SQL: vé trên 20 ghế = số ghế phân biệt ≤ 20, đơn PAID > 0.

- [ ] **Step 1:** sửa đường dẫn; chạy `check-invariants.sh` trên k3d sau smoke — Expected: mọi chỉ số 0, exit 0.
- [ ] **Step 2:** `./run-e1.sh` — Expected: `E1 PASS`. **Step 3:** viết `docs/experiments/E1.md`; `git add -A`.

---

### Task 10: E2 — 500 khách online + 5 thu ngân, kèm quan sát tự scale

**Trạng thái:** `k6/e2-online-vs-counter.js`, `run-e2.sh` có từ bản 1 — thêm ghi số bản HPA.

**Interfaces:** ngưỡng k6 như bản 1 (`counter_visible_ms p(95)<1000`, `counter_sales>0`, `http_5xx==0`, `http_429==0`). `run-e2.sh` thêm: trong lúc k6 chạy, mỗi 10 giây ghi `currentReplicas` và CPU hiện tại của HPA `booking-service`, `realtime-gateway` vào `docs/experiments/raw/E2-hpa-<ts>.tsv`.

- [ ] **Step 1:** sửa `run-e2.sh` (vòng ghi HPA chạy nền, dừng khi k6 xong); tiêu chí thêm: `booking-service` đạt `currentReplicas` > `minReplicas` ít nhất một lần (tự scale lên khi tải) và vẫn không có 5xx trong lúc thêm pod.
- [ ] **Step 2:** `./run-e2.sh` — Expected: `E2 PASS`. **Step 3:** `E2.md` (p50/p95/max `counter_visible_ms`, số bản HPA theo thời gian, thời điểm scale lên/xuống); `git add -A`.

---

### Task 11: E7 — thanh toán hỗn loạn

**Trạng thái:** code xong (`lib/chaos.sh` đã thử trên payment-mock Compose, `k6/e7-payment-chaos.js`, `run-e7.sh`: 6 pha, mỗi pha một suất riêng, chờ ≤ 25 phút, kiểm SUCCESS↔PAID và REFUNDED hai phía).

- [ ] **Step 1:** `./run-e7.sh` (~40 phút) — Expected: `E7 PASS`. **Step 2:** `E7.md` (bảng theo pha); `git add -A`.

---

### Task 12: E8 — token rạp A đọc/sửa dữ liệu rạp B (quét tự động)

**Trạng thái:** code xong (`e8/checksum.sql` đã thử trên Postgres Compose, `e8/bodies.json`, `e8/scan.sh` đã chạy khô, `run-e8.sh` lấy endpoint từ `/actuator/mappings`).

- [ ] **Step 1:** `./run-e8.sh` — Expected: `E8 PASS`, số endpoint sau lọc > 0, không dòng `chưa ánh xạ`, checksum rạp B không đổi. Không đạt ⇒ lỗi bảo mật: test tái hiện ở `TenantIsolation*Test`, sửa, chạy lại.
- [ ] **Step 2:** `E8.md`; `git add -A`.

---

### Task 13: E9 — tắt toàn bộ Redis giữa lúc tải

**Trạng thái:** code xong (`k6/e9-redis-outage.js` client realtime theo §9 + tag `phase`; `run-e9.sh` tắt ở giây 120, bật ở giây 240, luôn bật lại khi thoát; gọi `verify-redis.sh quick` qua đường dẫn `INFRA`).

- [ ] **Step 1:** `./run-e9.sh` — Expected: `E9 PASS`. Không đạt (gateway không đăng ký lại kênh, readiness rớt…) ⇒ debug, test tái hiện trong `cinema-be`, sửa, `dev-deploy.sh`, chạy lại.
- [ ] **Step 2:** `E9.md`; thêm `docs/experiments/README.md` (bảng E1, E2, E7, E8, E9 · ngày · PASS/FAIL · link; việc chạy lại trên cụm GCP: E1, E7); `git add -A`.
