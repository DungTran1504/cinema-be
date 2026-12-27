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
for v in CORE BOOK PAY METRICS ADMIN_EMAIL ADMIN_PASSWORD RETURN_URL_TEMPLATE LOCK_AFTER; do
  eval "echo \"$v=\${$v:-}\""
done > "$SMOKE_LOG"
exit ${FAKE_SMOKE_RC:-0}
STUB
cat > "$TMP/bin/kubectl" <<'STUB'
#!/bin/sh
echo "$@" > "$KUBECTL_LOG"
echo $$ > "$KUBECTL_PID"
exec sleep 60
STUB
printf '#!/bin/sh\nexit 0\n' > "$TMP/bin/curl"
chmod +x "$B/scripts/smoke.sh" "$TMP/bin/"*
export SMOKE_LOG="$TMP/smoke.env" KUBECTL_LOG="$TMP/kubectl.log" KUBECTL_PID="$TMP/kubectl.pid"
run() {
  rm -f "$SMOKE_LOG" "$KUBECTL_LOG" "$KUBECTL_PID"
  env -u RETURN_URL_TEMPLATE -u LOCK_AFTER PATH="$TMP/bin:$PATH" "$@" > "$TMP/out" 2>&1; rc=$?
}
got() { grep -qxF -- "$1" "$SMOKE_LOG" 2>/dev/null; }
closed() { [ -s "$KUBECTL_PID" ] && ! kill -0 "$(cat "$KUBECTL_PID")" 2>/dev/null; }

domain example.vn
run bash "$B/deploy/smoke-cluster.sh" gcp
check "gcp: chạy xong" '[ $rc = 0 ]'
check "gcp: CORE, BOOK = https://admin.<miền>; PAY = https://pay.<miền>" 'got CORE=https://admin.example.vn && got BOOK=https://admin.example.vn && got PAY=https://pay.example.vn'
check "gcp: RETURN_URL_TEMPLATE = https://{slug}.<miền>/" 'got "RETURN_URL_TEMPLATE=https://{slug}.example.vn/"'
check "gcp: LOCK_AFTER=1" 'got LOCK_AFTER=1'
check "gcp: tài khoản lấy từ gcp.env, METRICS qua đường nối" 'got ADMIN_EMAIL=gcp@thu.vn && got ADMIN_PASSWORD=mat-khau-gcp=x && got METRICS=http://localhost:18092/actuator/prometheus'
check "gcp: port-forward ghim cinema-gcp, đóng khi thoát" 'grep -q -- "--context cinema-gcp -n cinema port-forward svc/booking-service 18092:8080" "$KUBECTL_LOG" && closed'
check "gcp: không in mật khẩu" '[ $rc = 0 ] && ! grep -q mat-khau "$TMP/out"'
run env FAKE_SMOKE_RC=1 bash "$B/deploy/smoke-cluster.sh" gcp
check "smoke.sh đỏ ⇒ thoát khác 0, vẫn đóng đường nối" '[ $rc != 0 ] && [ -e "$SMOKE_LOG" ] && closed'
domain DOMAIN
run bash "$B/deploy/smoke-cluster.sh" gcp
check "gcp còn DOMAIN ⇒ dừng, có câu báo, không gọi gì" '[ $rc != 0 ] && grep -q "set-domain.sh" "$TMP/out" && [ ! -e "$SMOKE_LOG" ] && [ ! -e "$KUBECTL_LOG" ]'
for s in "smoke-cluster.sh k3d" smoke-k3d.sh; do
  run bash "$B/deploy/"$s
  check "$s: http qua ingress k3d, tài khoản k3d.env, không khóa rạp" '[ $rc = 0 ] && got CORE=http://admin.cinema.localhost:8088 && got BOOK=http://admin.cinema.localhost:8088 && got PAY=http://pay.cinema.localhost:8088 && got ADMIN_EMAIL=k3d@thu.vn && got ADMIN_PASSWORD=mat-khau-k3d=x && got RETURN_URL_TEMPLATE= && got LOCK_AFTER='
  check "$s: port-forward ghim k3d-cinema" 'grep -q -- "--context k3d-cinema " "$KUBECTL_LOG" && closed'
done
run bash "$B/deploy/smoke-cluster.sh" prod
check "môi trường lạ ⇒ thoát 2, không gọi gì" '[ $rc = 2 ] && [ ! -e "$SMOKE_LOG" ] && [ ! -e "$KUBECTL_LOG" ]'
: > "$TMP/cinema-infra/secrets/k3d.env"
run bash "$B/deploy/smoke-cluster.sh" k3d
check "thiếu tài khoản trong file bí mật ⇒ dừng, không chạy smoke.sh bằng mật khẩu mẫu" '[ $rc != 0 ] && grep -q "k3d.env" "$TMP/out" && [ ! -e "$SMOKE_LOG" ]'

# ---- smoke.sh thật, curl giả đi trọn luồng.
mkdir -p "$TMP/api"
cat > "$TMP/api/curl" <<'STUB'
#!/bin/bash
out= method=GET url= body= auth=
while [ $# -gt 0 ]; do
  case $1 in
    -o) out=$2; shift ;;
    -X) method=$2; shift ;;
    --data) body=$2; shift ;;
    -H) case $2 in Authorization:*) auth=1 ;; esac; shift ;;
    -w) shift ;;
    http*) url=$1 ;;
  esac
  shift
done
[ -n "$out" ] || { echo 'booking_double_sold_seats 0.0'; exit 0; }
echo "$method $url $body" >> "$API_LOG"
code=200 reply='{}'
case "$method $url" in
  *auth/login) reply='{"accessToken":"t"}' ;;
  "POST "*platform/tenants) code=201 reply='{"id":"rap-1"}' ;;
  "PATCH "*platform/tenants/rap-1) code=${FAKE_LOCK_CODE:-200} reply="{\"status\":\"${FAKE_LOCK_STATUS:-LOCKED}\"}" ;;
  *showtimes/open) reply='[{"ok":true}]' ;;
  */seats) reply='{"seats":[{"label":"A1","seatId":"s1"},{"label":"A2","seatId":"s2"},{"label":"A3","seatId":"s3"}]}' ;;
  "POST "*booking/holds)
    if [ -z "$auth" ] && [[ $body == *'["s1"]'* ]]; then code=409 reply='{"code":"SEAT_UNAVAILABLE"}'
    else code=201 reply='{"holdId":"h","holdToken":"k"}'; fi ;;
  "POST "*counter/orders) code=201 reply='{"status":"PAID"}' ;;
  "POST "*booking/orders) code=${FAKE_ORDER_CODE:-201} reply='{"id":"o","paymentId":"p"}' ;;
  "GET "*booking/orders/o) reply='{"status":"PAID","qr":"q"}' ;;
  *booking/checkin) if [ -e "$API_LOG.in" ]; then reply='{"result":"ALREADY_USED"}'; else : > "$API_LOG.in"; reply='{"result":"VALID"}'; fi ;;
  *reports/summary*) reply='{"ticketsOnline":2,"ticketsCounter":1}' ;;
  "PUT "*/prices|*simulate*) ;;
  "POST "*) code=201 reply='{"id":"x"}' ;;
esac
echo "$reply" > "$out"
printf '%s' "$code"
STUB
chmod +x "$TMP/api/curl"
export API_LOG="$TMP/api.log"
smoke() {
  rm -f "$API_LOG" "$API_LOG.in"
  env -u RETURN_URL_TEMPLATE -u LOCK_AFTER -u PW PATH="$TMP/api:$PATH" "$@" bash "$D/../scripts/smoke.sh" > "$TMP/out" 2>&1; rc=$?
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
smoke LOCK_AFTER=1 FAKE_ORDER_CODE=500
check "LOCK_AFTER=1 mà đỏ giữa chừng ⇒ báo rạp còn chưa khóa" '[ $rc != 0 ] && grep -q "$(slug) CHƯA bị khóa" "$TMP/out"'
exit $fail
