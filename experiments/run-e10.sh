#!/usr/bin/env bash
# E10: cắt mạng một nút với hai nút còn lại (giây 180–360) giữa lúc tải (spec §16). Chỉ chạy TARGET=gcp.
# Đạt: không lúc nào có hai Postgres chính; API k3s vẫn trả lời (etcd giữ đa số); hai nút còn lại phục vụ lại ≤ 60 giây; bất biến = 0.
# Cắt bằng iptables trên chính nút đó (chặn ngay cả kết nối đang mở); SSH qua IAP đi từ 35.235.240.0/20 nên vẫn gỡ được.
set -euo pipefail
export TARGET=gcp
NODE=${NODE:-cinema-node-3}
source "$(dirname "$0")/lib/env.sh"
source "$EXP/lib/steady.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d)
heal() { "$INFRA/gcp/ssh.sh" "$NODE" 'sudo iptables -D INPUT -s 10.10.0.0/24 -j DROP; sudo iptables -D OUTPUT -d 10.10.0.0/24 -j DROP' >/dev/null 2>&1 || true; }
trap 'heal; rm -rf "$TMP"' EXIT
reasons=()
export RATE=${RATE:-20} DURATION_S=${DURATION_S:-600}
SUM="$RAW/E10-$TS.json"; CSV="$RAW/E10-$TS.csv.gz"
# k6 chỉ bắn vào hai nút còn lại; đường hầm API cũng đi qua nút khác.
export BASES=$(bases_without "$NODE")
other=$(for n in cinema-node-1 cinema-node-2 cinema-node-3; do [ "$n" != "$NODE" ] && echo "$n" && break; done)
"$INFRA/gcp/tunnel.sh" stop >/dev/null; "$INFRA/gcp/tunnel.sh" start "$other"

"$EXP/lib/seed.sh" --room big --showtimes 20 > "$TMP/seed.json"
start=$(date +%s)
k6run steady.js "$TMP/seed.json" "$SUM" "$CSV" & K6=$!
at 180 "$start"
iso_at=$(date +%s)
echo "giây 180: cô lập $NODE"
"$INFRA/gcp/ssh.sh" "$NODE" 'sudo iptables -I INPUT 1 -s 10.10.0.0/24 -j DROP && sudo iptables -I OUTPUT 1 -d 10.10.0.0/24 -j DROP' >/dev/null
max_primary=0; api_fail=0
while [ $(($(date +%s) - start)) -lt 360 ]; do
  n=$(kubectl -n cinema get pod -l cnpg.io/cluster=cinema-pg,cnpg.io/instanceRole=primary -o name 2>/dev/null | grep -c . || true)
  [ "$n" -gt "$max_primary" ] && max_primary=$n
  kubectl get --raw /readyz >/dev/null 2>&1 || api_fail=$((api_fail + 1))
  echo "$(date +%s) primary=$n" >> "$RAW/E10-primary-$TS.txt"
  sleep 5
done
echo "giây 360: gỡ cô lập"; heal
wait $K6 || true

echo "số Postgres chính cao nhất cùng lúc: $max_primary; lần API không trả lời: $api_fail"
[ "$max_primary" -le 1 ] || reasons+=("có $max_primary Postgres chính cùng lúc")
[ "$api_fail" = 0 ] || reasons+=("API k3s không trả lời $api_fail lần")
# Như E4: phát hiện nút mất liên lạc mất ~20–30 giây là bình thường; đạt khi hai nút còn lại phục vụ lại ≤ 60 giây.
bash "$EXP/lib/outage-window.sh" "$CSV" --from $((iso_at - 5)) | tee "$TMP/win.txt"
window=$(sed -n 's/^window_s=//p' "$TMP/win.txt")
[ "$window" -le 60 ] || reasons+=("hai nút còn lại phục vụ lại sau ${window} giây (> 60)")
lost=$(paid_lost "$SUM.log"); echo "đơn PAID bị mất: $lost"
[ "$lost" = 0 ] || reasons+=("mất $lost đơn PAID")
kubectl wait "node/$NODE" --for=condition=Ready --timeout=600s >/dev/null || reasons+=("$NODE không Ready lại")
kubectl -n cinema wait cluster/cinema-pg --for=condition=Ready --timeout=600s >/dev/null || reasons+=("Postgres không về đủ 3 bản")
"$EXP/lib/check-invariants.sh" || reasons+=("bất biến")

if [ ${#reasons[@]} -eq 0 ]; then echo "E10 PASS"; else echo "E10 FAIL: ${reasons[*]}"; exit 1; fi
