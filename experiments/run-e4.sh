#!/usr/bin/env bash
# E4: tắt cứng VM chứa Postgres chính giữa lúc tải (spec §16). Chỉ chạy TARGET=gcp.
# Đạt: phục vụ lại ≤ 60 giây; 0 đơn PAID bị mất; client realtime khớp sơ đồ; bất biến = 0.
set -euo pipefail
export TARGET=gcp
source "$(dirname "$0")/lib/env.sh"
source "$EXP/lib/steady.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
reasons=()
export RATE=${RATE:-20} DURATION_S=${DURATION_S:-600}
SUM="$RAW/E4-$TS.json"; CSV="$RAW/E4-$TS.csv.gz"

"$EXP/lib/seed.sh" --room big --showtimes 20 > "$TMP/seed.json"
victim=$(kubectl -n cinema get pod -l cnpg.io/cluster=cinema-pg,cnpg.io/instanceRole=primary -o jsonpath='{.items[0].spec.nodeName}')
other=$(for n in cinema-node-1 cinema-node-2 cinema-node-3; do [ "$n" != "$victim" ] && echo "$n" && break; done)
echo "nút sẽ tắt (đang chứa Postgres chính): $victim; đường hầm API qua $other"
"$INFRA/gcp/tunnel.sh" stop >/dev/null; "$INFRA/gcp/tunnel.sh" start "$other"
# k6 bắn vào hai nút còn lại suốt lượt (khách thật đi qua Cloudflare cũng không vào nút đã chết);
# cửa sổ lỗi đo việc dịch vụ trên hai nút đó phục hồi sau khi Postgres chính và pod trên nút chết biến mất.
export BASES=$(bases_without "$victim")
restore() { "$INFRA/gcp/power.sh" start nodes >/dev/null 2>&1 || true; rm -rf "$TMP"; }
trap restore EXIT

start=$(date +%s)
k6run steady.js "$TMP/seed.json" "$SUM" "$CSV" & K6=$!
at 180 "$start"
kill_at=$(date +%s)
echo "giây 180: tắt cứng $victim"
( "$INFRA/gcp/ssh.sh" "$victim" 'sudo sh -c "echo 1 > /proc/sys/kernel/sysrq; echo o > /proc/sysrq-trigger"' >/dev/null 2>&1 ) & SSH=$!
sleep 15; kill "$SSH" 2>/dev/null || true
# Lệnh tắt chạy nền và nuốt lỗi; phải xác nhận VM đã tắt thật, nếu không E4 sẽ PASS rỗng.
state=""
for _ in $(seq 1 12); do
  state=$("$INFRA/gcp/vm-status.sh" "$victim" 2>/dev/null || true)
  [ "$state" = TERMINATED ] && break; sleep 5
done
[ "$state" = TERMINATED ] || reasons+=("không tắt được $victim (trạng thái $state) — thí nghiệm không hợp lệ")
wait $K6 || true

bash "$EXP/lib/outage-window.sh" "$CSV" --from $((kill_at - 5)) | tee "$TMP/win.txt"
window=$(sed -n 's/^window_s=//p' "$TMP/win.txt")
[ "$window" -le 60 ] || reasons+=("phục vụ lại sau ${window} giây (> 60)")
lost=$(paid_lost "$SUM.log"); echo "đơn PAID bị mất: $lost"
[ "$lost" = 0 ] || reasons+=("mất $lost đơn PAID")
mm=$(k6_metric "$SUM" observer_mismatch); echo "ghế lệch ở client realtime: $mm"
[ "$mm" = 0 ] || reasons+=("client realtime lệch $mm ghế")
"$EXP/lib/check-invariants.sh" || reasons+=("bất biến")

echo "bật lại $victim"; "$INFRA/gcp/power.sh" start nodes
kubectl wait "node/$victim" --for=condition=Ready --timeout=900s || reasons+=("$victim không Ready lại")

if [ ${#reasons[@]} -eq 0 ]; then echo "E4 PASS (cửa sổ lỗi ${window} giây)"; else echo "E4 FAIL: ${reasons[*]}"; exit 1; fi
