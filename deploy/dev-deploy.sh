#!/usr/bin/env bash
# Đường dev: build image local (Jib), import vào k3d, deploy 4 service bằng deploy.sh. SKIP_BUILD=1 để bỏ bước build.
set -euo pipefail
D=$(cd "$(dirname "$0")" && pwd)
BE=$(cd "$D/.." && pwd)
SERVICES="core-api booking-service realtime-gateway payment-mock"
if [ "${SKIP_BUILD:-}" != 1 ]; then
  (cd "$BE" && JAVA_HOME=$(/usr/libexec/java_home -v 21) ./mvnw -q -DskipTests package jib:dockerBuild)
fi
k3d image import -c cinema $(for s in $SERVICES; do printf 'cinema/%s:dev ' "$s"; done)
# Tag dev không đổi ⇒ thêm annotation để ép rollout lấy image vừa import.
rev=$(date +%s)
for s in $SERVICES; do
  IMAGE_REGISTRY= "$D/deploy.sh" "$s" dev k3d --set-string podAnnotations.rev="$rev"
done
echo "đường dev đã deploy"
