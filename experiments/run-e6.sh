#!/usr/bin/env bash
# E6: deploy lại lần lượt 4 service giữa lúc tải (spec §16). Đạt: tỉ lệ lỗi HTTP ≤ 0,1%; client realtime khớp; bất biến = 0.
set -euo pipefail
source "$(dirname "$0")/lib/env.sh"
source "$EXP/lib/steady.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
reasons=()
export RATE=${RATE:-20} DURATION_S=${DURATION_S:-600}
SUM="$RAW/E6-$TS.json"; CSV="$RAW/E6-$TS.csv.gz"

"$EXP/lib/seed.sh" --room big --showtimes 20 > "$TMP/seed.json"
start=$(date +%s)
k6run steady.js "$TMP/seed.json" "$SUM" "$CSV" & K6=$!
at 60 "$start"
for s in core-api booking-service realtime-gateway payment-mock; do
  IFS='|' read -r registry tag <<< "$(image_of "$s")"
  echo "deploy lại $s ($tag)"
  IMAGE_REGISTRY=$registry "$EXP/../deploy/deploy.sh" "$s" "$tag" "$TARGET" --set-string podAnnotations.rev="$(date +%s)" \
    || reasons+=("deploy $s lỗi")
done
wait $K6 || true

bash "$EXP/lib/outage-window.sh" "$CSV" | tee "$TMP/win.txt"
rate=$(sed -n 's/^error_rate=//p' "$TMP/win.txt")
awk -v r="$rate" 'BEGIN {exit !(r <= 0.001)}' || reasons+=("tỉ lệ lỗi $rate > 0,1%")
mm=$(k6_metric "$SUM" observer_mismatch); echo "ghế lệch ở client realtime: $mm"
[ "$mm" = 0 ] || reasons+=("client realtime lệch $mm ghế")
"$EXP/lib/check-invariants.sh" || reasons+=("bất biến")

if [ ${#reasons[@]} -eq 0 ]; then echo "E6 PASS (tỉ lệ lỗi $rate)"; else echo "E6 FAIL: ${reasons[*]}"; exit 1; fi
