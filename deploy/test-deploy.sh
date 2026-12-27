#!/usr/bin/env bash
# Test deploy.sh với helm giả: chọn đúng cờ quay về theo bản Helm, ghim context, đúng image.
set -u
D=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/helm" <<'STUB'
#!/bin/bash
if [ "$1" = version ]; then echo "$FAKE_HELM_VERSION+gabc"; exit 0; fi
if [ "$1" = upgrade ] && [ "$2" = --help ]; then printf 'Flags:\n      --atomic\n      --rollback-on-failure\n'; exit 0; fi
if [ "$1" = get ] && [ "$2" = values ]; then [ -n "${FAKE_CUR:-}" ] && printf '{"image":{"tag":"%s"}}\n' "$FAKE_CUR" || echo null; exit 0; fi
echo "$@" > "$ARGS_FILE"
STUB
chmod +x "$TMP/helm"
fail=0
run() { PATH="$TMP:$PATH" FAKE_HELM_VERSION=$1 ARGS_FILE="$TMP/args" IMAGE_REGISTRY=$2 bash "$D/deploy.sh" booking-service abc123 k3d >/dev/null 2>&1; cat "$TMP/args"; }
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }
A4=$(run v4.3.3 ghcr.io/Owner); A3=$(run v3.12.3 "")
check "Helm 4 ⇒ --rollback-on-failure (không --atomic)" 'grep -q -- "--rollback-on-failure" <<< "$A4" && ! grep -q -- "--atomic" <<< "$A4"'
check "Helm 3 ⇒ --atomic" 'grep -q -- "--atomic" <<< "$A3" && ! grep -q -- "--rollback-on-failure" <<< "$A3"'
check "Helm 4 ⇒ --force-conflicts (sửa tay trong cụm không chặn deploy)" 'grep -q -- "--force-conflicts" <<< "$A4"'
check "Helm 3 ⇒ không --force-conflicts (Helm 3 không có cờ này)" '! grep -q -- "--force-conflicts" <<< "$A3"'
check "ghim --kube-context k3d-cinema" 'grep -q -- "--kube-context k3d-cinema" <<< "$A4"'
rm -f "$TMP/args"; PATH="$TMP:$PATH" FAKE_HELM_VERSION=v4.3.3 ARGS_FILE="$TMP/args" KUBE_CONTEXT=cinema-gcp bash "$D/deploy.sh" booking-service abc123 k3d >/dev/null 2>&1; rc=$?
check "env k3d mà KUBE_CONTEXT=cinema-gcp sót trong shell ⇒ dừng, không deploy lên GCP" '[ "$rc" != 0 ] && [ ! -f "$TMP/args" ]'
gcp() { rm -f "$TMP/args"; PATH="$TMP:$PATH" FAKE_HELM_VERSION=v4.3.3 ARGS_FILE="$TMP/args" KUBE_CONTEXT=$1 bash "$D/deploy.sh" booking-service abc123 gcp >/dev/null 2>&1; [ -f "$TMP/args" ] && grep -o -- "--kube-context [^ ]*" "$TMP/args" || echo dừng; }
check "env gcp: nhận cinema-gcp (máy quản trị) và default (runner trên node-1)" '[ "$(gcp cinema-gcp)" = "--kube-context cinema-gcp" ] && [ "$(gcp default)" = "--kube-context default" ]'
for c in cluster-a k3d-cinema ""; do
  check "env gcp mà KUBE_CONTEXT='$c' ⇒ dừng, không deploy nhầm cụm" '[ "$(gcp "$c")" = dừng ]'
done
check "image từ GHCR, owner viết thường" 'grep -q "image.repository=ghcr.io/owner/cinema-booking-service" <<< "$A4"'
check "đường dev dùng image local" 'grep -q "image.repository=cinema/booking-service" <<< "$A3"'
# SKIP_IF_OLDER=1 (deploy "bản mới nhất"): không ghi đè bản mới hơn đang chạy. Không bật: chỉ định tag cũ = quay về chủ động.
G="$TMP/repo"; mkdir -p "$G/deploy"; cp "$D/deploy.sh" "$G/deploy/"
git -C "$G" init -q && git -C "$G" -c user.email=t@t -c user.name=t commit -q --allow-empty -m c1
c1=$(git -C "$G" rev-parse --short=12 HEAD)
git -C "$G" -c user.email=t@t -c user.name=t commit -q --allow-empty -m c2
c2=$(git -C "$G" rev-parse --short=12 HEAD)
rung() { rm -f "$TMP/args"; PATH="$TMP:$PATH" FAKE_HELM_VERSION=v4.3.3 ARGS_FILE="$TMP/args" FAKE_CUR=$2 SKIP_IF_OLDER=${SKIP:-1} bash "$G/deploy/deploy.sh" core-api "$1" k3d >/dev/null 2>&1; [ -f "$TMP/args" ] && echo upgrade || echo skip; }
check "bản đang chạy mới hơn ⇒ bỏ qua" '[ "$(rung "$c1" "$c2")" = skip ]'
check "bản mới hơn bản đang chạy ⇒ deploy" '[ "$(rung "$c2" "$c1")" = upgrade ]'
check "deploy lại đúng bản đang chạy ⇒ deploy" '[ "$(rung "$c2" "$c2")" = upgrade ]'
check "tag không phải commit (dev) ⇒ deploy" '[ "$(rung dev "$c2")" = upgrade ]'
check "chưa có release ⇒ deploy" '[ "$(rung "$c1" "")" = upgrade ]'
check "không bật SKIP_IF_OLDER, tag cũ hơn ⇒ vẫn deploy (quay về)" '[ "$(SKIP=0 rung "$c1" "$c2")" = upgrade ]'
# dev-deploy build đúng kiến trúc của Docker: image amd64 trên Mac ARM chạy giả lập Rosetta (sai số đo E1/E2).
B="$TMP/be"; mkdir -p "$B/deploy"; cp "$D/dev-deploy.sh" "$B/deploy/"
printf '#!/bin/bash\n' > "$B/deploy/deploy.sh"; printf '#!/bin/bash\necho "$@" > "$ARGS_FILE"\n' > "$B/mvnw"
printf '#!/bin/bash\necho "$FAKE_ARCH"\n' > "$TMP/docker"; printf '#!/bin/bash\n' > "$TMP/k3d"
chmod +x "$B/deploy/deploy.sh" "$B/mvnw" "$TMP/docker" "$TMP/k3d"
rund() { rm -f "$TMP/args"; PATH="$TMP:$PATH" FAKE_ARCH=$1 ARGS_FILE="$TMP/args" bash "$B/deploy/dev-deploy.sh" >/dev/null 2>&1; cat "$TMP/args" 2>/dev/null; }
check "dev: Docker aarch64 ⇒ build linux/arm64" 'grep -q -- "-Djib.from.platforms=linux/arm64" <<< "$(rund aarch64)"'
check "dev: Docker x86_64 ⇒ build linux/amd64" 'grep -q -- "-Djib.from.platforms=linux/amd64" <<< "$(rund x86_64)"'
exit $fail
