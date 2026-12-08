#!/usr/bin/env bash
# Test k6run (TARGET=gcp) với SSH giả: seed phải nằm cạnh kịch bản (k6 mở file tương đối theo thư mục kịch bản).
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/ssh" <<'STUB'
#!/bin/bash
# ssh giả: ghi lệnh, nuốt stdin, trả "{}" cho lệnh cat file kết quả.
shift; echo "$*" >> "$SSH_LOG"; cat > /dev/null; case "$*" in "cat ~/"*/out/*) echo '{}' ;; esac
STUB
chmod +x "$TMP/ssh"
echo '{"slug":"x"}' > "$TMP/seed.json"
mkdir -p "$TMP/vals/gcp"; echo 'hosts: [admin.example.vn]' > "$TMP/vals/gcp/core-api.yaml"
out=$(SSH_LOG="$TMP/log" SSH_VM4="$TMP/ssh" bash -c "
  export TARGET=gcp CORE=https://admin.example.vn DOMAIN=example.vn
  source '$DIR/env.sh'
  k6run steady.js '$TMP/seed.json' '$TMP/sum.json' '$TMP/k6.csv.gz'" 2>&1)
fail=0
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }
L=$(cat "$TMP/log" 2>/dev/null)
check "seed chép vào k6/seed.json cạnh kịch bản" 'grep -qE "cat > ~/exp-[^ ]+/k6/seed.json" <<< "$L"'
check "k6 nhận SEED=seed.json và chạy k6/steady.js" 'grep -q -- "-e SEED=seed.json" <<< "$L" && grep -q "k6/steady.js" <<< "$L"'
check "ghi CSV ra out/k6.csv.gz" 'grep -q -- "--out csv=out/k6.csv.gz" <<< "$L"'
check "dọn thư mục chạy trên VM4" 'grep -qE "rm -rf ~/exp-" <<< "$L"'
[ $fail = 0 ] || { echo "--- log"; echo "$L"; echo "--- out"; echo "$out"; }
exit $fail
