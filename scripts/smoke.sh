#!/usr/bin/env bash
# Chạy trọn luồng demo trên hệ thống Compose: rạp → suất → khách + quầy tranh ghế → trả tiền → soát vé.
set -uo pipefail

CORE=${CORE:-http://localhost:18081}
BOOK=${BOOK:-http://localhost:18082}
PAY=${PAY:-http://localhost:18084}
METRICS=${METRICS:-$BOOK/actuator/prometheus}
ADMIN_EMAIL=${ADMIN_EMAIL:-admin@cinema.local}
ADMIN_PASSWORD=${ADMIN_PASSWORD:-admin12345}
RUN=$(date +%s)
SLUG="may-xanh-$RUN"
# Ngẫu nhiên: rạp thử trên trang thật không được mang mật khẩu ai cũng biết.
PW=${PW:-$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')}
# Không viết được dạng ${VAR:-…} vì dấu } của {slug}.
[ -n "${RETURN_URL_TEMPLATE:-}" ] || RETURN_URL_TEMPLATE='http://{slug}.localhost:4200/'
RETURN_URL=${RETURN_URL_TEMPLATE//\{slug\}/$SLUG}
UNLOCKED=
STEP="khởi động"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

fail() {
  echo "FAIL ở bước: $STEP — $*" >&2
  [ -z "$UNLOCKED" ] || echo "Rạp thử $SLUG CHƯA bị khóa: khóa tay ở trang quản trị nền tảng." >&2
  exit 1
}
step() { STEP="$1"; echo "== $1"; }

# call METHOD URL [BODY] [HEADER...] → in body, lưu mã HTTP vào file tạm (đọc bằng expect)
call() {
  local method=$1 url=$2 body=${3:-}; shift 3 2>/dev/null || shift $#
  local args=(-s -o "$TMP/body" -w '%{http_code}' -X "$method" "$url" -H 'Content-Type: application/json')
  for h in "$@"; do args+=(-H "$h"); done
  [ -n "$body" ] && args+=(--data "$body")
  curl "${args[@]}" > "$TMP/code" || { echo 000 > "$TMP/code"; fail "không gọi được $url"; }
  cat "$TMP/body"
}
expect() { local code; code=$(cat "$TMP/code"); [ "$code" = "$1" ] || fail "mong đợi HTTP $1, nhận $code: $(cat "$TMP/body")"; }

step "1. Chủ nền tảng tạo rạp $SLUG"
ADMIN=$(call POST "$CORE/api/v1/core/auth/login" "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$ADMIN_PASSWORD\"}" | jq -r .accessToken); expect 200
TENANT=$(call POST "$CORE/api/v1/core/platform/tenants" "{\"name\":\"Rạp Mây Xanh\",\"slug\":\"$SLUG\",\"ownerEmail\":\"owner-$RUN@mayxanh.vn\",\"ownerName\":\"Chủ rạp\",\"ownerPassword\":\"$PW\",\"brandColor\":\"#1E6FD9\"}" "Authorization: Bearer $ADMIN" | jq -r .id); expect 201
[ "${LOCK_AFTER:-}" != 1 ] || UNLOCKED=1

step "2. Chủ rạp dựng cụm, phòng, giá, phim, suất và mở bán"
OWNER=$(call POST "$CORE/api/v1/core/auth/login" "{\"email\":\"owner-$RUN@mayxanh.vn\",\"password\":\"$PW\"}" | jq -r .accessToken); expect 200
AUTH="Authorization: Bearer $OWNER"
CINEMA=$(call POST "$CORE/api/v1/core/admin/cinemas" '{"name":"Mây Xanh Quận 1","address":"1 Lê Lợi"}' "$AUTH" | jq -r .id); expect 201
LAYOUT='{"rows":2,"cols":6,"rowLabels":["A","B"],"seats":[
 {"row":0,"col":0,"span":1,"type":"NORMAL","label":"A1","broken":false},{"row":0,"col":1,"span":1,"type":"NORMAL","label":"A2","broken":false},
 {"row":0,"col":2,"span":1,"type":"VIP","label":"A3","broken":false},{"row":0,"col":3,"span":1,"type":"VIP","label":"A4","broken":false},
 {"row":0,"col":4,"span":1,"type":"NORMAL","label":"A5","broken":false},{"row":0,"col":5,"span":1,"type":"NORMAL","label":"A6","broken":false},
 {"row":1,"col":0,"span":2,"type":"COUPLE","label":"B1","broken":false},{"row":1,"col":2,"span":2,"type":"COUPLE","label":"B2","broken":false},
 {"row":1,"col":4,"span":2,"type":"COUPLE","label":"B3","broken":false}]}'
ROOM=$(call POST "$CORE/api/v1/core/admin/cinemas/$CINEMA/rooms" "{\"name\":\"Phòng 1\",\"layout\":$LAYOUT}" "$AUTH" | jq -r .id); expect 201
call PUT "$CORE/api/v1/core/admin/cinemas/$CINEMA/prices" '{"NORMAL":75000,"VIP":95000,"COUPLE":180000}' "$AUTH" >/dev/null; expect 200
MOVIE=$(call POST "$CORE/api/v1/core/admin/movies" '{"title":"Hành Tinh Cuối Cùng","durationMinutes":120,"ageRating":"T13","status":"NOW_SHOWING"}' "$AUTH" | jq -r .id); expect 201
TOMORROW=$(TZ=Asia/Ho_Chi_Minh date -v+1d +%Y-%m-%d 2>/dev/null || TZ=Asia/Ho_Chi_Minh date -d tomorrow +%Y-%m-%d)
SHOW=$(call POST "$CORE/api/v1/core/admin/showtimes" "{\"roomId\":\"$ROOM\",\"movieId\":\"$MOVIE\",\"startsAt\":\"${TOMORROW}T19:30:00+07:00\",\"format\":\"2D\",\"language\":\"SUB\"}" "$AUTH" | jq -r .id); expect 201
OPENED=$(call POST "$CORE/api/v1/core/admin/showtimes/open" "{\"ids\":[\"$SHOW\"]}" "$AUTH" | jq -r '.[0].ok'); expect 200
[ "$OPENED" = "true" ] || fail "mở bán không thành công: $(cat "$TMP/body")"

step "3. Khách xem sơ đồ ghế, giữ A1 + A2; khách khác giành A1 bị từ chối"
SEATS=$(call GET "$BOOK/api/v1/booking/showtimes/$SHOW/seats" "" "X-Tenant: $SLUG"); expect 200
seat() { echo "$SEATS" | jq -r ".seats[] | select(.label==\"$1\") | .seatId"; }
A1=$(seat A1); A2=$(seat A2); A3=$(seat A3)
HOLD=$(call POST "$BOOK/api/v1/booking/holds" "{\"showtimeId\":\"$SHOW\",\"seatIds\":[\"$A1\",\"$A2\"]}" "X-Tenant: $SLUG"); expect 201
HOLD_ID=$(echo "$HOLD" | jq -r .holdId); HOLD_TOKEN=$(echo "$HOLD" | jq -r .holdToken)
CONFLICT=$(call POST "$BOOK/api/v1/booking/holds" "{\"showtimeId\":\"$SHOW\",\"seatIds\":[\"$A1\"]}" "X-Tenant: $SLUG" | jq -r .code); expect 409
[ "$CONFLICT" = "SEAT_UNAVAILABLE" ] || fail "mong đợi SEAT_UNAVAILABLE, nhận $CONFLICT"

step "4. Khách tạo đơn, thanh toán giả lập, chờ đơn PAID"
ORDER=$(call POST "$BOOK/api/v1/booking/orders" "{\"holdId\":\"$HOLD_ID\",\"customerName\":\"Nguyễn Văn A\",\"phone\":\"0901234567\",\"email\":\"a@example.com\",\"returnUrl\":\"$RETURN_URL\"}" "X-Tenant: $SLUG" "X-Hold-Token: $HOLD_TOKEN"); expect 201
ORDER_ID=$(echo "$ORDER" | jq -r .id); PAYMENT=$(echo "$ORDER" | jq -r .paymentId)
call POST "$PAY/api/payments/$PAYMENT/simulate?result=success" "" >/dev/null; expect 200
STATUS=""; QR=""
for i in $(seq 1 20); do
  O=$(call GET "$BOOK/api/v1/booking/orders/$ORDER_ID" "" "X-Tenant: $SLUG" "X-Hold-Token: $HOLD_TOKEN")
  STATUS=$(echo "$O" | jq -r .status); QR=$(echo "$O" | jq -r .qr)
  [ "$STATUS" = "PAID" ] && break; sleep 0.5
done
[ "$STATUS" = "PAID" ] || fail "đơn không chuyển PAID sau 10 giây (đang $STATUS)"
[ -n "$QR" ] && [ "$QR" != "null" ] || fail "đơn PAID nhưng không có QR"

step "5. Thu ngân bán A3 tại quầy bằng tiền mặt"
call POST "$CORE/api/v1/core/admin/staff" "{\"email\":\"cashier-$RUN@mayxanh.vn\",\"name\":\"Thu ngân\",\"password\":\"$PW\",\"roles\":[\"CASHIER\"],\"cinemaIds\":[\"$CINEMA\"]}" "$AUTH" >/dev/null; expect 201
CASHIER=$(call POST "$CORE/api/v1/core/auth/login" "{\"email\":\"cashier-$RUN@mayxanh.vn\",\"password\":\"$PW\"}" | jq -r .accessToken); expect 200
CHOLD=$(call POST "$BOOK/api/v1/booking/holds" "{\"showtimeId\":\"$SHOW\",\"seatIds\":[\"$A3\"]}" "Authorization: Bearer $CASHIER" | jq -r .holdId); expect 201
CSTATUS=$(call POST "$BOOK/api/v1/booking/counter/orders" "{\"holdId\":\"$CHOLD\",\"paymentMethod\":\"CASH\"}" "Authorization: Bearer $CASHIER" | jq -r .status); expect 201
[ "$CSTATUS" = "PAID" ] || fail "đơn quầy không PAID ($CSTATUS)"

step "6. Nhân viên soát vé quét QR đơn online: VALID rồi ALREADY_USED"
call POST "$CORE/api/v1/core/admin/staff" "{\"email\":\"checker-$RUN@mayxanh.vn\",\"name\":\"Soát vé\",\"password\":\"$PW\",\"roles\":[\"TICKET_CHECKER\"],\"cinemaIds\":[\"$CINEMA\"]}" "$AUTH" >/dev/null; expect 201
CHECKER=$(call POST "$CORE/api/v1/core/auth/login" "{\"email\":\"checker-$RUN@mayxanh.vn\",\"password\":\"$PW\"}" | jq -r .accessToken); expect 200
R1=$(call POST "$BOOK/api/v1/booking/checkin" "{\"qr\":\"$QR\"}" "Authorization: Bearer $CHECKER" | jq -r .result); expect 200
R2=$(call POST "$BOOK/api/v1/booking/checkin" "{\"qr\":\"$QR\"}" "Authorization: Bearer $CHECKER" | jq -r .result); expect 200
[ "$R1" = "VALID" ] && [ "$R2" = "ALREADY_USED" ] || fail "soát vé ra $R1 / $R2"

step "7. Báo cáo hôm nay: 2 vé online, 1 vé quầy"
TODAY=$(TZ=Asia/Ho_Chi_Minh date +%Y-%m-%d)
SUM=$(call GET "$BOOK/api/v1/booking/admin/reports/summary?cinemaId=$CINEMA&date=$TODAY" "" "$AUTH"); expect 200
[ "$(echo "$SUM" | jq .ticketsOnline)" = "2" ] && [ "$(echo "$SUM" | jq .ticketsCounter)" = "1" ] || fail "báo cáo sai: $SUM"

step "8. Chỉ số bất biến: không ghế nào bán trùng"
PROM=$(curl -s "$METRICS")
grep -q '^booking_double_sold_seats 0.0' <<< "$PROM" || fail "booking_double_sold_seats khác 0 hoặc chưa có"

echo "SHOW=$SHOW SLUG=$SLUG"
echo "PASS"

if [ "${LOCK_AFTER:-}" = 1 ]; then
  step "khóa rạp thử $SLUG"
  call PATCH "$CORE/api/v1/core/platform/tenants/$TENANT" '{"status":"LOCKED"}' "Authorization: Bearer $ADMIN" >/dev/null; expect 200
  [ "$(jq -r .status "$TMP/body")" = LOCKED ] || fail "rạp chưa ở trạng thái LOCKED: $(cat "$TMP/body")"
  echo "Đã khóa rạp thử $SLUG"
fi
