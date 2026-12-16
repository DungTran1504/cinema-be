# Dùng chung cho run-*.sh. TARGET=k3d (mặc định, máy local) hoặc gcp (cụm GCP; k6 chạy trên VM4).
EXP=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
INFRA=$(cd "$EXP/../../cinema-infra" && pwd)
DOCS=$(cd "$EXP/../docs" && pwd)
TARGET=${TARGET:-k3d}

case $TARGET in
  k3d)
    want_ctx=k3d-cinema
    SECRETS="$INFRA/secrets/k3d.env"
    CORE=${CORE:-http://admin.cinema.localhost:8088}
    PAY=${PAY:-http://pay.cinema.localhost:8088}
    export BASES=${BASES:-http://127.0.0.1:8088}
    export HOST_SUFFIX=cinema.localhost
    export RETURN_URL_TEMPLATE='http://{slug}.cinema.localhost:8088/'
    ;;
  gcp)
    want_ctx=cinema-gcp
    SECRETS="$INFRA/secrets/gcp.env"
    DOMAIN=${DOMAIN:-$(grep -ho 'admin\.[a-z0-9.-]*' "$EXP/../deploy/values/gcp/core-api.yaml" | head -1 | sed 's/^admin\.//')}
    [ -n "$DOMAIN" ] && [ "$DOMAIN" != DOMAIN ] || { echo "chưa chạy cinema-infra/scripts/set-domain.sh" >&2; exit 1; }
    # Seed đi qua Cloudflare (nhẹ); k6 trên VM4 bắn thẳng NodePort 3 nút qua mạng nội bộ (spec §16).
    CORE=${CORE:-https://admin.$DOMAIN}
    PAY=${PAY:-https://pay.$DOMAIN}
    export BASES=${BASES:-http://10.10.0.11:30080,http://10.10.0.12:30080,http://10.10.0.13:30080}
    export HOST_SUFFIX=$DOMAIN
    export RETURN_URL_TEMPLATE="https://{slug}.$DOMAIN/"
    ;;
  *) echo "TARGET lạ: $TARGET (k3d|gcp)" >&2; exit 2 ;;
esac
BOOK=${BOOK:-$CORE}
# KUBE_CONTEXT còn sót trong shell (vd từ lệnh của cinema-infra) không được kéo thí nghiệm sang cụm khác.
if [ -n "${KUBE_CONTEXT:-}" ] && [ "$KUBE_CONTEXT" != "$want_ctx" ]; then
  echo "KUBE_CONTEXT=$KUBE_CONTEXT không khớp TARGET=$TARGET (cần $want_ctx): bỏ biến này hoặc đổi TARGET" >&2
  exit 2
fi
export KUBE_CONTEXT=$want_ctx

# Luôn nhắm đúng cụm của dự án, không phụ thuộc context đang chọn trên máy.
kubectl() { command kubectl --context "$KUBE_CONTEXT" "$@"; }
kv() { grep "^$1=" "$SECRETS" | cut -d= -f2-; }
PLATFORM_ADMIN_EMAIL=${PLATFORM_ADMIN_EMAIL:-$(kv core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_EMAIL)}
PLATFORM_ADMIN_PASSWORD=${PLATFORM_ADMIN_PASSWORD:-$(kv core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD)}
PAYMOCK_ADMIN_USER=${PAYMOCK_ADMIN_USER:-$(kv paymock-admin.PAYMOCK_ADMIN_USER)}
PAYMOCK_ADMIN_PASSWORD=${PAYMOCK_ADMIN_PASSWORD:-$(kv paymock-admin.PAYMOCK_ADMIN_PASSWORD)}

pg_primary() { kubectl -n cinema get pod -l cnpg.io/cluster=cinema-pg,cnpg.io/instanceRole=primary -o jsonpath='{.items[0].metadata.name}'; }
# psql_cinema "<sql>" hoặc psql_cinema < file.sql — chạy bằng superuser trên bản chính, in dạng a|b.
psql_cinema() {
  if [ $# -gt 0 ]; then kubectl -n cinema exec -i "$(pg_primary)" -c postgres -- psql -U postgres -d cinema -v ON_ERROR_STOP=1 -tAc "$1"
  else kubectl -n cinema exec -i "$(pg_primary)" -c postgres -- psql -U postgres -d cinema -v ON_ERROR_STOP=1 -tA; fi
}
stamp() { date +%Y%m%d-%H%M; }
SSH_VM4=${SSH_VM4:-$INFRA/gcp/ssh.sh}

# k6run <script.js> <seed.json> <summary.json> [csv-out] [-- tham số k6 thêm]
# k3d: chạy k6 tại máy. gcp: chép kịch bản + seed lên VM4, chạy ở đó, chép tóm tắt/CSV/log về.
# Log k6 (gồm dòng "PAID <id>") ghi vào <summary>.log.
k6run() {
  local script=$1 seed=$2 summary=$3 csv=${4:-}; shift 4 2>/dev/null || shift $#
  [ "${1:-}" = -- ] && shift
  local envs=()
  for v in BASES HOST_SUFFIX RETURN_URL_TEMPLATE HTTP_TIMEOUT RATE DURATION_S PAY_RATIO START_RATE MAX_RATE RAMP_S DURATION PHASE; do
    [ -n "${!v:-}" ] && envs+=(-e "$v=${!v}")
  done
  if [ "$TARGET" = k3d ]; then
    k6 run --summary-export "$summary" ${csv:+--out "csv=$csv"} -e SEED="$seed" ${envs[@]+"${envs[@]}"} "$@" "$EXP/k6/$script" 2> "$summary.log"
    return
  fi
  local run="exp-$(date +%s)-$RANDOM" rc=0
  tar -C "$EXP" -czf - k6 | "$SSH_VM4" cinema-ops "mkdir -p ~/$run/out && tar xzf - -C ~/$run" >/dev/null
  # k6 mở file tương đối theo thư mục của kịch bản (k6/), không theo thư mục đang đứng.
  "$SSH_VM4" cinema-ops "cat > ~/$run/k6/seed.json" < "$seed" >/dev/null
  local remote="cd ~/$run && k6 run --summary-export out/summary.json ${csv:+--out csv=out/k6.csv.gz} -e SEED=seed.json"
  local a; for a in ${envs[@]+"${envs[@]}"} "$@"; do remote+=" $(printf '%q' "$a")"; done
  remote+=" k6/$script 2> out/k6.log"
  "$SSH_VM4" cinema-ops "$remote" < /dev/null || rc=$?
  "$SSH_VM4" cinema-ops "cat ~/$run/out/summary.json" < /dev/null > "$summary" || true
  "$SSH_VM4" cinema-ops "cat ~/$run/out/k6.log" < /dev/null > "$summary.log" || true
  [ -n "$csv" ] && { "$SSH_VM4" cinema-ops "cat ~/$run/out/k6.csv.gz" < /dev/null > "$csv" || true; }
  "$SSH_VM4" cinema-ops "rm -rf ~/$run" < /dev/null >/dev/null || true
  return $rc
}
