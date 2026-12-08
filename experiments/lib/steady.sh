# Hàm dùng chung cho thí nghiệm tải đều (source sau env.sh).

# paid_lost <k6-log> — số đơn k6 đã thấy PAID nhưng DB giờ không còn PAID (phải = 0: không mất đơn đã trả).
paid_lost() {
  local ids total ok
  ids=$(grep -o 'PAID [0-9a-f-]\{36\}' "$1" | awk '{print $2}' | sort -u)
  total=$(printf '%s' "$ids" | grep -c . || true)
  [ "$total" = 0 ] && { echo 0; return; }
  ok=$(printf "select count(*) from booking.orders where status = 'PAID' and id = any('{%s}'::uuid[]);\n" \
    "$(printf '%s' "$ids" | paste -sd, -)" | psql_cinema)
  echo $((total - ok))
}

# k6_metric <summary.json> <metric> [count|rate|value] — đọc chỉ số từ --summary-export (thiếu ⇒ 0).
k6_metric() { jq -r --arg m "$2" --arg f "${3:-count}" '.metrics[$m][$f] // 0' "$1"; }

# image_of <service> → in "<registry>|<tag>" của image đang chạy (registry rỗng = image local cinema/<service>).
image_of() {
  local img repo tag
  img=$(kubectl -n cinema get deploy "$1" -o jsonpath='{.spec.template.spec.containers[0].image}')
  repo=${img%:*}; tag=${img##*:}
  if [ "$repo" = "cinema/$1" ]; then echo "|$tag"; else echo "${repo%/cinema-$1}|$tag"; fi
}

# at <giây-từ-mốc> <mốc-epoch> — ngủ tới thời điểm mốc + giây.
at() { local now; now=$(date +%s); [ $(($2 + $1)) -gt "$now" ] && sleep $(($2 + $1 - now)); return 0; }

# bases_without <cinema-node-N> — NodePort của hai nút còn lại (k6 không bắn vào nút bị tắt/cô lập).
bases_without() {
  local i out=""
  for i in 1 2 3; do [ "cinema-node-$i" = "$1" ] || out="$out,http://10.10.0.1$i:30080"; done
  echo "${out#,}"
}

# restart_map — {uid pod: tổng restartCount} của namespace cinema.
restart_map() {
  kubectl -n cinema get pods -o json \
    | jq '[.items[] | {key: .metadata.uid, value: ([.status.containerStatuses[]?.restartCount] | add // 0)}] | from_entries'
}

# restart_increase <before.json> <after.json> — tổng số lần khởi động lại thêm của các pod có từ trước
# (pod tạo mới/biến mất do HPA hay thí nghiệm không tính).
restart_increase() {
  jq -n --slurpfile b "$1" --slurpfile a "$2" \
    '[$b[0] | to_entries[] | select($a[0][.key] != null) | ($a[0][.key] - .value) | if . > 0 then . else 0 end] | add // 0'
}

# cpu_peak_in <file "epoch cpu%"> <từ> <đến> — CPU cao nhất trong [từ, đến]; rỗng nếu không có mẫu.
cpu_peak_in() { awk -v a="$2" -v b="$3" '$1 >= a && $1 <= b && (n++ == 0 || $2 > m) {m = $2} END {if (n) print m}' "$1"; }
