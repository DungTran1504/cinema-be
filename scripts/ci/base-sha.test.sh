#!/usr/bin/env bash
# Test base-sha.sh với gh giả.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/gh" <<'STUB'
#!/bin/bash
echo "$@" > "$GH_ARGS"
[ "${FAKE_GH_FAIL:-0}" = 1 ] && exit 1
echo "$FAKE_SHA"
STUB
chmod +x "$TMP/gh"
fail=0
check() { if [ "$2" = "$3" ]; then echo "OK   $1"; else echo "SAI  $1: muốn '$3', nhận '$2'"; fail=1; fi; }
run() { PATH="$TMP:$PATH" GH_ARGS="$TMP/args" GITHUB_REPOSITORY=o/cinema-be BRANCH=main "$@" bash "$DIR/base-sha.sh" 2>/dev/null; }
check "PR ⇒ base của PR" "$(run env EVENT=pull_request PR_BASE=pr123 FAKE_SHA=x)" pr123
check "push ⇒ SHA lần chạy thành công gần nhất" "$(run env EVENT=push FAKE_SHA=good456)" good456
args=$(cat "$TMP/args" 2>/dev/null)
case $args in *status=success*branch=main*|*branch=main*status=success*) echo "OK   hỏi đúng lần chạy thành công trên main" ;; *) echo "SAI  tham số gh: $args"; fail=1 ;; esac
check "gh lỗi ⇒ rỗng (build cả 4)" "$(run env EVENT=push FAKE_GH_FAIL=1)" ""
check "chưa có lần thành công ⇒ rỗng" "$(run env EVENT=push FAKE_SHA=)" ""
exit $fail
