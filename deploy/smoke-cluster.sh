#!/usr/bin/env bash
# smoke-cluster.sh <k3d|gcp> — chạy scripts/smoke.sh qua ingress của cụm.
set -euo pipefail
D=$(cd "$(dirname "$0")" && pwd)
BE=$(cd "$D/.." && pwd)
case ${1:-} in
  k3d)
    web=http://admin.cinema.localhost:8088
    pay=http://pay.cinema.localhost:8088
    ;;
  gcp)
    domain=$(grep -ho 'admin\.[A-Za-z0-9.-]*' "$D/values/gcp/core-api.yaml" | head -1 | sed 's/^admin\.//')
    [ -n "$domain" ] && [ "$domain" != DOMAIN ] || { echo "chưa chạy cinema-infra/scripts/set-domain.sh" >&2; exit 1; }
    web=https://admin.$domain
    pay=https://pay.$domain
    # Cụm thật chỉ nhận trang trả về của tên miền thật; kiểm xong thì khóa rạp thử.
    export RETURN_URL_TEMPLATE="https://{slug}.$domain/" LOCK_AFTER=1
    # PW sót trong shell không được thành mật khẩu chủ rạp trên trang thật.
    unset PW
    ;;
  *) echo "dùng: smoke-cluster.sh k3d|gcp" >&2; exit 2 ;;
esac
INFRA=$(cd "$BE/../cinema-infra" && pwd)
SECRETS="$INFRA/secrets/$1.env"
val() { grep "^$1=" "$SECRETS" | cut -d= -f2-; }
# Thiếu hay rỗng thì dừng, không để smoke.sh rơi về tài khoản mẫu.
email=$(val core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_EMAIL) && password=$(val core-bootstrap.CINEMA_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD) \
  && [ -n "$email" ] && [ -n "$password" ] \
  || { echo "thiếu tài khoản quản trị nền tảng trong $SECRETS" >&2; exit 1; }
CORE=$web BOOK=$web PAY=$pay ADMIN_EMAIL=$email ADMIN_PASSWORD=$password exec "$BE/scripts/smoke.sh"
