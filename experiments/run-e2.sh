#!/usr/bin/env bash
# E2: 500 khách online + 5 thu ngân cùng một suất. In "E2 PASS" hoặc "E2 FAIL: <lý do>".
set -euo pipefail
source "$(dirname "$0")/lib/env.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"; SUMMARY="$RAW/E2-$TS.json"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
reasons=()

"$EXP/lib/check-invariants.sh" --save-restarts "$TMP/restarts"
"$EXP/lib/seed.sh" --room small --cashiers 5 > "$TMP/seed.json"
SHOW=$(jq -r .showtimeId "$TMP/seed.json")

# Ghi số bản HPA mỗi 10 giây trong lúc tải (spec §13: tự scale).
HPA_LOG="$RAW/E2-hpa-$TS.tsv"
printf 'giây\tbooking_bản\tbooking_cpu%%\trealtime_bản\trealtime_cpu%%\n' > "$HPA_LOG"
( start=$(date +%s)
  while true; do
    # Lỗi tạm của kubectl không được làm dừng vòng ghi (tiêu chí tự scale dựa vào nó).
    row=$(kubectl -n cinema get hpa booking-service realtime-gateway -o json 2>/dev/null | jq -r '
      [.items[] | {(.metadata.name): [.status.currentReplicas, (.status.currentMetrics[0].resource.current.averageUtilization // "-")]}] | add
      | [.["booking-service"][0], .["booking-service"][1], .["realtime-gateway"][0], .["realtime-gateway"][1]] | @tsv' 2>/dev/null || true)
    [ -n "$row" ] && printf '%s\t%s\n' "$(( $(date +%s) - start ))" "$row" >> "$HPA_LOG"
    sleep 10
  done ) &
HPA_PID=$!
k6run e2-online-vs-counter.js "$TMP/seed.json" "$SUMMARY" || reasons+=("ngưỡng k6 không đạt")
kill $HPA_PID 2>/dev/null || true
min=$(kubectl -n cinema get hpa booking-service -o jsonpath='{.spec.minReplicas}')
peak=$(awk -F'\t' 'NR > 1 && $2 > m {m = $2} END {print m + 0}' "$HPA_LOG")
echo "HPA booking-service: min=$min, cao nhất trong lúc tải=$peak (chi tiết: $HPA_LOG)"
[ "$peak" -gt "$min" ] || reasons+=("booking-service không tự scale lên khi tải")
sleep 5
"$EXP/lib/check-invariants.sh" --restarts-baseline "$TMP/restarts" || reasons+=("bất biến hoặc pod khởi động lại")

k6_sales=$(jq -r '.metrics.counter_sales.count // 0' "$SUMMARY")
db_sales=$(psql_cinema "select count(*) from booking.orders where showtime_id = '$SHOW' and channel = 'COUNTER' and status = 'PAID'")
bad_seats=$(psql_cinema "select count(*) from booking.seat_inventory s where s.showtime_id = '$SHOW' and s.status = 'SOLD'
  and (select count(*) from booking.ticket t where t.showtime_id = s.showtime_id and t.seat_id = s.seat_id and t.status <> 'VOID') <> 1")
echo "đơn quầy: k6=$k6_sales, DB=$db_sales; ghế SOLD không đúng 1 vé=$bad_seats"
[ "$k6_sales" = "$db_sales" ] || reasons+=("số đơn quầy k6 ≠ DB")
[ "$bad_seats" = 0 ] || reasons+=("ghế SOLD không đúng 1 vé")

if [ ${#reasons[@]} -eq 0 ]; then echo "E2 PASS (tóm tắt: $SUMMARY)"; else echo "E2 FAIL: ${reasons[*]}"; exit 1; fi
