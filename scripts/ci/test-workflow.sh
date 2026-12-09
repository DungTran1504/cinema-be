#!/usr/bin/env bash
# Kiểm tĩnh workflow (actionlint kiểm cú pháp riêng): ci chỉ build, deploy bấm tay theo service như GitLab.
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
W=$ROOT/.github/workflows/ci.yml
DEP=$ROOT/.github/workflows/deploy.yml
fail=0
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }
job() { awk -v j="  $2:" '$0 == j {on=1; print; next} on && /^  [a-z][a-z0-9-]*:$/ {exit} on' "$1"; }
check "ci: push không chung một nhóm concurrency" 'grep -A1 "^concurrency:" "$W" | grep -q "github.run_id"'
check "ci: đọc quyền actions để tìm lần chạy thành công" 'grep -q "actions: read" "$W"'
check "ci: BASE lấy từ scripts/ci/base-sha.sh" 'grep -q "scripts/ci/base-sha.sh" "$W"'
check "ci: không còn job deploy tự động" '[ -z "$(job "$W" deploy)" ] && ! grep -q "self-hosted" "$W"'
check "ci: job ci-ok gom kết quả (luôn chạy) để luật nhánh bắt buộc" 'job "$W" ci-ok | grep -q "if: always()"'
check "deploy: chạy tay (workflow_dispatch)" 'grep -q "^  workflow_dispatch:" "$DEP" && ! grep -qE "^  (push|pull_request):" "$DEP"'
check "deploy: form có chọn môi trường + 4 ô tick service + ô tag" '(for s in env core-api booking-service realtime-gateway payment-mock tag; do grep -q "^      $s:" "$DEP" 2>/dev/null || exit 1; done)'
check "deploy: 4 ô service là boolean" '[ "$(grep -A2 -E "^      (core-api|booking-service|realtime-gateway|payment-mock):" "$DEP" | grep -c "type: boolean")" = 4 ]'
check "deploy: job deploy chạy trên runner tự host theo môi trường" 'job "$DEP" deploy | grep -q "self-hosted"'
check "deploy: job deploy có timeout-minutes và đủ lịch sử git" 'job "$DEP" deploy | grep -q "timeout-minutes:" && job "$DEP" deploy | grep -q "fetch-depth: 0"'
check "deploy: tìm tag bằng resolve-tag.sh, chọn service bằng pick-services.sh" 'grep -q "scripts/ci/resolve-tag.sh" "$DEP" && grep -q "scripts/ci/pick-services.sh" "$DEP"'
exit $fail
