#!/usr/bin/env bash
# check-invariants.sh [--save-restarts FILE] [--restarts-baseline FILE]
# In từng bất biến tên=giá trị; exit 1 nếu có giá trị ≠ 0 hoặc pod (có từ lúc lưu mốc) trong cinema khởi động lại thêm.
set -euo pipefail
source "$(dirname "$0")/env.sh"
source "$(dirname "$0")/steady.sh"
save=""; baseline=""
while [ $# -gt 0 ]; do
  case $1 in
    --save-restarts) save=$2; shift 2 ;;
    --restarts-baseline) baseline=$2; shift 2 ;;
    *) echo "tham số lạ: $1" >&2; exit 2 ;;
  esac
done
if [ -n "$save" ]; then restart_map > "$save"; exit 0; fi
bad=0
while IFS='|' read -r name value; do
  [ -z "$name" ] && continue
  echo "$name=$value"
  [ "$value" = 0 ] || bad=1
done < <(psql_cinema < "$EXP/lib/invariants.sql")
if [ -n "$baseline" ]; then
  restart_map > "$baseline.after"
  inc=$(restart_increase "$baseline" "$baseline.after")
  echo "pod_restarts=$inc"
  [ "$inc" = 0 ] || bad=1
fi
exit $bad
