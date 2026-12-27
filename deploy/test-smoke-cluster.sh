#!/usr/bin/env bash
# Test smoke-cluster.sh (smoke.sh, kubectl, curl giả) và ba biến RETURN_URL_TEMPLATE, PW, LOCK_AFTER của smoke.sh (curl giả). Không cần cụm.
set -u
D=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
fail=0
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }

B="$TMP/be"; mkdir -p "$B/deploy/values/gcp" "$B/scripts" "$TMP/cinema-infra/secrets" "$TMP/bin"
cp "$D"/smoke-k3d.sh "$D"/smoke-cluster.sh "$B/deploy/" 2>/dev/null
for e in k3d gcp; do
  printf 'core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_EMAIL=%s@thu.vn\ncore-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD=mat-khau-%s=x\n' "$e" "$e" > "$TMP/cinema-infra/secrets/$e.env"
done
domain() { printf 'ingress:\n  hosts: [admin.%s, "*.%s"]\n' "$1" "$1" > "$B/deploy/values/gcp/core-api.yaml"; }
cat > "$B/scripts/smoke.sh" <<'STUB'
#!/bin/sh
for v in CORE BOOK PAY ADMIN_EMAIL ADMIN_PASSWORD RETURN_URL_TEMPLATE LOCK_AFTER PW METRICS; do
  eval "echo \"$v=\${$v:-}\""
done > "$SMOKE_LOG"
exit ${FAKE_SMOKE_RC:-0}
STUB
# kubectl giả: smoke-cluster.sh không còn được gọi tới.
printf '#!/bin/sh\necho "$@" >> "$KUBECTL_LOG"\nexit 1\n' > "$TMP/bin/kubectl"
printf '#!/bin/sh\nexit 0\n' > "$TMP/bin/curl"
chmod +x "$B/scripts/smoke.sh" "$TMP/bin/"*
export SMOKE_LOG="$TMP/smoke.env" KUBECTL_LOG="$TMP/kubectl.log"
run() {
  rm -f "$SMOKE_LOG" "$KUBECTL_LOG"
  env -u RETURN_URL_TEMPLATE -u LOCK_AFTER -u PW -u METRICS PATH="$TMP/bin:$PATH" "$@" > "$TMP/out" 2>&1; rc=$?
}
got() { grep -qxF -- "$1" "$SMOKE_LOG" 2>/dev/null; }

domain example.vn
run bash "$B/deploy/smoke-cluster.sh" gcp
check "gcp: chạy xong" '[ $rc = 0 ]'
check "gcp: CORE, BOOK = https://admin.<miền>; PAY = https://pay.<miền>" 'got CORE=https://admin.example.vn && got BOOK=https://admin.example.vn && got PAY=https://pay.example.vn'
check "gcp: RETURN_URL_TEMPLATE = https://{slug}.<miền>/" 'got "RETURN_URL_TEMPLATE=https://{slug}.example.vn/"'
check "gcp: LOCK_AFTER=1" 'got LOCK_AFTER=1'
check "gcp: tài khoản lấy từ gcp.env" 'got ADMIN_EMAIL=gcp@thu.vn && got ADMIN_PASSWORD=mat-khau-gcp=x'
check "gcp: không mở đường nối, không đặt METRICS" 'got METRICS= && [ ! -e "$KUBECTL_LOG" ]'
check "gcp: không in mật khẩu" '[ $rc = 0 ] && ! grep -q mat-khau "$TMP/out"'
run env PW=pw123456 bash "$B/deploy/smoke-cluster.sh" gcp
check "gcp: PW sót trong shell không được mang lên trang thật" '[ $rc = 0 ] && got PW='
run env PW=pw123456 bash "$B/deploy/smoke-cluster.sh" k3d
check "k3d: PW đặt sẵn vẫn giữ" 'got PW=pw123456'
run env FAKE_SMOKE_RC=7 bash "$B/deploy/smoke-cluster.sh" gcp
check "smoke.sh đỏ ⇒ giữ nguyên mã thoát" '[ $rc = 7 ]'
domain DOMAIN
run bash "$B/deploy/smoke-cluster.sh" gcp
check "gcp còn DOMAIN ⇒ dừng, có câu báo, không gọi gì" '[ $rc != 0 ] && grep -q "set-domain.sh" "$TMP/out" && [ ! -e "$SMOKE_LOG" ]'
for s in "smoke-cluster.sh k3d" smoke-k3d.sh; do
  run bash "$B/deploy/"$s
  check "$s: http qua ingress k3d, tài khoản k3d.env, không khóa rạp" '[ $rc = 0 ] && got CORE=http://admin.cinema.localhost:8088 && got BOOK=http://admin.cinema.localhost:8088 && got PAY=http://pay.cinema.localhost:8088 && got ADMIN_EMAIL=k3d@thu.vn && got ADMIN_PASSWORD=mat-khau-k3d=x && got RETURN_URL_TEMPLATE= && got LOCK_AFTER='
done
run bash "$B/deploy/smoke-cluster.sh" prod
check "môi trường lạ ⇒ thoát 2, không gọi gì" '[ $rc = 2 ] && [ ! -e "$SMOKE_LOG" ]'
for empty in EMAIL PASSWORD; do
  printf 'core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_EMAIL=a@b\ncore-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD=x\n' \
    | sed "s/\(_ADMIN_$empty\)=.*/\1=/" > "$TMP/cinema-infra/secrets/k3d.env"
  run bash "$B/deploy/smoke-cluster.sh" k3d
  check "$empty có khóa mà rỗng ⇒ dừng, không rơi về tài khoản mẫu" '[ $rc != 0 ] && grep -q "k3d.env" "$TMP/out" && [ ! -e "$SMOKE_LOG" ]'
done
: > "$TMP/cinema-infra/secrets/k3d.env"
run bash "$B/deploy/smoke-cluster.sh" k3d
check "thiếu tài khoản trong file bí mật ⇒ dừng, không chạy smoke.sh bằng mật khẩu mẫu" '[ $rc != 0 ] && grep -q "k3d.env" "$TMP/out" && [ ! -e "$SMOKE_LOG" ]'

# ---- smoke.sh thật, curl giả đi trọn luồng.
mkdir -p "$TMP/api"
cat > "$TMP/api/curl" <<'STUB'
#!/bin/bash
echo "$@" >> "$API_LOG.args"
out= method=GET url= body= auth= bearer=
while [ $# -gt 0 ]; do
  case $1 in
    -o) out=$2; shift ;;
    -X) method=$2; shift ;;
    --data) if [ "$2" = @- ]; then body=$(cat); else body=$2; fi; shift ;;
    -H) case $2 in Authorization:*) auth=1 bearer=${2#*Bearer } ;; esac; shift ;;
    --max-time) shift ;;
    -w) shift ;;
    http*) url=$1 ;;
  esac
  shift
done
echo "$method $url $body" >> "$API_LOG"
# Ctrl-C, TERM, đóng cửa sổ: bắn vào cả nhóm tiến trình của smoke.sh đúng lúc gọi địa chỉ này.
if [ -n "${FAKE_SIGNAL:-}" ] && [[ "$method $url" == ${FAKE_SIGNAL_AT} ]]; then kill -$FAKE_SIGNAL 0; exec /bin/sleep 2; fi
code=200 reply='{}'
case "$method $url" in
  *auth/login) reply='{"accessToken":"t"}'; [[ $body == *'"email":"admin@'* ]] && reply='{"accessToken":"nen-tang"}' ;;
  "GET "*platform/overview)
    echo "BEARER $bearer" >> "$API_LOG.bearer"
    n=$(grep -c '^GET .*platform/overview' "$API_LOG")
    if [ $n -le ${FAKE_NULLS:-0} ]; then reply='{"stuck":null}'
    else
      stuck='{"refunds":0,"pendingOrders":0,"doubleSold":0,"missingTickets":0}'
      reply="{\"stuck\":${FAKE_STUCK:-$stuck}}"; fi ;;
  "POST "*platform/tenants)
    code=${FAKE_CREATE_CODE:-201} reply='{"id":"rap-1"}'; [ $code = 201 ] || reply='<html>Bad gateway</html>' ;;
  "PATCH "*platform/tenants/rap-1) code=${FAKE_LOCK_CODE:-200} reply="{\"status\":\"${FAKE_LOCK_STATUS:-LOCKED}\"}" ;;
  *showtimes/open) reply='[{"ok":true}]' ;;
  */seats) reply='{"seats":[{"label":"A1","seatId":"s1"},{"label":"A2","seatId":"s2"},{"label":"A3","seatId":"s3"}]}' ;;
  "POST "*booking/holds)
    if [ -z "$auth" ] && [[ $body == *'["s1"]'* ]]; then code=409 reply='{"code":"SEAT_UNAVAILABLE"}'
    else code=201 reply='{"holdId":"h","holdToken":"k"}'; fi ;;
  "POST "*counter/orders) code=201 reply='{"status":"PAID"}' ;;
  "POST "*booking/orders) code=${FAKE_ORDER_CODE:-201} reply='{"id":"o","paymentId":"p"}' ;;
  "GET "*booking/orders/o)
    if [ -n "${FAKE_BLIP:-}" ] && [ ! -e "$API_LOG.blip" ]; then : > "$API_LOG.blip"; exit 7; fi
    reply="{\"status\":\"${FAKE_ORDER_STATUS:-PAID}\",\"qr\":\"q\"}" ;;
  *booking/checkin) if [ -e "$API_LOG.in" ]; then reply='{"result":"ALREADY_USED"}'; else : > "$API_LOG.in"; reply='{"result":"VALID"}'; fi ;;
  *reports/summary*) reply='{"ticketsOnline":2,"ticketsCounter":1}' ;;
  "PUT "*/prices|*simulate*) ;;
  "POST "*) code=201 reply='{"id":"x"}' ;;
esac
# Không có -o (lời khóa rạp): thân rồi mã cùng ra stdout.
if [ -n "$out" ]; then echo "$reply" > "$out"; printf '%s' "$code"; else printf '%s\n%s' "$reply" "$code"; fi
STUB
printf '#!/bin/sh\necho "SLEEP $1" >> "$API_LOG"\n' > "$TMP/api/sleep"
chmod +x "$TMP/api/curl" "$TMP/api/sleep"
# Phiên riêng để tín hiệu gửi "cả nhóm" không chạm test; trả INT về mặc định để bash bẫy được.
cat > "$TMP/session.py" <<'PY'
import os, signal, subprocess, sys
for s in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
    signal.signal(s, signal.SIG_DFL)
rc = subprocess.call(sys.argv[1:], start_new_session=True)
sys.exit(rc if rc >= 0 else 128 - rc)
PY
export API_LOG="$TMP/api.log"
smoke() {
  rm -f "$API_LOG" "$API_LOG".*
  env -u RETURN_URL_TEMPLATE -u LOCK_AFTER -u PW -u INVARIANT_WAIT PATH="$TMP/api:$PATH" "$@" \
    python3 "$TMP/session.py" bash "$D/../scripts/smoke.sh" > "$TMP/out" 2>&1 < /dev/null; rc=$?
}
slug() { sed -n 's/.*"slug":"\([^"]*\)".*/\1/p' "$API_LOG"; }
pw() { sed -n 's/.*"ownerPassword":"\([^"]*\)".*/\1/p' "$API_LOG"; }

smoke
check "mặc định: PASS" '[ $rc = 0 ] && grep -qx PASS "$TMP/out"'
check "mặc định: returnUrl về http://<rạp>.localhost:4200/" 'grep -qF "\"returnUrl\":\"http://$(slug).localhost:4200/\"" "$API_LOG"'
check "mặc định: không khóa rạp" '[ $rc = 0 ] && ! grep -q "^PATCH" "$API_LOG"'
P1=$(pw)
check "mật khẩu rạp thử: sinh ngẫu nhiên, 16–72 ký tự chữ số" '[[ $P1 =~ ^[A-Za-z0-9]{16,72}$ ]]'
check "mật khẩu rạp thử dùng cho cả chủ rạp, thu ngân, soát vé" '[ "$(grep -cF "\"password\":\"$P1\"" "$API_LOG")" = 5 ]'
check "mật khẩu rạp thử không bị in ra" '[ -n "$P1" ] && ! grep -qF -- "$P1" "$TMP/out"'
smoke
check "mỗi lượt một mật khẩu khác" '[ -n "$(pw)" ] && [ "$(pw)" != "$P1" ]'
smoke PW=mat-khau-dat-san
check "PW đặt sẵn thì dùng" '[ "$(pw)" = mat-khau-dat-san ]'
smoke RETURN_URL_TEMPLATE='https://{slug}.example.vn/'
check "RETURN_URL_TEMPLATE đặt sẵn: {slug} thành tên rạp" 'grep -qF "\"returnUrl\":\"https://$(slug).example.vn/\"" "$API_LOG"'
smoke LOCK_AFTER=1
check "LOCK_AFTER=1: khóa đúng rạp vừa tạo, là lời gọi cuối" '[ $rc = 0 ] && [ "$(tail -1 "$API_LOG")" = "PATCH http://localhost:18081/api/v1/core/platform/tenants/rap-1 {\"status\":\"LOCKED\"}" ]'
check "LOCK_AFTER=1: in PASS và báo đã khóa" 'grep -qx PASS "$TMP/out" && grep -q "Đã khóa rạp thử" "$TMP/out"'
for bad in FAKE_LOCK_CODE=500 FAKE_LOCK_CODE=302 FAKE_LOCK_STATUS=ACTIVE; do
  smoke LOCK_AFTER=1 $bad
  check "khóa hỏng ($bad) ⇒ thoát khác 0, báo rạp chưa khóa" '[ $rc != 0 ] && grep -q "FAIL ở bước: khóa rạp" "$TMP/out" && grep -q "$(slug) CHƯA bị khóa" "$TMP/out"'
done
patches() { grep -c '^PATCH' "$API_LOG"; }
unlocked() { grep -q "$(slug) CHƯA bị khóa" "$TMP/out"; }
smoke LOCK_AFTER=1
check "khóa xong ⇒ đúng một lời khóa, không báo CHƯA bị khóa" '[ $rc = 0 ] && [ "$(patches)" = 1 ] && ! grep -q "CHƯA bị khóa" "$TMP/out"'
check "lời khóa có hạn chờ" 'grep -- "-X PATCH" "$API_LOG.args" | grep -q -- "--max-time"'
smoke LOCK_AFTER=1 FAKE_ORDER_CODE=500
check "đỏ giữa chừng ⇒ vẫn khóa rạp, mã thoát 1" '[ $rc = 1 ] && [ "$(patches)" = 1 ] && ! grep -q "CHƯA bị khóa" "$TMP/out"'
smoke LOCK_AFTER=1 FAKE_ORDER_CODE=500 FAKE_LOCK_CODE=500
check "đỏ giữa chừng mà khóa hỏng ⇒ thử một lần, báo CHƯA bị khóa, mã thoát 1" '[ $rc = 1 ] && [ "$(patches)" = 1 ] && unlocked'
smoke FAKE_ORDER_CODE=500
check "không LOCK_AFTER mà đỏ ⇒ không khóa, không báo" '[ $rc = 1 ] && [ "$(patches)" = 0 ] && ! grep -q "CHƯA bị khóa" "$TMP/out"'
smoke LOCK_AFTER=1 FAKE_CREATE_CODE=502
check "mất phản hồi khi tạo rạp ⇒ báo CHƯA bị khóa kèm tên rạp" '[ $rc = 1 ] && [ "$(patches)" = 0 ] && unlocked'
for pair in INT:130 TERM:143 HUP:129; do
  sig=${pair%:*} want=${pair#*:}
  smoke LOCK_AFTER=1 FAKE_SIGNAL=$sig FAKE_SIGNAL_AT="POST */booking/orders"
  check "$sig giữa chừng ⇒ khóa rạp, mã thoát $want" '[ $rc = '$want' ] && [ "$(patches)" = 1 ] && ! grep -q "CHƯA bị khóa" "$TMP/out"'
done
smoke LOCK_AFTER=1 FAKE_SIGNAL=INT FAKE_SIGNAL_AT="POST */booking/orders" FAKE_LOCK_CODE=500
check "Ctrl-C mà khóa hỏng ⇒ báo CHƯA bị khóa, mã thoát 130" '[ $rc = 130 ] && unlocked'
smoke LOCK_AFTER=1 FAKE_SIGNAL=INT FAKE_SIGNAL_AT="POST */platform/tenants"
check "Ctrl-C lúc đang tạo rạp ⇒ báo CHƯA bị khóa" '[ $rc = 130 ] && unlocked'
smoke LOCK_AFTER=1 FAKE_BLIP=1
check "mạng rớt một nhịp lúc chờ PAID ⇒ vẫn PASS, không có câu FAIL hay CHƯA bị khóa" '[ $rc = 0 ] && grep -qx PASS "$TMP/out" && ! grep -q "FAIL\|CHƯA bị khóa" "$TMP/out"'
smoke FAKE_ORDER_STATUS=PENDING_PAYMENT
check "đơn đứng ở PENDING_PAYMENT ⇒ đỏ" '[ $rc = 1 ] && grep -q "không chuyển PAID" "$TMP/out"'

# Bước 8: bất biến đo qua trang tổng quan của chủ nền tảng.
overviews() { grep -c '^GET .*platform/overview' "$API_LOG"; }
smoke
check "chờ 35 giây sau lần bán cuối rồi mới hỏi tổng quan" '[ $rc = 0 ] && [ "$(grep -B1 "platform/overview" "$API_LOG" | head -1)" = "SLEEP 35" ]'
check "hỏi bằng token chủ nền tảng, không đọc prometheus" '[ "$(cat "$API_LOG.bearer")" = "BEARER nen-tang" ] && ! grep -q prometheus "$API_LOG"'
smoke INVARIANT_WAIT=50
check "INVARIANT_WAIT đổi được thời gian chờ" 'grep -qx "SLEEP 50" "$API_LOG"'
smoke FAKE_STUCK='{"doubleSold":3,"missingTickets":0}'
check "doubleSold khác 0 ⇒ đỏ, nói ghế bán trùng" '[ $rc = 1 ] && grep -q -- "— ghế bán trùng" "$TMP/out" && ! grep -qx PASS "$TMP/out"'
smoke FAKE_STUCK='{"doubleSold":0,"missingTickets":2}'
check "missingTickets khác 0 ⇒ đỏ, nói thiếu vé" '[ $rc = 1 ] && grep -q -- "— đơn đã trả tiền mà thiếu vé" "$TMP/out"'
smoke FAKE_STUCK='{"doubleSold":0}'
check "câu trả lời không có missingTickets ⇒ đạt" '[ $rc = 0 ] && [ "$(overviews)" = 1 ]'
smoke FAKE_STUCK='{}'
check "không có doubleSold ⇒ đỏ" '[ $rc = 1 ]'
smoke FAKE_NULLS=2
check "stuck null vài lần rồi có ⇒ đạt" '[ $rc = 0 ] && [ "$(overviews)" = 3 ]'
smoke FAKE_NULLS=99
check "stuck null mãi ⇒ hỏi vài lần rồi đỏ: chưa đo được, khác câu ghế bán trùng" '[ $rc = 1 ] && [ "$(overviews)" -ge 3 ] && [ "$(overviews)" -le 10 ] && grep -q "chưa đo được" "$TMP/out" && ! grep -q -- "— ghế bán trùng" "$TMP/out"'

# Mật khẩu: JSON đúng khi có " và \, không nằm trên dòng lệnh curl.
NASTY='a"b\c-mat-khau'
smoke ADMIN_PASSWORD="$NASTY" PW="chu-rap-$NASTY"
check "mật khẩu có dấu nháy, gạch chéo ⇒ thân vẫn là JSON đúng" '[ $rc = 0 ] && [ "$(grep -m1 "auth/login" "$API_LOG" | cut -d" " -f3- | jq -r .password)" = "$NASTY" ] && [ "$(grep -m1 "platform/tenants" "$API_LOG" | cut -d" " -f3- | jq -r .ownerPassword)" = "chu-rap-$NASTY" ]'
check "mật khẩu không nằm trên dòng lệnh curl" '[ -s "$API_LOG.args" ] && ! grep -q "mat-khau\|ownerPassword\|\"password\"" "$API_LOG.args"'
exit $fail
