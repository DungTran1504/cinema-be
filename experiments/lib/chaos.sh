#!/usr/bin/env bash
# chaos.sh set '<json ChaosConfig>' | reset | get — nút vặn sự cố của payment-mock (spec §10).
set -euo pipefail
# env.sh tự đặt PAY mặc định: xem người gọi có đặt hay không trước khi source.
caller_pay=${PAY:-}
source "$(dirname "$0")/env.sh"
# gcp: /admin nằm sau Cloudflare Access ⇒ đi đường nối kubectl thẳng tới payment-mock.
tunnel=
if [ "$TARGET" = gcp ] && [ -z "$caller_pay" ]; then tunnel=1; PAY=http://127.0.0.1:18094; fi
URL="$PAY/admin/api/chaos"
DEFAULT='{"webhookDelayMs":0,"failureRatePct":0,"duplicateCount":0,"dropWebhook":false,"outOfOrder":false,"badSignature":false}'

fail() { echo "chaos.sh: $URL $*" >&2; exit 1; }
close_tunnel() {
  kill "$PF" 2>/dev/null || true
  wait "$PF" 2>/dev/null || true
  rm -f "$PFLOG"
}
open_tunnel() {
  local bin
  # Gọi thẳng file kubectl (không qua hàm của env.sh) để $! đúng là tiến trình cần đóng.
  bin=$(type -P kubectl) || fail "không có kubectl để mở đường nối"
  PFLOG=$(mktemp)
  "$bin" --context "$KUBE_CONTEXT" -n cinema port-forward --address 127.0.0.1 svc/payment-mock 18094:8080 >"$PFLOG" 2>&1 &
  PF=$!
  trap close_tunnel EXIT
  # Chỉ gọi khi chính tiến trình này báo đã nghe: cổng bận thì không gọi nhầm tiến trình khác.
  for _ in $(seq 1 100); do
    grep -q 'Forwarding from 127.0.0.1:18094' "$PFLOG" && return 0
    kill -0 "$PF" 2>/dev/null || break
    sleep 0.1
  done
  fail "không mở được đường nối tới payment-mock (cổng 18094 đang có người dùng?): $(tail -3 "$PFLOG")"
}

# Đứng trước cổng có thể là trang đăng nhập (Cloudflare Access trả 302): phải thấy đúng cấu hình mới coi là xong.
call() {
  local reply code
  [ -z "$tunnel" ] || open_tunnel
  # Tài khoản đưa qua stdin (-K -) để không hiện trong danh sách tiến trình; file cấu hình curl cần thoát \ và ".
  local account="$PAYMOCK_ADMIN_USER:$PAYMOCK_ADMIN_PASSWORD"
  account=${account//\\/\\\\}; account=${account//\"/\\\"}
  reply=$(printf 'user = "%s"\n' "$account" | curl -sS --max-time 30 -w '\n%{http_code}' -K - "$@" "$URL") || fail "không gọi được"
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
