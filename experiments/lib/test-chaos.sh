#!/usr/bin/env bash
# Test chaos.sh với cổng giả (không cần cụm): cổng không trả JSON cấu hình thì phải báo lỗi, và E7 phải dừng chứ không chạy khi chưa có sự cố.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap '{ kill $SERVER; wait $SERVER; } 2>/dev/null; rm -rf "$TMP"' EXIT
cat > "$TMP/server.py" <<'PY'
import http.server, sys
CONFIG = b'{"webhookDelayMs":0,"failureRatePct":0,"duplicateCount":0,"dropWebhook":false,"outOfOrder":false,"badSignature":false}'
REPLIES = {'ok': (200, CONFIG), 'access': (302, b''), 'html': (200, b'<html>Dang nhap</html>'), 'empty': (200, b''),
           'other': (200, b'{"status":"UP"}'), 'denied': (401, CONFIG)}
class Handler(http.server.BaseHTTPRequestHandler):
    def reply(self):
        self.rfile.read(int(self.headers.get('Content-Length') or 0))
        code, body = REPLIES[self.path.split('/')[1]]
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
fail=0
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }
# run <cổng giả> <lệnh…> → rc, $TMP/out, $TMP/err. Đủ bốn biến tài khoản nên env.sh không đọc file bí mật.
run() {
  local gate=$1; shift
  PAY="$GATE/$gate" PLATFORM_ADMIN_EMAIL=a PLATFORM_ADMIN_PASSWORD=p PAYMOCK_ADMIN_USER=u PAYMOCK_ADMIN_PASSWORD=mat-khau-thu \
    "$@" > "$TMP/out" 2> "$TMP/err"; rc=$?
}

for args in 'get' 'reset' 'set {"dropWebhook":true}'; do
  run ok "$DIR/chaos.sh" $args
  check "$args, cổng trả cấu hình ⇒ in cấu hình" '[ $rc = 0 ] && jq -e .webhookDelayMs "$TMP/out" >/dev/null'
  for gate in access html empty other denied; do
    run $gate "$DIR/chaos.sh" $args
    check "$args, cổng '$gate' ⇒ thoát khác 0, có câu báo, không in gì ra kết quả" '[ $rc != 0 ] && [ ! -s "$TMP/out" ] && grep -q "chaos.sh" "$TMP/err"'
    check "$args, cổng '$gate' ⇒ không lộ mật khẩu, địa chỉ đăng nhập" '! grep -q "mat-khau-thu\|bi-mat" "$TMP/out" "$TMP/err"'
  done
done
run access "$DIR/chaos.sh" get
check "302 ⇒ câu báo có mã 302" 'grep -q 302 "$TMP/err"'
GOOD=$GATE; GATE=http://127.0.0.1:1
run ok "$DIR/chaos.sh" get
check "không gọi được cổng ⇒ thoát khác 0, có câu báo" '[ $rc != 0 ] && grep -q "chaos.sh" "$TMP/err"'
GATE=$GOOD

# E7 với seed, k6, bất biến giả: chỉ xem nó có dừng ở pha đầu không.
mkdir -p "$TMP/be" "$TMP/cinema-infra" "$TMP/be/docs" "$TMP/bin"
cp -R "$DIR/.." "$TMP/be/experiments"
printf '#!/bin/sh\nexit 0\n' > "$TMP/be/experiments/lib/check-invariants.sh"
printf '#!/bin/sh\necho "{\\"showtimeId\\":\\"s\\"}"\n' > "$TMP/be/experiments/lib/seed.sh"
printf '#!/bin/sh\necho k6 >> "%s/k6"\n' "$TMP" > "$TMP/bin/k6"
printf '#!/bin/sh\nexit 1\n' > "$TMP/bin/kubectl"
chmod +x "$TMP/bin/"*
run access env PATH="$TMP/bin:$PATH" "$TMP/be/experiments/run-e7.sh"
check "E7 dừng ở pha đầu khi không đặt được sự cố" '[ $rc != 0 ] && [ ! -e "$TMP/k6" ] && ! grep -q "E7 PASS" "$TMP/out"'
exit $fail
