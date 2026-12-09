#!/usr/bin/env bash
# Test seed.sh với curl giả (không cần cụm): đúng số suất và số thu ngân, kể cả khi N nhỏ (seq của macOS đếm lùi).
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/curl" <<'STUB'
#!/bin/bash
method=GET; url=""; data=""
while [ $# -gt 0 ]; do
  case $1 in
    -X) method=$2; shift 2 ;;
    --data) data=$2; shift 2 ;;
    -H|-w) shift 2 ;;
    -s) shift ;;
    *) url=$1; shift ;;
  esac
done
reply() { printf '%s\n%s' "$2" "$1"; exit 0; }
case "$method $url" in
  "POST "*/auth/login) reply 200 '{"accessToken":"t"}' ;;
  "POST "*/platform/tenants) reply 201 '{"id":"tenant"}' ;;
  "POST "*/rooms) reply 201 '{"id":"room"}' ;;
  "POST "*/admin/cinemas) reply 201 '{"id":"cinema"}' ;;
  "PUT "*/prices) reply 200 '{}' ;;
  "POST "*/admin/movies) reply 201 '{"id":"movie"}' ;;
  "POST "*/showtimes/open) reply 200 '[{"ok":true}]' ;;
  "POST "*/admin/showtimes)
    echo "$data" | jq -r .startsAt >> "$LOG/showtimes"
    reply 201 "{\"id\":\"s$(wc -l < "$LOG/showtimes" | tr -d ' ')\"}" ;;
  "GET "*/seats) reply 200 '{"seats":[{"seatId":"x","label":"A1","row":0,"col":0,"type":"NORMAL"}]}' ;;
  "POST "*/admin/staff) echo staff >> "$LOG/staff"; reply 201 '{}' ;;
esac
reply 500 "{\"stub\":\"không biết $method $url\"}"
STUB
chmod +x "$TMP/curl"
fail=0
want() { if [ "$1" = "$2" ]; then echo "OK   $3"; else echo "SAI  $3: muốn '$2', nhận '$1'"; fail=1; fi; }
seed() {
  rm -f "$TMP/showtimes" "$TMP/staff"
  PATH="$TMP:$PATH" LOG="$TMP" PLATFORM_ADMIN_EMAIL=a PLATFORM_ADMIN_PASSWORD=p PAYMOCK_ADMIN_USER=u PAYMOCK_ADMIN_PASSWORD=p \
    bash "$DIR/seed.sh" "$@" > "$TMP/out.json" 2> "$TMP/err" || { echo "seed.sh lỗi: $(cat "$TMP/err")"; return; }
  echo "$(wc -l < "$TMP/showtimes" | tr -d ' ')|$(cat "$TMP/staff" 2>/dev/null | wc -l | tr -d ' ')|$(jq -r '.showtimes | length' "$TMP/out.json")"
}
want "$(seed --room big)" "1|0|1" "mặc định: 1 suất, 0 thu ngân"
want "$(seed --room small --showtimes 3 --cashiers 2)" "3|2|3" "--showtimes 3 --cashiers 2"
want "$(seed --room small --cashiers 1)" "1|1|1" "--cashiers 1: đúng 1 thu ngân"
seed --room small --showtimes 3 >/dev/null
want "$(cut -c1-10 "$TMP/showtimes" | sort -u | wc -l | tr -d ' ')" 3 "3 suất ở 3 ngày khác nhau"
exit $fail
