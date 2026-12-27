#!/usr/bin/env bash
# deploy.sh <service> <tag> <env> [tham số helm thêm] — helm upgrade một service; CI và máy local dùng chung.
# IMAGE_REGISTRY có (CI: ghcr.io/<owner>) ⇒ image <registry>/cinema-<service>; không có ⇒ image local cinema/<service>.
set -euo pipefail
svc=${1:?service}; tag=${2:?tag}; env=${3:?env}; shift 3
D=$(cd "$(dirname "$0")" && pwd)
case $env in
  # Cụm k3d luôn là k3d-cinema; KUBE_CONTEXT khác (vd cinema-gcp còn sót trong shell) ⇒ dừng thay vì deploy nhầm cụm.
  k3d)
    ctx=k3d-cinema
    [ -z "${KUBE_CONTEXT:-}" ] || [ "$KUBE_CONTEXT" = "$ctx" ] || { echo "KUBE_CONTEXT=$KUBE_CONTEXT không phải cụm k3d ($ctx)" >&2; exit 2; }
    ;;
  # Máy còn context của việc khác: chỉ nhận cụm GCP của dự án (runner trên node-1 dùng tên "default" của k3s).
  gcp)
    ctx=${KUBE_CONTEXT:?cần KUBE_CONTEXT cho môi trường $env}
    case $ctx in cinema-gcp|default) ;; *) echo "KUBE_CONTEXT=$ctx không phải cụm GCP (cinema-gcp)" >&2; exit 2 ;; esac
    ;;
  *) echo "môi trường lạ: $env (k3d|gcp)" >&2; exit 2 ;;
esac
if [ -n "${IMAGE_REGISTRY:-}" ]; then
  repo="$(printf '%s' "$IMAGE_REGISTRY" | tr '[:upper:]' '[:lower:]')/cinema-$svc"
else
  repo="cinema/$svc"
fi
# SKIP_IF_OLDER=1 (deploy "bản mới nhất"): không ghi đè bản mới hơn đang chạy. Chỉ định tag cũ = quay về chủ động.
cur=""
[ "${SKIP_IF_OLDER:-0}" = 1 ] && cur=$(helm get values "$svc" --kube-context "$ctx" -n cinema -o json 2>/dev/null | jq -r '.image.tag? // empty' 2>/dev/null || true)
if [ -n "$cur" ] && [ "$cur" != "$tag" ] \
  && git -C "$D" rev-parse -q --verify "$tag^{commit}" >/dev/null 2>&1 \
  && git -C "$D" rev-parse -q --verify "$cur^{commit}" >/dev/null 2>&1 \
  && git -C "$D" merge-base --is-ancestor "$tag" "$cur"; then
  echo "$svc: đang chạy $cur (mới hơn $tag) — bỏ qua"; exit 0
fi
# Deploy hỏng ⇒ tự quay về bản trước (Helm 4: --rollback-on-failure, Helm 3: --atomic); chọn theo số phiên bản.
# Helm 4 dùng server-side apply: trường bị sửa tay (vd kubectl patch hpa) gây xung đột ⇒ --force-conflicts để chart thắng.
case $(helm version --short) in
  v3.*) upgrade_flags=(--atomic) ;;
  *) upgrade_flags=(--rollback-on-failure --force-conflicts) ;;
esac
helm upgrade --install "$svc" "$D/helm/cinema-service" --kube-context "$ctx" -n cinema \
  -f "$D/values/$svc.yaml" -f "$D/values/$env/$svc.yaml" \
  --set image.repository="$repo" --set image.tag="$tag" \
  --wait --timeout "${DEPLOY_TIMEOUT:-10m}" --history-max 10 "${upgrade_flags[@]}" "$@"
