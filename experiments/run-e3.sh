#!/usr/bin/env bash
# E3: tăng tải tới khi lỗi > 1% hoặc p95 > 1 giây; ghi trần + CPU VM4 quanh điểm gãy (spec §16). Mặc định TARGET=gcp.
# In "E3 XONG: trần = …" (thí nghiệm đo, không có đạt/không đạt).
set -euo pipefail
export TARGET=${TARGET:-gcp}
source "$(dirname "$0")/lib/env.sh"
source "$EXP/lib/steady.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d)
export START_RATE=${START_RATE:-10} MAX_RATE=${MAX_RATE:-600} RAMP_S=${RAMP_S:-1200}
CPU_PID=""; LIGHTENED=0
cleanup() {
  [ -n "$CPU_PID" ] && kill "$CPU_PID" 2>/dev/null || true
  # Trả giám sát về bình thường kể cả khi lượt đo hỏng giữa chừng.
  [ "$LIGHTENED" = 1 ] && { "$INFRA/monitoring/install.sh" >/dev/null || echo "CẢNH BÁO: chưa trả được giám sát về bình thường, chạy lại cinema-infra/monitoring/install.sh" >&2; }
  rm -rf "$TMP"
}
trap cleanup EXIT

"$EXP/lib/seed.sh" --room big --showtimes 20 > "$TMP/seed.json"
CPU="$RAW/E3-vm4cpu-$TS.txt"; : > "$CPU"
if [ "$TARGET" = gcp ]; then
  # Spec §16: ngừng thu log, giãn chu kỳ metric để VM4 không thành nút cổ chai.
  LIGHT=1 "$INFRA/monitoring/install.sh"; LIGHTENED=1
  "$EXP/lib/vm4-cpu.sh" $((RAMP_S + 120)) > "$CPU" & CPU_PID=$!
fi
k6rc=0
k6run e3-ramp.js "$TMP/seed.json" "$RAW/E3-$TS.json" "$RAW/E3-$TS.csv.gz" || k6rc=$?
case $k6rc in
  0) k6note="k6 chạy hết đường tăng tải" ;;
  99) k6note="k6 dừng sớm vì vượt ngưỡng (lỗi > 1% hoặc p95 > 1 giây, tính dồn từ đầu)" ;;
  *) k6note="k6 thoát bất thường (mã $k6rc) — xem $RAW/E3-$TS.json.log" ;;
esac
echo "$k6note"

python3 "$EXP/lib/ceiling.py" "$RAW/E3-$TS.csv.gz" --start-rate "$START_RATE" --max-rate "$MAX_RATE" --ramp-s "$RAMP_S" | tee "$TMP/ceiling.txt"
val() { sed -n "s/^$1=//p" "$TMP/ceiling.txt"; }
rate=$(val ceiling_rate); reason=$(val reason); at=$(val at_s); t0=$(val t0)

cpu=""
if [ -s "$CPU" ] && [ "${t0:-0}" != 0 ]; then
  cpu=$(cpu_peak_in "$CPU" $((t0 + at - 30)) $((t0 + at + 30)))
  echo "CPU VM4 quanh điểm gãy (±30 s): ${cpu:-không có mẫu}%"
fi
if [ "$reason" = no-data ]; then
  echo "E3 XONG: không có dữ liệu ($k6note)"; exit 1
elif [ -n "$cpu" ] && awk -v c="$cpu" 'BEGIN {exit !(c > 85)}'; then
  echo "E3 XONG: trần ≥ $rate hành trình/giây — giới hạn ở máy tạo tải (VM4 ${cpu}% quanh điểm gãy), không ở cụm"
elif [ "$reason" = none ]; then
  echo "E3 XONG: trần ≥ $rate hành trình/giây (chưa gãy; $k6note)"
else
  echo "E3 XONG: trần = $rate hành trình/giây (gãy vì $reason ở giây $at); xem Grafana để tìm điểm nghẽn"
fi
