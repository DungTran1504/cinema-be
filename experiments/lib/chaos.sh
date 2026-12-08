#!/usr/bin/env bash
# chaos.sh set '<json ChaosConfig>' | reset | get — nút vặn sự cố của payment-mock (spec §10).
set -euo pipefail
source "$(dirname "$0")/env.sh"
URL="$PAY/admin/api/chaos"
DEFAULT='{"webhookDelayMs":0,"failureRatePct":0,"duplicateCount":0,"dropWebhook":false,"outOfOrder":false,"badSignature":false}'
case ${1:-} in
  set) body=$(jq -c --argjson d "$DEFAULT" --argjson o "${2:?json}" -n '$d + $o') ;;
  reset) body=$DEFAULT ;;
  get) curl -fsS -u "$PAYMOCK_ADMIN_USER:$PAYMOCK_ADMIN_PASSWORD" "$URL"; echo; exit 0 ;;
  *) echo "dùng: chaos.sh set '<json>' | reset | get" >&2; exit 2 ;;
esac
curl -fsS -u "$PAYMOCK_ADMIN_USER:$PAYMOCK_ADMIN_PASSWORD" -X PUT -H 'Content-Type: application/json' --data "$body" "$URL"; echo
