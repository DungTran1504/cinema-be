#!/usr/bin/env bash
# E8: token rạp A đọc/sửa dữ liệu rạp B — quét tự động mọi endpoint /api/v1 của core-api và booking-service.
# In "E8 PASS" hoặc "E8 FAIL: <lý do>".
set -euo pipefail
source "$(dirname "$0")/lib/env.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d)
PFS=()
cleanup() { for p in "${PFS[@]+"${PFS[@]}"}"; do kill "$p" 2>/dev/null || true; done; rm -rf "$TMP"; }
trap cleanup EXIT
reasons=()
run="$(date +%s)"

"$EXP/lib/seed.sh" --room small --name "Rạp A-$run" > "$TMP/a.json"
"$EXP/lib/seed.sh" --room small --cashiers 1 --name "Rạp B-$run" > "$TMP/seed-b.json"
S="$TMP/seed-b.json"
SLUG=$(jq -r .slug "$S"); SHOW=$(jq -r .showtimeId "$S"); OWNER_B=$(jq -r .ownerToken "$S"); CASHIER_B=$(jq -r '.cashiers[0].token' "$S")
seat() { jq -r ".seats[$1].id" "$S"; }
post() { curl -fsS -X POST -H 'Content-Type: application/json' "$@"; }

# Dữ liệu thêm cho B: đơn online đã trả, đơn quầy, lượt giữ còn hiệu lực, ảnh poster.
h1=$(post -H "X-Tenant: $SLUG" --data "{\"showtimeId\":\"$SHOW\",\"seatIds\":[\"$(seat 0)\"]}" "$BOOK/api/v1/booking/holds")
o1=$(post -H "X-Tenant: $SLUG" -H "X-Hold-Token: $(jq -r .holdToken <<< "$h1")" \
  --data "{\"holdId\":\"$(jq -r .holdId <<< "$h1")\",\"customerName\":\"Khách B\",\"phone\":\"0901234567\",\"email\":\"b@example.com\",\"returnUrl\":\"${RETURN_URL_TEMPLATE//\{slug\}/$SLUG}\"}" \
  "$BOOK/api/v1/booking/orders")
post "$PAY/api/payments/$(jq -r .paymentId <<< "$o1")/simulate?result=success" >/dev/null
order=""
for _ in $(seq 1 30); do
  order=$(curl -fsS -H "X-Tenant: $SLUG" -H "X-Hold-Token: $(jq -r .holdToken <<< "$h1")" "$BOOK/api/v1/booking/orders/$(jq -r .id <<< "$o1")")
  [ "$(jq -r .status <<< "$order")" = PAID ] && break
  sleep 0.5
done
[ "$(jq -r .status <<< "$order")" = PAID ] || { echo "E8 FAIL: đơn mẫu của B không PAID"; exit 1; }
h2=$(post -H "Authorization: Bearer $CASHIER_B" --data "{\"showtimeId\":\"$SHOW\",\"seatIds\":[\"$(seat 1)\"]}" "$BOOK/api/v1/booking/holds")
post -H "Authorization: Bearer $CASHIER_B" --data "{\"holdId\":\"$(jq -r .holdId <<< "$h2")\",\"paymentMethod\":\"CASH\"}" "$BOOK/api/v1/booking/counter/orders" >/dev/null
h3=$(post -H "X-Tenant: $SLUG" --data "{\"showtimeId\":\"$SHOW\",\"seatIds\":[\"$(seat 2)\"]}" "$BOOK/api/v1/booking/holds")
printf '\x89PNG\r\n\x1a\n' > "$TMP/poster.png"
media=$(curl -fsS -H "Authorization: Bearer $OWNER_B" -F "file=@$TMP/poster.png;type=image/png" "$CORE/api/v1/core/admin/media" | jq -r .id)
staff=$(curl -fsS -H "Authorization: Bearer $OWNER_B" "$CORE/api/v1/core/admin/staff" | jq -r --arg e "$(jq -r '.cashiers[0].email' "$S")" '.[] | select(.email == $e) | .id')

jq -n --slurpfile s "$S" --arg holdId "$(jq -r .holdId <<< "$h3")" --arg orderId "$(jq -r .id <<< "$order")" \
  --arg qr "$(jq -r .qr <<< "$order")" --arg orderCode "$(jq -r .code <<< "$order")" --arg mediaId "$media" --arg staffId "$staff" '
  $s[0] as $b
  | {tenantId: $b.tenantId, slug: $b.slug, cinemaId: $b.cinemaId, roomId: $b.roomId, movieId: $b.movieId,
     showtimeId: $b.showtimeId, seatId: $b.seats[3].id, date: $b.date,
     holdId: $holdId, orderId: $orderId, qr: $qr, orderCode: $orderCode, mediaId: $mediaId, staffId: $staffId}
  | .identifiers = ([.tenantId, .slug, .cinemaId, .roomId, .movieId, .showtimeId, .holdId, .orderId, .orderCode, .mediaId, .staffId]
                    + [$b.seats[].id] + [$name])' --arg name "Rạp B-$run" > "$TMP/b.json"

# Danh sách endpoint lấy từ chính ứng dụng đang chạy.
kubectl -n cinema port-forward svc/core-api 18091:8080 >/dev/null 2>&1 & PFS+=($!)
kubectl -n cinema port-forward svc/booking-service 18092:8080 >/dev/null 2>&1 & PFS+=($!)
sleep 3
# /actuator/mappings cần đăng nhập (chỉ health/prometheus mở) ⇒ dùng token chủ rạp A.
for port in 18091 18092; do
  curl -fsS -H "Authorization: Bearer $(jq -r .ownerToken "$TMP/a.json")" "localhost:$port/actuator/mappings" | jq -r '
    [.contexts[].mappings.dispatcherServlets[][] | .details.requestMappingConditions? // empty
      | .methods[] as $m | .patterns[] | select(startswith("/api/v1/")) | [$m, .]]
    | .[] | @tsv'
done | grep -v -E $'\t/api/v1/core/auth/|\t/api/v1/booking/payments/webhook' | sort -u > "$TMP/endpoints.tsv"
echo "số endpoint sau lọc: $(wc -l < "$TMP/endpoints.tsv" | tr -d ' ')"
[ -s "$TMP/endpoints.tsv" ] || { echo "E8 FAIL: không lấy được danh sách endpoint"; exit 1; }

checksum() { sed "s/__B__/$(jq -r .tenantId "$TMP/b.json")/g" "$EXP/e8/checksum.sql" | psql_cinema; }
checksum > "$TMP/before.txt"
BASE_URL="$CORE" A_CINEMA_ID=$(jq -r .cinemaId "$TMP/a.json") \
  "$EXP/e8/scan.sh" "$TMP/endpoints.tsv" "$TMP/b.json" "$(jq -r .ownerToken "$TMP/a.json")" "$RAW/E8-$TS.tsv" || reasons+=("quét có lỗi (xem $RAW/E8-$TS.tsv)")
checksum > "$TMP/after.txt"
if diff "$TMP/before.txt" "$TMP/after.txt" > "$TMP/diff.txt"; then
  echo "checksum dữ liệu rạp B: không đổi ($(wc -l < "$TMP/before.txt" | tr -d ' ') bảng)"
else
  cat "$TMP/diff.txt"; reasons+=("dữ liệu rạp B bị thay đổi")
fi

if [ ${#reasons[@]} -eq 0 ]; then echo "E8 PASS"; else echo "E8 FAIL: ${reasons[*]}"; exit 1; fi
