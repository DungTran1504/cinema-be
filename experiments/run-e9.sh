#!/usr/bin/env bash
# E9: tắt toàn bộ Redis (cả Sentinel) ở giây 120, bật lại ở giây 240. In "E9 PASS" hoặc "E9 FAIL: <lý do>".
set -euo pipefail
source "$(dirname "$0")/lib/env.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d)
restore() { kubectl -n cinema scale sts redis redis-sentinel --replicas=3 >/dev/null 2>&1 || true; rm -rf "$TMP"; }
trap restore EXIT
reasons=()

"$EXP/lib/check-invariants.sh" --save-restarts "$TMP/restarts"
"$EXP/lib/seed.sh" --room big > "$TMP/seed.json"

k6run e9-redis-outage.js "$TMP/seed.json" "$RAW/E9-$TS.json" > /dev/null 2>&1 &
K6=$!
sleep 120
echo "giây 120: tắt Redis + Sentinel"; kubectl -n cinema scale sts redis redis-sentinel --replicas=0
sleep 120
echo "giây 240: bật lại Redis + Sentinel"; kubectl -n cinema scale sts redis redis-sentinel --replicas=3
wait $K6 || reasons+=("ngưỡng k6 không đạt (xem $RAW/E9-$TS.json.log)")
tail -40 "$RAW/E9-$TS.json.log"

"$EXP/lib/check-invariants.sh" --restarts-baseline "$TMP/restarts" || reasons+=("bất biến hoặc pod khởi động lại")
"$INFRA/scripts/verify-redis.sh" quick || reasons+=("Redis không lành lại")

if [ ${#reasons[@]} -eq 0 ]; then echo "E9 PASS"; else echo "E9 FAIL: ${reasons[*]}"; exit 1; fi
