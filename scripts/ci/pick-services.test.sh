#!/usr/bin/env bash
# Test pick-services.sh: ô tick của form "Run workflow" → mảng service theo thứ tự cố định.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
fail=0
check() {
  local got rc
  got=$(INPUTS=$2 bash "$DIR/pick-services.sh" 2>&1); rc=$?
  if [ "$got" = "$3" ] && [ "$rc" = "$4" ]; then echo "OK   $1"; else echo "SAI  $1: muốn '$3' (rc $4), nhận '$got' (rc $rc)"; fail=1; fi
}
check "tick 2 service" '{"env":"gcp","payment-mock":true,"core-api":true,"booking-service":false,"realtime-gateway":false,"tag":""}' '["core-api","payment-mock"]' 0
check "tick cả 4" '{"core-api":true,"booking-service":true,"realtime-gateway":true,"payment-mock":true}' '["core-api","booking-service","realtime-gateway","payment-mock"]' 0
check "giá trị chuỗi \"true\" (gọi qua API)" '{"booking-service":"true","core-api":"false"}' '["booking-service"]' 0
check "không tick ⇒ báo lỗi" '{"env":"gcp","core-api":false}' 'Chưa chọn service nào để deploy' 1
exit $fail
