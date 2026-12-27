#!/usr/bin/env bash
# Kiểm bản render của chart cinema-service (values chung + môi trường). In OK/SAI; có SAI thì exit 1.
set -u
D=$(cd "$(dirname "$0")" && pwd)
ENV=${ENV:-k3d}
SECRETS=${SECRETS:-$D/../../cinema-infra/secrets/$ENV.env}
# gcp: tên miền lấy từ values (còn DOMAIN hay đã điền tên thật đều kiểm được).
DOM=$(grep -ho 'admin\.[A-Za-z0-9.-]*' "$D/values/gcp/core-api.yaml" | head -1); DOM=${DOM#admin.}
# Kỳ vọng theo môi trường: HPA booking/realtime, số bản core/paymock, host, toleration rời nút chết.
case $ENV in
  k3d) B_MIN=2 B_MAX=4 R_MIN=2 R_MAX=4 C_REP=1 P_REP=1 ADMIN=admin.cinema.localhost WILD='*.cinema.localhost' PAYH=pay.cinema.localhost TOL=0 ;;
  gcp) B_MIN=3 B_MAX=6 R_MIN=3 R_MAX=4 C_REP=3 P_REP=2 ADMIN=admin.$DOM WILD="*.$DOM" PAYH=pay.$DOM TOL=1 ;;
  *) echo "ENV lạ: $ENV"; exit 2 ;;
esac
fail=0
render() {
  helm template "$1" "$D/helm/cinema-service" -n cinema -f "$D/values/$1.yaml" -f "$D/values/$ENV/$1.yaml" \
    --set image.repository="cinema/$1" --set image.tag=dev 2>&1
}
deployment_of() { awk '/^kind: Deployment/{f=1; next} /^---/{f=0} f' <<< "$1"; }
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }

B=$(render booking-service); R=$(render realtime-gateway); C=$(render core-api); P=$(render payment-mock)

check "booking-service: có HPA min $B_MIN / max $B_MAX" 'grep -q "kind: HorizontalPodAutoscaler" <<< "$B" && grep -q "minReplicas: $B_MIN" <<< "$B" && grep -q "maxReplicas: $B_MAX" <<< "$B"'
check "booking-service: Deployment không đặt replicas (để HPA giữ số bản)" '! deployment_of "$B" | grep -q "^  replicas:"'
check "realtime-gateway: có HPA min $R_MIN / max $R_MAX, Deployment không đặt replicas" 'grep -q "minReplicas: $R_MIN" <<< "$R" && grep -q "maxReplicas: $R_MAX" <<< "$R" && ! deployment_of "$R" | grep -q "^  replicas:"'
check "core-api: replicas $C_REP, không HPA" 'deployment_of "$C" | grep -q "^  replicas: $C_REP$" && ! grep -q HorizontalPodAutoscaler <<< "$C"'
check "payment-mock: replicas $P_REP, không HPA" 'deployment_of "$P" | grep -q "^  replicas: $P_REP$" && ! grep -q HorizontalPodAutoscaler <<< "$P"'
for s in B R C P; do
  check "$s: pod có annotation checksum/config" 'grep -q "checksum/config:" <<< "${!s}"'
  check "$s: xuất histogram độ trễ HTTP (p50/p95/p99 trên Grafana)" 'grep -qE "[\"'"'"']\[http.server.requests\][\"'"'"']: true" <<< "${!s}"'
  check "$s: pod cho Alloy thu metric /actuator/prometheus" 'grep -q "prometheus.io/scrape: \"true\"" <<< "${!s}" && grep -q "prometheus.io/path: /actuator/prometheus" <<< "${!s}"'
done
check "booking-service: ingress /api/v1/booking trên $ADMIN + $WILD" 'grep -q "path: /api/v1/booking" <<< "$B" && grep -qF "host: \"$ADMIN\"" <<< "$B" && grep -qF "host: \"$WILD\"" <<< "$B"'
check "realtime-gateway: ingress /ws" 'grep -q "path: /ws" <<< "$R"'
check "payment-mock: ingress trên $PAYH" 'grep -qF "host: \"$PAYH\"" <<< "$P"'
check "payment-mock: ingress chỉ mở /pay, /api/payments, /admin, /assets (không / ⇒ không lộ /actuator, /internal)" '[ "$(grep -o -- "- path: /.*$" <<< "$P" | sort | tr "\n" " ")" = "- path: /admin - path: /api/payments - path: /assets - path: /pay " ]'
check "payment-mock: trang nút vặn sự cố có đường về quản trị nền tảng" 'grep -qE "^ *platform-base-url: https?://platform\." <<< "$P"'
check "payment-mock: nút vặn sự cố bật ở $ENV (chế độ thí nghiệm)" 'grep -q "^ *chaos-enabled: true$" <<< "$P"'
check "payment-mock: values chung không bật nút vặn sự cố" '! grep -q "chaos-enabled: *[^f ]" "$D/values/payment-mock.yaml"'
for s in B R C P; do
  check "$s: NetworkPolicy cho Alloy (namespace monitoring) thu metric" 'grep -A3 "namespaceSelector" <<< "${!s}" | grep -q "kubernetes.io/metadata.name: monitoring"'
done
for s in B C P; do
  check "$s: JDBC có socketTimeout (không treo tới ~15 phút khi Postgres chính chết)" '! grep "jdbc:postgresql://" <<< "${!s}" | grep -qv "socketTimeout="'
done
check "core-api: mount cả private.pem" 'grep -q "key: private.pem" <<< "$C"'
check "booking-service: chỉ mount public.pem" 'grep -q "key: public.pem" <<< "$B" && ! grep -q "key: private.pem" <<< "$B"'
for s in B R C P; do
  if [ $TOL = 1 ]; then
    check "$s: rời nút chết sau 30 giây" 'grep -q "tolerationSeconds: 30" <<< "${!s}"'
  else
    check "$s: không đặt toleration riêng" '! grep -q "tolerationSeconds" <<< "${!s}"'
  fi
done
leak=0
if [ -f "$SECRETS" ]; then
  while IFS= read -r line; do
    val=${line#*=}; key=${line%%=*}; key=${key#*.}
    case $line in \#*|*.@type=*) continue ;; esac
    # Chỉ so khóa mang tính bí mật (tên đăng nhập, email quản trị không tính).
    case $key in password|*PASSWORD*|*TOKEN*|*SECRET*) ;; *) continue ;; esac
    [ "${val#@}" != "$val" ] && continue
    # Giá trị rỗng khớp mọi chuỗi ⇒ báo rò nhầm.
    [ -n "$val" ] || continue
    grep -qF -- "$val" <<< "$B$R$C$P" && leak=1
  done < "$SECRETS"
  check "không bản render nào chứa giá trị bí mật" '[ $leak = 0 ]'
else
  # Không có file thì không kiểm được: báo bỏ qua thay vì OK rỗng.
  echo "BỎ QUA không bản render nào chứa giá trị bí mật (thiếu $SECRETS)"
fi
# Điền miền nửa chừng: host đúng nhưng return URL, ingress khác còn DOMAIN thì lên cụm mới vỡ.
if [ $ENV = gcp ] && [ "$DOM" != DOMAIN ]; then
  check "gcp: đã điền miền thì không file values nào còn DOMAIN" '! grep -rq DOMAIN "$D/values/gcp"'
fi
exit $fail
