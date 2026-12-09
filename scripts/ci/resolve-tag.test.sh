#!/usr/bin/env bash
# Test resolve-tag.sh với curl giả (GHCR) và repo git tạm.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
G="$TMP/repo"; git init -q "$G"
c() { git -C "$G" -c user.email=t@t -c user.name=t commit -q --allow-empty -m "$1"; git -C "$G" rev-parse --short=12 HEAD; }
c1=$(c c1); c2=$(c c2); c3=$(c c3)
cat > "$TMP/curl" <<'STUB'
#!/bin/bash
case "$*" in
  *ghcr.io/token*) echo '{"token":"t0k"}' ;;
  *tags/list*) [ -n "${FAKE_TAGS:-}" ] && printf '{"name":"x","tags":%s}\n' "$FAKE_TAGS" || { echo '{"errors":[{"code":"NAME_UNKNOWN"}]}'; exit 22; } ;;
esac
STUB
chmod +x "$TMP/curl"
fail=0
run() { (cd "$G" && PATH="$TMP:$PATH" OWNER=o TOKEN=x "$@" bash "$DIR/resolve-tag.sh" core-api 2>&1); }
check() { if [ "$2" = "$3" ]; then echo "OK   $1"; else echo "SAI  $1: muốn '$3', nhận '$2'"; fail=1; fi; }
check "để trống ⇒ image mới nhất có trong lịch sử main" "$(run env FAKE_TAGS="[\"$c1\",\"$c2\",\"dev\"]" TAG=)" "$c2"
check "tag chỉ định có trên GHCR ⇒ dùng (kể cả cũ hơn để quay về)" "$(run env FAKE_TAGS="[\"$c1\",\"$c2\"]" TAG="$c1")" "$c1"
out=$(run env FAKE_TAGS="[\"$c1\"]" TAG="$c3"); rc=$?
check "tag chỉ định không có trên GHCR ⇒ lỗi" "$rc:$(grep -c 'không có image' <<< "$out")" "1:1"
out=$(run env FAKE_TAGS= TAG=); rc=$?
check "service chưa có image nào ⇒ lỗi" "$rc:$(grep -c 'chưa có image' <<< "$out")" "1:1"
exit $fail
