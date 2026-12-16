#!/usr/bin/env bash
# Test outage-window.sh bằng CSV mẫu của k6: lỗi ở giây 10, 25, 40 ⇒ cửa sổ 30 giây, 3/9 lỗi (409 có dấu phẩy trong cột error không phải lỗi).
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/k6.csv" <<'CSV'
metric_name,timestamp,metric_value,check,error,error_code,expected_response,group,method,name,proto,scenario,service,status,subproto,tls_version,url,extra_tags,metadata
http_reqs,1000,1,,,,true,,GET,seats,HTTP/1.1,flow,,200,,,http://x,,
http_reqs,1010,1,,,,false,,POST,hold,HTTP/1.1,flow,,502,,,http://x,,
http_req_duration,1010,12.5,,,,false,,POST,hold,HTTP/1.1,flow,,502,,,http://x,,
http_reqs,1015,1,,,,true,,POST,hold,HTTP/1.1,flow,,201,,,http://x,,
http_reqs,1025,1,,request timeout,1050,false,,POST,order,HTTP/1.1,flow,,0,,,http://x,,
http_reqs,1030,1,,,,true,,POST,hold,HTTP/1.1,flow,,409,,,http://x,,
http_reqs,1040,1,,,,false,,GET,seats,HTTP/1.1,flow,,503,,,http://x,,
http_reqs,1045,1,,,,true,,GET,seats,HTTP/1.1,flow,,200,,,http://x,,
http_reqs,1047,1,,"conflict, seat taken",1409,true,,POST,hold,HTTP/1.1,flow,,409,,,http://x,,
http_reqs,1050,1,,,,true,,GET,seats,HTTP/1.1,flow,,200,,,http://x,,
CSV
fail=0
want() { if [ "$1" = "$2" ]; then echo "OK   $3"; else echo "SAI  $3: muốn '$2', nhận '$1'"; fail=1; fi; }
out=$(bash "$DIR/outage-window.sh" "$TMP/k6.csv" 2>&1)
want "$(sed -n 's/^window_s=//p' <<< "$out")" 30 "cửa sổ lỗi cả lượt"
want "$(sed -n 's/^errors=//p' <<< "$out")" 3 "số lỗi (5xx + mất kết nối; cột error có dấu phẩy không làm lệch cột status)"
want "$(sed -n 's/^requests=//p' <<< "$out")" 9 "số request"
out=$(bash "$DIR/outage-window.sh" "$TMP/k6.csv" --from 1020 --to 1050 2>&1)
want "$(sed -n 's/^window_s=//p' <<< "$out")" 15 "cửa sổ trong khoảng 1020–1050"
gzip -c "$TMP/k6.csv" > "$TMP/k6.csv.gz"
want "$(bash "$DIR/outage-window.sh" "$TMP/k6.csv.gz" | sed -n 's/^errors=//p')" 3 "đọc được file .gz"
exit $fail
