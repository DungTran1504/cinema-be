#!/usr/bin/env bash
# env INPUTS = toJSON(inputs) của form "Run workflow" → mảng JSON service được tick, thứ tự cố định.
set -euo pipefail
out=$(jq -c '. as $i | ["core-api","booking-service","realtime-gateway","payment-mock"]
  | map(select(($i[.] // false) | tostring == "true"))' <<< "${INPUTS:?INPUTS}")
[ "$out" = '[]' ] && { echo "Chưa chọn service nào để deploy"; exit 1; }
echo "$out"
