#!/usr/bin/env bash
# Test hàm trong steady.sh bằng dữ liệu giả (không cần cụm).
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
source "$DIR/steady.sh"
fail=0
want() { if [ "$1" = "$2" ]; then echo "OK   $3"; else echo "SAI  $3: muốn '$2', nhận '$1'"; fail=1; fi; }

want "$(bases_without cinema-node-1)" "http://10.10.0.12:30080,http://10.10.0.13:30080" "bỏ nút 1 khỏi danh sách bắn tải"
want "$(bases_without cinema-node-3)" "http://10.10.0.11:30080,http://10.10.0.12:30080" "bỏ nút 3 khỏi danh sách bắn tải"

# Khởi động lại: chỉ tính pod có từ trước (cùng uid); pod mới (tạo lại) không tính, pod biến mất không làm âm.
echo '{"a": 0, "b": 2, "gone": 5}' > "$TMP/before.json"
echo '{"a": 1, "b": 2, "new": 3}' > "$TMP/after.json"
want "$(restart_increase "$TMP/before.json" "$TMP/after.json")" 1 "đếm tăng theo từng pod cũ"
echo '{"a": 0, "b": 2}' > "$TMP/after2.json"
want "$(restart_increase "$TMP/before.json" "$TMP/after2.json")" 0 "pod scale-down/biến mất không làm âm"

kubectl() { echo "$IMG"; }
IMG=ghcr.io/owner/cinema-core-api:abc123def456; want "$(image_of core-api)" "ghcr.io/owner|abc123def456" "image GHCR ⇒ registry|tag"
IMG=cinema/core-api:dev; want "$(image_of core-api)" "|dev" "image local ⇒ registry rỗng"

printf 'msg="PAID 11111111-2222-3333-4444-555555555555"\nmsg="PAID 66666666-7777-8888-9999-000000000000"\nmsg="PAID 11111111-2222-3333-4444-555555555555"\n' > "$TMP/k6.log"
psql_cinema() { cat > "$TMP/sql"; echo 1; }
want "$(paid_lost "$TMP/k6.log")" 1 "2 đơn PAID trong log, DB còn 1 ⇒ mất 1"
: > "$TMP/empty.log"; want "$(paid_lost "$TMP/empty.log")" 0 "log không có đơn PAID ⇒ 0"
# CPU VM4 trong cửa sổ quanh điểm gãy (không lấy đỉnh cả lượt).
printf '100 20.0\n130 40.5\n160 70.0\n190 99.0\n' > "$TMP/cpu.txt"
want "$(cpu_peak_in "$TMP/cpu.txt" 120 170)" 70.0 "đỉnh CPU trong cửa sổ, bỏ mẫu ngoài cửa sổ"
want "$(cpu_peak_in "$TMP/cpu.txt" 500 600)" "" "không có mẫu trong cửa sổ ⇒ rỗng"
exit $fail
