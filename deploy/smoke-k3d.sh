#!/usr/bin/env bash
# Chạy scripts/smoke.sh qua ingress của k3d.
set -euo pipefail
D=$(cd "$(dirname "$0")" && pwd)
BE=$(cd "$D/.." && pwd)
INFRA=$(cd "$BE/../cinema-infra" && pwd)
val() { grep "^$1=" "$INFRA/secrets/k3d.env" | cut -d= -f2-; }
kubectl --context k3d-cinema -n cinema port-forward svc/booking-service 18092:8080 >/dev/null 2>&1 &
PF=$!; trap 'kill $PF 2>/dev/null || true' EXIT
for _ in $(seq 1 20); do curl -sf localhost:18092/actuator/health/liveness >/dev/null && break; sleep 0.5; done
CORE=http://admin.cinema.localhost:8088 BOOK=http://admin.cinema.localhost:8088 PAY=http://pay.cinema.localhost:8088 \
METRICS=http://localhost:18092/actuator/prometheus \
ADMIN_EMAIL=$(val core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_EMAIL) \
ADMIN_PASSWORD=$(val core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD) \
  "$BE/scripts/smoke.sh"
