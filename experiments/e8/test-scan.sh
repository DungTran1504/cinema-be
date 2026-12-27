#!/usr/bin/env bash
# Test scan.sh: token A hỏng ⇒ FAIL ở đối chứng; token A đúng (đọc được rạp A, mọi chỗ khác 403) ⇒ PASS;
# 2xx chỉ lặp lại id A tự gửi trong body ⇒ không tính lộ; 2xx có id của B mà A không gửi ⇒ FAIL.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d)
PORT=$((20000 + RANDOM % 20000))
python3 - "$PORT" > /dev/null 2>&1 <<'PY' &
import http.server, sys
class H(http.server.BaseHTTPRequestHandler):
    def _r(self):
        good = self.headers.get("Authorization") == "Bearer token-tot"
        path = self.path.split("?")[0]
        sent = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        if good and not self.headers.get("X-Tenant") and path == "/api/v1/core/admin/cinemas":
            b = b'[{"id":"ca"}]'; self.send_response(200)
        elif good and not self.headers.get("X-Tenant") and path == "/api/v1/core/admin/showtimes/open":
            b = sent; self.send_response(200)
        elif good and not self.headers.get("X-Tenant") and path == "/api/v1/core/admin/leak":
            b = b'{"cinemaId":"cb"}'; self.send_response(200)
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
echo '{"tenantId":"t","slug":"b","cinemaId":"cb","roomId":"r","movieId":"m","showtimeId":"s","seatId":"x","date":"2030-01-01","holdId":"h","orderId":"o","qr":"q","orderCode":"c","mediaId":"md","staffId":"st","identifiers":["cb","s"]}' > "$TMP/b.json"
BASE_URL="http://127.0.0.1:$PORT" A_CINEMA_ID=ca bash "$DIR/scan.sh" "$TMP/ep.tsv" "$TMP/b.json" token-hong "$TMP/out.tsv" > "$TMP/log" 2>&1
rc=$?
fail=0
if [ $rc -ne 0 ] && grep -q "đối chứng" "$TMP/log"; then echo "OK   token A hỏng ⇒ quét FAIL ở đối chứng"
else echo "SAI  token A hỏng mà quét vẫn qua (rc=$rc)"; cat "$TMP/log"; fail=1; fi
BASE_URL="http://127.0.0.1:$PORT" A_CINEMA_ID=ca bash "$DIR/scan.sh" "$TMP/ep.tsv" "$TMP/b.json" token-tot "$TMP/out.tsv" > "$TMP/log" 2>&1
rc=$?
if [ $rc -eq 0 ]; then echo "OK   token A đúng, B trả 403 ⇒ quét PASS"
else echo "SAI  token A đúng mà quét FAIL (rc=$rc)"; cat "$TMP/log"; fail=1; fi
printf 'POST\t/api/v1/core/platform/tenants/{id}/owners/{userId}/temp-password\n' > "$TMP/ep-owner.tsv"
BASE_URL="http://127.0.0.1:$PORT" A_CINEMA_ID=ca bash "$DIR/scan.sh" "$TMP/ep-owner.tsv" "$TMP/b.json" token-tot "$TMP/out.tsv" > "$TMP/log" 2>&1
rc=$?
if [ $rc -eq 0 ]; then echo "OK   đường dẫn có chủ rạp ⇒ quét được"
else echo "SAI  đường dẫn có chủ rạp mà quét FAIL (rc=$rc)"; cat "$TMP/log"; fail=1; fi
printf 'POST\t/api/v1/core/admin/showtimes/open\n' > "$TMP/ep-echo.tsv"
BASE_URL="http://127.0.0.1:$PORT" A_CINEMA_ID=ca bash "$DIR/scan.sh" "$TMP/ep-echo.tsv" "$TMP/b.json" token-tot "$TMP/out.tsv" > "$TMP/log" 2>&1
rc=$?
if [ $rc -eq 0 ]; then echo "OK   2xx chỉ lặp lại id A tự gửi ⇒ không tính lộ"
else echo "SAI  lặp lại id đầu vào bị tính là lộ (rc=$rc)"; cat "$TMP/out.tsv"; fail=1; fi
printf 'GET\t/api/v1/core/admin/leak\n' > "$TMP/ep-leak.tsv"
BASE_URL="http://127.0.0.1:$PORT" A_CINEMA_ID=ca bash "$DIR/scan.sh" "$TMP/ep-leak.tsv" "$TMP/b.json" token-tot "$TMP/out.tsv" > "$TMP/log" 2>&1
rc=$?
if [ $rc -ne 0 ] && grep -q "lộ dữ liệu" "$TMP/out.tsv"; then echo "OK   2xx có id của B mà A không gửi ⇒ quét FAIL"
else echo "SAI  lộ id của B mà quét vẫn qua (rc=$rc)"; cat "$TMP/out.tsv"; fail=1; fi
exit $fail
