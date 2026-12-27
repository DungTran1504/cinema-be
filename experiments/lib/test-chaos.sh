#!/usr/bin/env bash
# Test chaos.sh với cổng giả (không cần cụm): cổng không trả JSON cấu hình thì phải báo lỗi, và E7 phải dừng chứ không chạy khi chưa có sự cố.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap '{ kill $SERVER; wait $SERVER; } 2>/dev/null; rm -rf "$TMP"' EXIT
cat > "$TMP/server.py" <<'PY'
import base64, http.server, sys
CONFIG = b'{"webhookDelayMs":0,"failureRatePct":0,"duplicateCount":0,"dropWebhook":false,"outOfOrder":false,"badSignature":false}'
REPLIES = {'ok': (200, CONFIG), 'access': (302, b''), 'html': (200, b'<html>Dang nhap</html>'), 'empty': (200, b''),
           'other': (200, b'{"status":"UP"}'), 'denied': (401, CONFIG), 'auth': (200, CONFIG)}
# 'auth' chỉ nhận đúng tài khoản có dấu nháy và gạch chéo.
WANT = 'Basic ' + base64.b64encode(b'u:mk"a\\b c').decode()
class Handler(http.server.BaseHTTPRequestHandler):
    def reply(self):
        self.rfile.read(int(self.headers.get('Content-Length') or 0))
        code, body = REPLIES[self.path.split('/')[1]]
        if self.path.split('/')[1] == 'auth' and self.headers.get('Authorization') != WANT:
            code = 401
        self.send_response(code)
        if code == 302:
            self.send_header('Location', 'https://dang-nhap.example/?token=bi-mat')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    do_GET = do_PUT = reply
    def log_message(self, *a): pass
server = http.server.HTTPServer(('127.0.0.1', 0), Handler)
print(server.server_port, flush=True)
server.serve_forever()
PY
python3 "$TMP/server.py" > "$TMP/port" & SERVER=$!
for _ in $(seq 1 50); do [ -s "$TMP/port" ] && break; sleep 0.1; done
GATE="http://127.0.0.1:$(cat "$TMP/port")"
# env.sh cần ../cinema-infra: chạy trên bản sao, cạnh thư mục bí mật giả, không chạm bí mật thật.
mkdir -p "$TMP/be/docs" "$TMP/cinema-infra/secrets" "$TMP/bin"
cp -R "$DIR/.." "$TMP/be/experiments"
CHAOS="$TMP/be/experiments/lib/chaos.sh"
fail=0
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }
# run <cổng giả> <lệnh…> → rc, $TMP/out, $TMP/err. Đủ bốn biến tài khoản nên env.sh không đọc file bí mật.
run() {
  local gate=$1; shift
  PAY="$GATE/$gate" PLATFORM_ADMIN_EMAIL=a PLATFORM_ADMIN_PASSWORD=p PAYMOCK_ADMIN_USER=u PAYMOCK_ADMIN_PASSWORD=mat-khau-thu \
    "$@" > "$TMP/out" 2> "$TMP/err"; rc=$?
}

for args in 'get' 'reset' 'set {"dropWebhook":true}'; do
  run ok "$CHAOS" $args
  check "$args, cổng trả cấu hình ⇒ in cấu hình" '[ $rc = 0 ] && jq -e .webhookDelayMs "$TMP/out" >/dev/null'
  for gate in access html empty other denied; do
    run $gate "$CHAOS" $args
    check "$args, cổng '$gate' ⇒ thoát khác 0, có câu báo, không in gì ra kết quả" '[ $rc != 0 ] && [ ! -s "$TMP/out" ] && grep -q "chaos.sh" "$TMP/err"'
    check "$args, cổng '$gate' ⇒ không lộ mật khẩu, địa chỉ đăng nhập" '! grep -q "mat-khau-thu\|bi-mat" "$TMP/out" "$TMP/err"'
  done
done
PAY="$GATE/auth" PLATFORM_ADMIN_EMAIL=a PLATFORM_ADMIN_PASSWORD=p PAYMOCK_ADMIN_USER=u PAYMOCK_ADMIN_PASSWORD='mk"a\b c' \
  "$CHAOS" reset > "$TMP/out" 2> "$TMP/err"; rc=$?
check "curl thật gửi đúng tài khoản có dấu nháy, gạch chéo" '[ $rc = 0 ]'
run access "$CHAOS" get
check "302 ⇒ câu báo có mã 302" 'grep -q 302 "$TMP/err"'
GOOD=$GATE; GATE=http://127.0.0.1:1
run ok "$CHAOS" get
check "không gọi được cổng ⇒ thoát khác 0, có câu báo" '[ $rc != 0 ] && grep -q "chaos.sh" "$TMP/err"'
GATE=$GOOD

# E7 với seed, k6, bất biến giả: chỉ xem nó có dừng ở pha đầu không.
printf '#!/bin/sh\nexit 0\n' > "$TMP/be/experiments/lib/check-invariants.sh"
printf '#!/bin/sh\necho "{\\"showtimeId\\":\\"s\\"}"\n' > "$TMP/be/experiments/lib/seed.sh"
printf '#!/bin/sh\necho k6 >> "%s/k6"\n' "$TMP" > "$TMP/bin/k6"
printf '#!/bin/sh\nexit 1\n' > "$TMP/bin/kubectl"
chmod +x "$TMP/bin/"*
run access env PATH="$TMP/bin:$PATH" "$TMP/be/experiments/run-e7.sh"
check "E7 dừng ở pha đầu khi không đặt được sự cố" '[ $rc != 0 ] && [ ! -e "$TMP/k6" ] && ! grep -q "E7 PASS" "$TMP/out"'
check "E7 thoát mà không tắt được sự cố ⇒ báo ra stderr kèm lệnh tắt tay" 'grep -q "CHƯA tắt được sự cố ở cổng thanh toán" "$TMP/err" && grep -q "TARGET=k3d chaos.sh reset" "$TMP/err"'
run ok env PATH="$TMP/bin:$PATH" "$TMP/be/experiments/run-e7.sh"
check "E7 đỏ giữa chừng nhưng tắt được sự cố ⇒ không báo" '[ $rc != 0 ] && [ -e "$TMP/k6" ] && ! grep -q "CHƯA tắt được" "$TMP/err"'
# Đường vào theo TARGET: curl, kubectl giả ghi lại lời gọi.
mkdir -p "$TMP/fake"
cat > "$TMP/fake/curl" <<'STUB'
#!/bin/sh
echo "$@" >> "$CURL_LOG"
cat >> "$CURL_LOG.stdin"
[ -z "${FAKE_CURL_FAIL:-}" ] || exit 7
printf '{"webhookDelayMs":0}\n200'
STUB
cat > "$TMP/fake/kubectl" <<'STUB'
#!/bin/sh
echo "$@" >> "$KUBECTL_LOG"
echo $$ > "$KUBECTL_PID"
case ${FAKE_PF:-ok} in
  busy) echo 'Unable to listen on port 18094: address already in use' >&2; exit 1 ;;
  dual) echo 'Forwarding from [::1]:18094 -> 8080' ;;
  ok) echo 'Forwarding from 127.0.0.1:18094 -> 8080' ;;
esac
exec sleep 60
STUB
chmod +x "$TMP/fake/"*
export CURL_LOG="$TMP/curl.log" KUBECTL_LOG="$TMP/kubectl.log" KUBECTL_PID="$TMP/kubectl.pid"
# via [biến=giá trị…] <chaos.sh…>: như run, nhưng PAY để người gọi quyết.
via() {
  rm -f "$CURL_LOG" "$CURL_LOG.stdin" "$KUBECTL_LOG" "$KUBECTL_PID"
  env -u PAY -u TARGET -u KUBE_CONTEXT PATH="$TMP/fake:$PATH" DOMAIN=example.vn PLATFORM_ADMIN_EMAIL=a PLATFORM_ADMIN_PASSWORD=p \
    PAYMOCK_ADMIN_USER=u PAYMOCK_ADMIN_PASSWORD=mat-khau-thu "$@" > "$TMP/out" 2> "$TMP/err" < /dev/null; rc=$?
}
called() { grep -q -- "$1" "$CURL_LOG" 2>/dev/null; }
# Đường nối đã mở và tiến trình của nó không còn sống.
closed() { [ -s "$KUBECTL_PID" ] && ! kill -0 "$(cat "$KUBECTL_PID")" 2>/dev/null; }

for args in 'get' 'reset' 'set {"dropWebhook":true}'; do
  via TARGET=gcp "$CHAOS" $args
  check "gcp $args ⇒ gọi qua đường nối 18094, không gọi pay.<miền>" '[ $rc = 0 ] && called "http://127.0.0.1:18094/admin/api/chaos" && ! called "pay\."'
  check "gcp $args ⇒ port-forward đúng cụm, đúng service" 'grep -q -- "--context cinema-gcp -n cinema port-forward --address 127.0.0.1 svc/payment-mock 18094:8080" "$KUBECTL_LOG"'
  check "gcp $args ⇒ đóng đường nối khi thoát" closed
  check "gcp $args ⇒ mật khẩu không nằm trong lệnh kubectl" '[ -s "$KUBECTL_LOG" ] && ! grep -q mat-khau-thu "$KUBECTL_LOG"'
done
via TARGET=gcp FAKE_CURL_FAIL=1 "$CHAOS" reset
check "gcp, curl lỗi ⇒ thoát khác 0 và vẫn đóng đường nối" '[ $rc != 0 ] && grep -q "không gọi được" "$TMP/err" && closed'
via TARGET=gcp FAKE_PF=busy "$CHAOS" reset
check "gcp, port-forward chết sớm (cổng bận) ⇒ báo rõ, không gọi cổng nào" '[ $rc != 0 ] && grep -q "đường nối" "$TMP/err" && grep -q "already in use" "$TMP/err" && [ ! -e "$CURL_LOG" ]'
before=$SECONDS
via TARGET=gcp FAKE_PF=hang "$CHAOS" reset
check "gcp, đường nối không sẵn sàng ⇒ hết giờ thì báo, không gọi, đóng" '[ $rc != 0 ] && grep -q "đường nối" "$TMP/err" && [ ! -e "$CURL_LOG" ] && closed && [ $((SECONDS - before)) -lt 30 ]'
via TARGET=gcp FAKE_PF=dual "$CHAOS" reset
check "gcp, chỉ nghe được ::1 (không phải địa chỉ sẽ gọi) ⇒ không gọi" '[ $rc != 0 ] && grep -q "đường nối" "$TMP/err" && [ ! -e "$CURL_LOG" ]'
via TARGET=gcp PAY=http://pay.rieng:9000 "$CHAOS" reset
check "gcp có PAY đặt sẵn ⇒ gọi đúng PAY, không mở đường nối" '[ $rc = 0 ] && called "http://pay.rieng:9000/admin/api/chaos" && [ ! -e "$KUBECTL_LOG" ]'
via "$CHAOS" reset
check "tài khoản nút vặn đi qua stdin, không nằm trên dòng lệnh curl" '! grep -q mat-khau-thu "$CURL_LOG" && grep -q mat-khau-thu "$CURL_LOG.stdin"'
check "k3d ⇒ gọi pay.cinema.localhost:8088, không mở đường nối" '[ $rc = 0 ] && called "http://pay.cinema.localhost:8088/admin/api/chaos" && [ ! -e "$KUBECTL_LOG" ]'
exit $fail
