#!/usr/bin/env bash
# seed.sh --room big|small [--cashiers N] [--showtimes N] [--name "<tên rạp>"]
# Dựng rạp mới → cụm → phòng → giá → phim → suất ngày mai 19:30 (giờ VN) → mở bán → N thu ngân.
# stdout: JSON {slug, tenantId, ownerEmail, password, ownerToken, cinemaId, roomId, movieId, showtimeId, showtimes[], date, seats[], cashiers[]}.
# --showtimes N: thêm suất cùng phòng ở các ngày kế tiếp (tải đều rải trên nhiều suất để ghế không cạn).
set -euo pipefail
source "$(dirname "$0")/env.sh"
room=small; cashiers=0; nshow=1; run="$(date +%s)$RANDOM"; name="Rạp thí nghiệm $run"
while [ $# -gt 0 ]; do
  case $1 in
    --room) room=$2; shift 2 ;;
    --cashiers) cashiers=$2; shift 2 ;;
    --showtimes) nshow=$2; shift 2 ;;
    --name) name=$2; shift 2 ;;
    *) echo "tham số lạ: $1" >&2; exit 2 ;;
  esac
done
slug="exp-$run"; pw="pw-$(openssl rand -hex 6)"; owner="owner-$slug@exp.local"

# req METHOD URL [BODY] [HEADER...] → body ra stdout; mã HTTP khác mong đợi (biến EXPECT) thì dừng.
req() {
  local method=$1 url=$2 body=${3:-}; shift 3 2>/dev/null || shift $#
  local args=(-s -w '\n%{http_code}' -X "$method" "$url" -H 'Content-Type: application/json')
  for h in "$@"; do args+=(-H "$h"); done
  [ -n "$body" ] && args+=(--data "$body")
  local out code; out=$(curl "${args[@]}"); code=${out##*$'\n'}; out=${out%$'\n'*}
  if [ "$code" != "${EXPECT:-200}" ]; then echo "seed lỗi: $method $url → $code $out" >&2; exit 1; fi
  printf '%s' "$out"
}

admin=$(EXPECT=200 req POST "$CORE/api/v1/core/auth/login" "$(jq -nc --arg e "$PLATFORM_ADMIN_EMAIL" --arg p "$PLATFORM_ADMIN_PASSWORD" '{email:$e,password:$p}')" | jq -r .accessToken)
tenant=$(EXPECT=201 req POST "$CORE/api/v1/core/platform/tenants" \
  "$(jq -nc --arg n "$name" --arg s "$slug" --arg o "$owner" --arg p "$pw" '{name:$n,slug:$s,ownerEmail:$o,ownerName:"Chủ rạp",ownerPassword:$p,brandColor:"#1E6FD9"}')" \
  "Authorization: Bearer $admin" | jq -r .id)
token=$(EXPECT=200 req POST "$CORE/api/v1/core/auth/login" "$(jq -nc --arg e "$owner" --arg p "$pw" '{email:$e,password:$p}')" | jq -r .accessToken)
AUTH="Authorization: Bearer $token"
cinema=$(EXPECT=201 req POST "$CORE/api/v1/core/admin/cinemas" "$(jq -nc --arg n "$name" '{name:("Cụm " + $n),address:"1 Lê Lợi"}')" "$AUTH" | jq -r .id)

if [ "$room" = big ]; then rows=12; cols=18; else rows=5; cols=20; fi
# Phòng lớn: hàng E–H (4–7), cột 4–13 là VIP; còn lại NORMAL.
layout=$(jq -nc --argjson R "$rows" --argjson C "$cols" --arg big "$room" '
  [range(0; $R) | [65 + .] | implode] as $labels
  | {rows: $R, cols: $C, rowLabels: $labels,
     seats: [range(0; $R) as $r | range(0; $C) as $c
       | {row: $r, col: $c, span: 1, broken: false, label: ($labels[$r] + (($c + 1) | tostring)),
          type: (if $big == "big" and $r >= 4 and $r <= 7 and $c >= 4 and $c <= 13 then "VIP" else "NORMAL" end)}]}')
roomId=$(EXPECT=201 req POST "$CORE/api/v1/core/admin/cinemas/$cinema/rooms" "$(jq -nc --argjson l "$layout" '{name:"Phòng 1",layout:$l}')" "$AUTH" | jq -r .id)
EXPECT=200 req PUT "$CORE/api/v1/core/admin/cinemas/$cinema/prices" '{"NORMAL":75000,"VIP":95000,"COUPLE":180000}' "$AUTH" >/dev/null
movie=$(EXPECT=201 req POST "$CORE/api/v1/core/admin/movies" '{"title":"Hành Tinh Cuối Cùng","durationMinutes":120,"ageRating":"T13","status":"NOW_SHOWING"}' "$AUTH" | jq -r .id)
date=$(TZ=Asia/Ho_Chi_Minh date -v+1d +%Y-%m-%d 2>/dev/null || TZ=Asia/Ho_Chi_Minh date -d tomorrow +%Y-%m-%d)
show=$(EXPECT=201 req POST "$CORE/api/v1/core/admin/showtimes" \
  "$(jq -nc --arg r "$roomId" --arg m "$movie" --arg d "$date" '{roomId:$r,movieId:$m,startsAt:($d + "T19:30:00+07:00"),format:"2D",language:"SUB"}')" "$AUTH" | jq -r .id)
ids="$show"
# Không dùng seq: seq của macOS đếm lùi khi đầu > cuối (seq 2 1 → "2 1").
for ((i = 2; i <= nshow; i++)); do
  d=$(TZ=Asia/Ho_Chi_Minh date -v+${i}d +%Y-%m-%d 2>/dev/null || TZ=Asia/Ho_Chi_Minh date -d "+$i day" +%Y-%m-%d)
  id=$(EXPECT=201 req POST "$CORE/api/v1/core/admin/showtimes" \
    "$(jq -nc --arg r "$roomId" --arg m "$movie" --arg d "$d" '{roomId:$r,movieId:$m,startsAt:($d + "T19:30:00+07:00"),format:"2D",language:"SUB"}')" "$AUTH" | jq -r .id)
  ids="$ids,$id"
done
showtimes=$(jq -Rc 'split(",")' <<< "$ids")
opened=$(EXPECT=200 req POST "$CORE/api/v1/core/admin/showtimes/open" "$(jq -nc --argjson s "$showtimes" '{ids:$s}')" "$AUTH" | jq -r 'all(.[]; .ok)')
[ "$opened" = true ] || { echo "seed lỗi: mở bán không thành công" >&2; exit 1; }
seats=$(EXPECT=200 req GET "$BOOK/api/v1/booking/showtimes/$show/seats" "" "X-Tenant: $slug" \
  | jq -c '[.seats[] | {id: .seatId, label, row, col, type: (.type)}]')

cash='[]'
for ((i = 1; i <= cashiers; i++)); do
  email="cashier-$i-$slug@exp.local"
  EXPECT=201 req POST "$CORE/api/v1/core/admin/staff" \
    "$(jq -nc --arg e "$email" --arg p "$pw" --arg c "$cinema" '{email:$e,name:"Thu ngân",password:$p,roles:["CASHIER"],cinemaIds:[$c]}')" "$AUTH" >/dev/null
  ct=$(EXPECT=200 req POST "$CORE/api/v1/core/auth/login" "$(jq -nc --arg e "$email" --arg p "$pw" '{email:$e,password:$p}')" | jq -r .accessToken)
  cash=$(jq -c --arg e "$email" --arg t "$ct" '. + [{email:$e, token:$t}]' <<< "$cash")
done

jq -n --arg slug "$slug" --arg tenantId "$tenant" --arg ownerEmail "$owner" --arg password "$pw" --arg ownerToken "$token" \
  --arg cinemaId "$cinema" --arg roomId "$roomId" --arg movieId "$movie" --arg showtimeId "$show" --arg date "$date" \
  --argjson seats "$seats" --argjson cashiers "$cash" --argjson showtimes "$showtimes" \
  '{slug:$slug, tenantId:$tenantId, ownerEmail:$ownerEmail, password:$password, ownerToken:$ownerToken, cinemaId:$cinemaId,
    roomId:$roomId, movieId:$movieId, showtimeId:$showtimeId, showtimes:$showtimes, date:$date, seats:$seats, cashiers:$cashiers}'
