#!/usr/bin/env bash
# Test scan.sh: token A hỏng ⇒ FAIL ở đối chứng; token A đúng (đọc được rạp A, mọi chỗ khác 403) ⇒ PASS.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d)
PORT=$((20000 + RANDOM % 20000))
python3 - "$PORT" > /dev/null 2>&1 <<'PY' &
import http.server, sys
class H(http.server.BaseHTTPRequestHandler):
    def _r(self):
        good = self.headers.get("Authorization") == "Bearer token-tot"
        if good and self.path == "/api/v1/core/admin/cinemas" and not self.headers.get("X-Tenant"):
            b = b'[{"id":"ca"}]'; self.send_response(200)
        else:
            b = b""; self.send_response(403 if good else 401)
        self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    do_GET = do_POST = do_PUT = do_PATCH = do_DELETE = _r
    def log_message(self, *a): pass
http.server.HTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
PY
SRV=$!; disown $SRV
trap 'kill $SRV 2>/dev/null; rm -rf "$TMP"' EXIT
sleep 1
printf 'GET\t/api/v1/core/admin/cinemas/{id}\nPOST\t/api/v1/booking/holds\n' > "$TMP/ep.tsv"
echo '{"tenantId":"t","slug":"b","cinemaId":"cb","roomId":"r","movieId":"m","showtimeId":"s","seatId":"x","date":"2030-01-01","holdId":"h","orderId":"o","qr":"q","orderCode":"c","mediaId":"md","staffId":"st","identifiers":["cb"]}' > "$TMP/b.json"
BASE_URL="http://127.0.0.1:$PORT" A_CINEMA_ID=ca bash "$DIR/scan.sh" "$TMP/ep.tsv" "$TMP/b.json" token-hong "$TMP/out.tsv" > "$TMP/log" 2>&1
rc=$?
fail=0
if [ $rc -ne 0 ] && grep -q "đối chứng" "$TMP/log"; then echo "OK   token A hỏng ⇒ quét FAIL ở đối chứng"
else echo "SAI  token A hỏng mà quét vẫn qua (rc=$rc)"; cat "$TMP/log"; fail=1; fi
BASE_URL="http://127.0.0.1:$PORT" A_CINEMA_ID=ca bash "$DIR/scan.sh" "$TMP/ep.tsv" "$TMP/b.json" token-tot "$TMP/out.tsv" > "$TMP/log" 2>&1
rc=$?
if [ $rc -eq 0 ]; then echo "OK   token A đúng, B trả 403 ⇒ quét PASS"
else echo "SAI  token A đúng mà quét FAIL (rc=$rc)"; cat "$TMP/log"; fail=1; fi
exit $fail
