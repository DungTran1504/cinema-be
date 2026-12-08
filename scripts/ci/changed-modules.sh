#!/usr/bin/env bash
# stdin: đường dẫn file đổi (mỗi dòng một) → stdout: mảng JSON service cần build, thứ tự cố định.
set -euo pipefail
SERVICES=(core-api booking-service realtime-gateway payment-mock)
all=0
picked=" "  # bash 3.2 trên macOS không có mảng kết hợp
while IFS= read -r f || [ -n "$f" ]; do
  [ -z "$f" ] && continue
  case "$f" in
    common/*|test-support/*|config/*|db/*|pom.xml|mvnw|mvnw.cmd|.mvn/*|.github/workflows/*|scripts/ci/*) all=1 ;;
    core-api/*|booking-service/*|realtime-gateway/*|payment-mock/*) picked="$picked${f%%/*} " ;;
    scripts/*|experiments/*|docs/*|*.md) ;;
    *) all=1 ;;
  esac
done
out=()
hit=0
for s in "${SERVICES[@]}"; do
  case "$picked" in *" $s "*) hit=1 ;; *) hit=0 ;; esac
  if [ "$all" = 1 ] || [ "$hit" = 1 ]; then out+=("$s"); fi
done
if [ ${#out[@]} -eq 0 ]; then echo '[]'; else printf '%s\n' "${out[@]}" | jq -Rnc '[inputs]'; fi
