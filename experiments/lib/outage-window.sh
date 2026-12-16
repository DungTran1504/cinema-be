#!/usr/bin/env bash
# outage-window.sh <k6.csv[.gz]> [--from <epoch>] [--to <epoch>]
# Từ output CSV của k6 (--out csv=…): lỗi = http_reqs có status ≥ 500 hoặc 0 (mất kết nối).
# In: requests, errors, error_rate, first_error, last_error, window_s (= last − first, 0 nếu không lỗi).
set -euo pipefail
file=${1:?k6.csv}; shift
from=0; to=9999999999
while [ $# -gt 0 ]; do
  case $1 in --from) from=$2; shift 2 ;; --to) to=$2; shift 2 ;; *) echo "tham số lạ: $1" >&2; exit 2 ;; esac
done
gzip -cdf "$file" | awk -v from="$from" -v to="$to" '
  # k6 đặt trường có dấu phẩy trong nháy kép (vd cột error) ⇒ tách theo CSV; dòng không có nháy đi đường nhanh.
  function csv(line, f,   n, i, c, q, cur) {
    if (index(line, "\"") == 0) return split(line, f, ",")
    n = 0; cur = ""; q = 0
    for (i = 1; i <= length(line); i++) {
      c = substr(line, i, 1)
      if (q) { if (c == "\"") { if (substr(line, i + 1, 1) == "\"") { cur = cur c; i++ } else q = 0 } else cur = cur c }
      else if (c == "\"") q = 1
      else if (c == ",") { f[++n] = cur; cur = "" }
      else cur = cur c
    }
    f[++n] = cur
    return n
  }
  NR == 1 { m = csv($0, h); for (i = 1; i <= m; i++) col[h[i]] = i; next }
  { csv($0, f) }
  f[col["metric_name"]] != "http_reqs" { next }
  { t = f[col["timestamp"]] + 0; if (t < from || t > to) next
    n++; s = f[col["status"]] + 0
    if (s >= 500 || s == 0) { e++; if (first == "" || t < first) first = t; if (t > last) last = t } }
  END {
    printf "requests=%d\nerrors=%d\n", n, e
    printf "error_rate=%.5f\n", (n ? e / n : 0)
    printf "first_error=%s\nlast_error=%s\n", first, (e ? last : "")
    printf "window_s=%d\n", (e ? last - first : 0)
  }'
