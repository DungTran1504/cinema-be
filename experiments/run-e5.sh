#!/usr/bin/env bash
# E5: giết riêng lẻ pod Postgres chính (giây 120), Redis master (300), mọi pod realtime-gateway (480) giữa lúc tải.
# Đạt (spec §16, như E4 cho từng thành phần): mỗi lần phục vụ lại ≤ 60 giây; 0 đơn PAID mất; client realtime khớp; bất biến = 0.
set -euo pipefail
source "$(dirname "$0")/lib/env.sh"
source "$EXP/lib/steady.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
reasons=()
export RATE=${RATE:-20} DURATION_S=${DURATION_S:-720}
SUM="$RAW/E5-$TS.json"; CSV="$RAW/E5-$TS.csv.gz"

"$EXP/lib/seed.sh" --room big --showtimes 20 > "$TMP/seed.json"
start=$(date +%s)
k6run steady.js "$TMP/seed.json" "$SUM" "$CSV" & K6=$!

at 120 "$start"; t_pg=$(date +%s)
pg=$(kubectl -n cinema get pod -l cnpg.io/cluster=cinema-pg,cnpg.io/instanceRole=primary -o jsonpath='{.items[0].metadata.name}')
echo "giây 120: xóa cứng pod Postgres chính $pg"; kubectl -n cinema delete pod "$pg" --grace-period=0 --force >/dev/null 2>&1 || true

at 300 "$start"; t_redis=$(date +%s)
master=$(kubectl -n cinema exec redis-sentinel-0 -c sentinel -- redis-cli -p 26379 --raw SENTINEL get-master-addr-by-name cinema | head -1)
echo "giây 300: xóa cứng Redis master ${master%%.*}"; kubectl -n cinema delete pod "${master%%.*}" --grace-period=0 --force >/dev/null 2>&1 || true

at 480 "$start"; t_gw=$(date +%s)
echo "giây 480: xóa cứng mọi pod realtime-gateway"
kubectl -n cinema delete pod -l app.kubernetes.io/name=realtime-gateway --grace-period=0 --force >/dev/null 2>&1 || true
wait $K6 || true

for pair in "postgres:$t_pg" "redis:$t_redis" "realtime-gateway:$t_gw"; do
  name=${pair%%:*}; t=${pair#*:}
  w=$(bash "$EXP/lib/outage-window.sh" "$CSV" --from $((t - 5)) --to $((t + 150)) | sed -n 's/^window_s=//p')
  echo "$name: cửa sổ lỗi ${w} giây" | tee -a "$RAW/E5-windows-$TS.txt"
  [ "$w" -le 60 ] || reasons+=("$name phục vụ lại sau ${w} giây")
done
lost=$(paid_lost "$SUM.log"); echo "đơn PAID bị mất: $lost"
[ "$lost" = 0 ] || reasons+=("mất $lost đơn PAID")
mm=$(k6_metric "$SUM" observer_mismatch); echo "ghế lệch ở client realtime: $mm"
[ "$mm" = 0 ] || reasons+=("client realtime lệch $mm ghế")
"$EXP/lib/check-invariants.sh" || reasons+=("bất biến")

if [ ${#reasons[@]} -eq 0 ]; then echo "E5 PASS"; else echo "E5 FAIL: ${reasons[*]}"; exit 1; fi
