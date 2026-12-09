#!/usr/bin/env bash
# resolve-tag.sh <service> — tag image GHCR để deploy. TAG có ⇒ kiểm tồn tại rồi dùng (cho phép quay về bản cũ);
# TAG trống ⇒ commit mới nhất trong lịch sử HEAD có image (CI chỉ build service có đổi nên không phải commit nào cũng có).
# env: OWNER, TOKEN (GITHUB_TOKEN quyền packages: read), TAG. Chạy trong repo git đủ lịch sử.
set -euo pipefail
svc=${1:?service}
repo="${OWNER:?OWNER}/cinema-$svc"
repo=$(printf '%s' "$repo" | tr '[:upper:]' '[:lower:]')
tok=$(curl -fsS -u "x:${TOKEN:?TOKEN}" "https://ghcr.io/token?scope=repository:$repo:pull" | jq -r .token)
tags=$(curl -fsS -H "Authorization: Bearer $tok" "https://ghcr.io/v2/$repo/tags/list?n=1000" 2>/dev/null | jq -r '.tags[]?' || true)
[ -n "$tags" ] || { echo "$svc chưa có image nào trên ghcr.io/$repo" >&2; exit 1; }
if [ -n "${TAG:-}" ]; then
  grep -qx -- "$TAG" <<< "$tags" || { echo "ghcr.io/$repo không có image tag $TAG" >&2; exit 1; }
  echo "$TAG"; exit 0
fi
for sha in $(git log --first-parent --format=%H -n 500 HEAD); do
  t=${sha::12}
  grep -qx -- "$t" <<< "$tags" && { echo "$t"; exit 0; }
done
echo "$svc chưa có image nào khớp 500 commit gần nhất của nhánh" >&2; exit 1
