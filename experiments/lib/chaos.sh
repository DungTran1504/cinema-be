#!/usr/bin/env bash
# chaos.sh set '<json ChaosConfig>' | reset | get — nút vặn sự cố của payment-mock (spec §10).
set -euo pipefail
source "$(dirname "$0")/env.sh"
URL="$PAY/admin/api/chaos"
DEFAULT='{"webhookDelayMs":0,"failureRatePct":0,"duplicateCount":0,"dropWebhook":false,"outOfOrder":false,"badSignature":false}'

fail() { echo "chaos.sh: $URL $*" >&2; exit 1; }
# Đứng trước cổng có thể là trang đăng nhập (Cloudflare Access trả 302): phải thấy đúng cấu hình mới coi là xong.
call() {
  local reply code
  reply=$(curl -sS -w '\n%{http_code}' -u "$PAYMOCK_ADMIN_USER:$PAYMOCK_ADMIN_PASSWORD" "$@" "$URL") || fail "không gọi được"
  code=${reply##*$'\n'}; reply=${reply%$'\n'*}
  case $code in
    2??) ;;
    3??) fail "trả $code: có trang đăng nhập đứng trước, đặt PAY trỏ thẳng tới payment-mock (vd qua port-forward)" ;;
    *) fail "trả $code" ;;
  esac
  jq -e 'has("webhookDelayMs")' <<<"$reply" >/dev/null 2>&1 || fail "trả $code nhưng không phải JSON cấu hình sự cố"
  echo "$reply"
}

case ${1:-} in
  set) body=$(jq -c --argjson d "$DEFAULT" --argjson o "${2:?json}" -n '$d + $o') ;;
  reset) body=$DEFAULT ;;
  get) call; exit 0 ;;
  *) echo "dùng: chaos.sh set '<json>' | reset | get" >&2; exit 2 ;;
esac
call -X PUT -H 'Content-Type: application/json' --data "$body"
