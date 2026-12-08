#!/usr/bin/env bash
# Test changed-modules.sh: mỗi ca = danh sách file đổi → mảng service mong đợi.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
ALL='["core-api","booking-service","realtime-gateway","payment-mock"]'
fail=0
check() {
  local name=$1 input=$2 want=$3 got
  got=$(printf '%s' "$input" | bash "$DIR/changed-modules.sh" 2>&1)
  if [ "$got" = "$want" ]; then echo "OK   $name"; else echo "SAI  $name: muốn $want, nhận $got"; fail=1; fi
}
check "một service"        $'core-api/src/A.java\n'                        '["core-api"]'
check "common → cả 4"      $'common/src/X.java\n'                          "$ALL"
check "hai service"        $'payment-mock/b\nbooking-service/a\n'          '["booking-service","payment-mock"]'
check "chỉ tài liệu"       $'README.md\ndocs/x.md\n'                       '[]'
check "thí nghiệm"         $'experiments/k6/e1.js\n'                       '[]'
check "script thường"      $'scripts/smoke.sh\n'                           '[]'
check "script CI"          $'scripts/ci/changed-modules.sh\n'             "$ALL"
check "workflow"           $'.github/workflows/ci.yml\n'                  "$ALL"
check "pom gốc"            $'pom.xml\n'                                    "$ALL"
check "pom service"        $'realtime-gateway/pom.xml\n'                   '["realtime-gateway"]'
check "rỗng"               ''                                              '[]'
check "đường lạ"           $'la/x\n'                                       "$ALL"
exit $fail
