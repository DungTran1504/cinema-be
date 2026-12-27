#!/usr/bin/env bash
# scan.sh <endpoints.tsv> <b.json> <a-token> <out.tsv>   (env: BASE_URL, A_CINEMA_ID)
# Lượt 1: token A + X-Tenant B ⇒ phải 401/403. Lượt 2: token A, id của B trong đường dẫn/tham số/body ⇒
# không được 5xx, không được 2xx có định danh của B trong body. In số lỗi; exit 1 nếu có lỗi.
set -euo pipefail
EXP=$(cd "$(dirname "$0")/.." && pwd)
endpoints=$1; B=$2; TOKEN=$3; OUT=$4
BASE=${BASE_URL:-http://admin.cinema.localhost:8088}
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
b() { jq -r ".$1" "$B"; }
jq -r '.identifiers[]' "$B" > "$TMP/ids.txt"

# Đối chứng: token A phải đọc được dữ liệu của chính A, nếu không mọi 401/403 bên dưới đều vô nghĩa.
A_CINEMA_ID=${A_CINEMA_ID:?A_CINEMA_ID}
code=$(curl -s -o "$TMP/own" -w '%{http_code}' -H "Authorization: Bearer $TOKEN" "$BASE/api/v1/core/admin/cinemas" || true)
if [ "${code:-0}" -lt 200 ] || [ "$code" -ge 300 ] || ! grep -qF "$A_CINEMA_ID" "$TMP/own"; then
  echo "đối chứng hỏng: token A đọc /api/v1/core/admin/cinemas được mã $code, không thấy rạp A — dừng quét" >&2
  exit 1
fi

fill() { # thay biến đường dẫn theo đoạn đứng ngay trước nó
  local p=$1 out="" prev="" seg v
  local IFS=/
  for seg in $p; do
    [ -z "$seg" ] && continue
    case $seg in
      \{*\})
        case $prev in
          tenants) v=$(b tenantId) ;; cinemas) v=$(b cinemaId) ;; rooms) v=$(b roomId) ;;
          movies) v=$(b movieId) ;; showtimes) v=$(b showtimeId) ;; holds) v=$(b holdId) ;;
          orders) v=$(b orderId) ;; seats) v=$(b seatId) ;; staff|owners) v=$(b staffId) ;; media) v=$(b mediaId) ;;
          *) echo "biến đường dẫn chưa ánh xạ: $p" >&2; return 1 ;;
        esac
        out="$out/$v" ;;
      *) out="$out/$seg" ;;
    esac
    prev=$seg
  done
  printf '%s' "$out"
}

body_for() { # body mẫu theo "METHOD pattern", thay {khóa} bằng giá trị của B
  local raw
  raw=$(jq -c --arg k "$1 $2" '.[$k] // {}' "$EXP/e8/bodies.json")
  for k in tenantId slug cinemaId roomId movieId showtimeId holdId seatId orderId staffId mediaId qr orderCode date; do
    raw=${raw//\{$k\}/$(b $k)}
  done
  printf '%s' "$raw"
}

errors=0; total=0
printf 'method\tpattern\tlượt\tmã\tkết_luận\n' > "$OUT"
while IFS=$'\t' read -r method pattern; do
  url=$(fill "$pattern") || { errors=$((errors + 1)); continue; }
  [ "$method" = GET ] && url="$url?cinemaId=$(b cinemaId)&showtimeId=$(b showtimeId)&date=$(b date)"
  args=(-s -o "$TMP/body" -w '%{http_code}' -X "$method" -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json')
  sent=""
  [ "$method" != GET ] && [ "$method" != DELETE ] && sent=$(body_for "$method" "$pattern") && args+=(--data "$sent")
  # Id do chính A gửi trong body được trả lại (vd {"id":…,"ok":false}) không phải lộ dữ liệu.
  while IFS= read -r id; do case $sent in *"$id"*) ;; *) printf '%s\n' "$id" ;; esac; done < "$TMP/ids.txt" > "$TMP/leak-ids.txt"
  for pass in 1 2; do
    extra=()
    [ $pass = 1 ] && extra=(-H "X-Tenant: $(b slug)")
    code=$(curl "${args[@]}" "${extra[@]+"${extra[@]}"}" "$BASE$url" || true)
    verdict=ok
    if [ $pass = 1 ]; then
      case $code in 401|403) ;; *) verdict="LỖI: mong 401/403" ;; esac
    else
      if [ "$code" -ge 500 ]; then verdict="LỖI: 5xx"
      elif [ "$code" -ge 200 ] && [ "$code" -lt 300 ] && grep -qF -f "$TMP/leak-ids.txt" "$TMP/body"; then verdict="LỖI: lộ dữ liệu rạp B"
      fi
    fi
    [ "$verdict" = ok ] || errors=$((errors + 1))
    total=$((total + 1))
    printf '%s\t%s\t%s\t%s\t%s\n' "$method" "$pattern" "$pass" "$code" "$verdict" >> "$OUT"
  done
done < "$endpoints"
echo "Quét $(wc -l < "$endpoints" | tr -d ' ') endpoint × 2 lượt ($total request): $errors lỗi"
[ "$errors" = 0 ]
