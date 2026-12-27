#!/usr/bin/env bash
# smoke-cluster.sh <k3d|gcp> — chạy scripts/smoke.sh qua ingress của cụm.
set -euo pipefail
D=$(cd "$(dirname "$0")" && pwd)
BE=$(cd "$D/.." && pwd)
case ${1:-} in
  k3d)
    ctx=k3d-cinema
    web=http://admin.cinema.localhost:8088
    pay=http://pay.cinema.localhost:8088
    ;;
  gcp)
    ctx=cinema-gcp
    domain=$(grep -ho 'admin\.[A-Za-z0-9.-]*' "$D/values/gcp/core-api.yaml" | head -1 | sed 's/^admin\.//')
    [ -n "$domain" ] && [ "$domain" != DOMAIN ] || { echo "chưa chạy cinema-infra/scripts/set-domain.sh" >&2; exit 1; }
    web=https://admin.$domain
    pay=https://pay.$domain
    # Cụm thật chỉ nhận trang trả về của tên miền thật; kiểm xong thì khóa rạp thử.
    export RETURN_URL_TEMPLATE="https://{slug}.$domain/" LOCK_AFTER=1
    ;;
  *) echo "dùng: smoke-cluster.sh k3d|gcp" >&2; exit 2 ;;
esac
INFRA=$(cd "$BE/../cinema-infra" && pwd)
SECRETS="$INFRA/secrets/$1.env"
val() { grep "^$1=" "$SECRETS" | cut -d= -f2-; }
# Thiếu thì dừng, không để smoke.sh rơi về tài khoản mẫu.
email=$(val core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_EMAIL) && password=$(val core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD) \
  || { echo "thiếu tài khoản quản trị nền tảng trong $SECRETS" >&2; exit 1; }
kubectl --context "$ctx" -n cinema port-forward svc/booking-service 18092:8080 >/dev/null 2>&1 &
PF=$!; trap 'kill $PF 2>/dev/null || true; wait $PF 2>/dev/null || true' EXIT
for _ in $(seq 1 20); do curl -sf localhost:18092/actuator/health/liveness >/dev/null && break; sleep 0.5; done
CORE=$web BOOK=$web PAY=$pay METRICS=http://localhost:18092/actuator/prometheus \
ADMIN_EMAIL=$email ADMIN_PASSWORD=$password \
  "$BE/scripts/smoke.sh"
