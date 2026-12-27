# cinema-be

Backend hệ thống đặt vé xem phim đa rạp: `core-api`, `booking-service`, `realtime-gateway`, `payment-mock`.
Thiết kế: `docs/superpowers/specs/2026-12-06-cinema-booking-design.md`.

## Cần có

- Java 21 (`export JAVA_HOME=$(/usr/libexec/java_home -v 21)`)
- Docker Desktop đang chạy
- `jq` (cho script smoke)

## Chạy cả hệ thống

```bash
./mvnw -q -DskipTests package jib:dockerBuild
docker compose --profile apps up -d
./scripts/smoke.sh
```

| Dịch vụ | Địa chỉ |
|---|---|
| core-api | http://localhost:18081 |
| booking-service | http://localhost:18082 |
| realtime-gateway | ws://localhost:18083/ws |
| payment-mock | http://localhost:18084 (nút vặn sự cố: `/admin/chaos`, tài khoản `admin` / `admin12345`) |
| PostgreSQL | localhost:15432 (`postgres` / `postgres`, DB `cinema`) |
| Redis | localhost:16379 |

Tài khoản chủ nền tảng mặc định: `admin@cinema.local` / `admin12345`.

## Chỉ chạy hạ tầng, app chạy từ IDE

```bash
docker compose up -d
./mvnw -pl core-api spring-boot:run -Dspring-boot.run.profiles=local
```

(tương tự cho `booking-service`, `realtime-gateway`, `payment-mock`).

## Kiểm kênh realtime bằng tay

```bash
java scripts/WsCheck.java <showtimeId>
```

In ảnh chụp sơ đồ ghế, rồi in delta khi có người giữ/nhả ghế của suất đó.

## Test

```bash
./mvnw -q verify
```

Test dùng Testcontainers (Postgres 17 + Redis 8), cần Docker.

## Deploy lên k8s (Helm)

- Chart chung `deploy/helm/cinema-service`; mỗi service một release, values chung ở `deploy/values/<service>.yaml`, theo môi trường ở `deploy/values/<env>/<service>.yaml`.
- `deploy/deploy.sh <service> <tag> <env>` — `helm upgrade` một service (CI và máy local dùng chung; hỏng thì tự quay về bản trước).
- `deploy/dev-deploy.sh` — build image local, import vào k3d, deploy cả 4 service. Cụm và hạ tầng dữ liệu dựng bằng repo `cinema-infra`.
- `deploy/test-render.sh` — kiểm bản render (HPA, số bản, ingress, không lộ bí mật).
- `deploy/smoke-cluster.sh k3d|gcp` — chạy `scripts/smoke.sh` qua ingress của cụm (`deploy/smoke-k3d.sh` là lối tắt); gcp kiểm xong thì khóa rạp thử.
- CI: `.github/workflows/ci.yml` tự chạy cho PR và mỗi lần merge vào `main` (lint → test → image GHCR → `ci-ok`).
- Deploy bấm tay: Actions → **deploy** → Run workflow → chọn môi trường (`gcp`/`k3d`), tick service, để trống tag = image mới nhất (điền tag cũ = quay về). Job chạy trên runner tự host nhãn `cinema-<env>`.
- Quy trình: code trên nhánh → PR → CI xanh + duyệt → merge vào `main` (không push thẳng `main`).
