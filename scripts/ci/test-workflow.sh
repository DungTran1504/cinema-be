#!/usr/bin/env bash
# Kiểm tĩnh ci.yml (actionlint kiểm cú pháp riêng): push không xếp hàng chung, base đúng, deploy có giới hạn.
set -u
W=$(cd "$(dirname "$0")/../.." && pwd)/.github/workflows/ci.yml
fail=0
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }
check "push không chung một nhóm concurrency (runner Mac tắt không chặn push sau)" 'grep -A1 "^concurrency:" "$W" | grep -q "github.run_id"'
check "changes đọc quyền actions để tìm lần chạy thành công" 'grep -q "actions: read" "$W"'
check "BASE lấy từ scripts/ci/base-sha.sh" 'grep -q "scripts/ci/base-sha.sh" "$W"'
check "job deploy có timeout-minutes" 'awk "/^  deploy:/{on=1} on && /timeout-minutes:/{f=1} END{exit !f}" "$W"'
check "job deploy lấy đủ lịch sử git (chặn ghi đè bản mới hơn)" 'awk "/^  deploy:/{on=1} on && /fetch-depth: 0/{f=1} END{exit !f}" "$W"'
exit $fail
