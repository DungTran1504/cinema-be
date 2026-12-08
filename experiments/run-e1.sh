#!/usr/bin/env bash
# E1: 1.000 người giành 20 ghế. In "E1 PASS" hoặc "E1 FAIL: <lý do>".
set -euo pipefail
source "$(dirname "$0")/lib/env.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
reasons=()

"$EXP/lib/check-invariants.sh" --save-restarts "$TMP/restarts"
"$EXP/lib/seed.sh" --room big > "$TMP/seed.json"
SHOW=$(jq -r .showtimeId "$TMP/seed.json")
TARGETS=$(jq -r '[.seats[] | select((.row == 5 or .row == 6) and .col >= 4 and .col <= 13) | .id] | join(",")' "$TMP/seed.json")

k6run e1-contention.js "$TMP/seed.json" "$RAW/E1-$TS.json" || reasons+=("ngưỡng k6 không đạt")
sleep 5
"$EXP/lib/check-invariants.sh" --restarts-baseline "$TMP/restarts" || reasons+=("bất biến hoặc pod khởi động lại")

IFS='|' read -r tickets seats_sold < <(psql_cinema "select count(*), count(distinct seat_id) from booking.ticket
  where showtime_id = '$SHOW' and status <> 'VOID' and seat_id = any('{$TARGETS}'::uuid[])")
paid=$(psql_cinema "select count(*) from booking.orders where showtime_id = '$SHOW' and status = 'PAID'")
echo "vé trên 20 ghế mục tiêu=$tickets, ghế đã bán=$seats_sold, đơn PAID=$paid"
[ "$tickets" = "$seats_sold" ] || reasons+=("có ghế nhiều hơn một vé")
[ "$seats_sold" -le 20 ] || reasons+=("bán quá 20 ghế")
[ "$paid" -gt 0 ] || reasons+=("không đơn nào PAID")

if [ ${#reasons[@]} -eq 0 ]; then echo "E1 PASS (tóm tắt: $RAW/E1-$TS.json)"; else echo "E1 FAIL: ${reasons[*]}"; exit 1; fi
