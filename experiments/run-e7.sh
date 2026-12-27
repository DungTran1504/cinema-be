#!/usr/bin/env bash
# E7: thanh toán hỗn loạn qua 6 pha, chờ hệ thống tự ổn định rồi kiểm. In "E7 PASS" hoặc "E7 FAIL: <lý do>".
# Mất khoảng 40 phút (pha trễ webhook 16 phút).
set -euo pipefail
source "$(dirname "$0")/lib/env.sh"
TS=$(stamp); RAW="$DOCS/experiments/raw"; mkdir -p "$RAW"
TMP=$(mktemp -d)
# Đường nối rớt giữa chừng thì sự cố còn bật trên cổng thanh toán: phải nói ra.
trap 'rm -rf "$TMP"; "$EXP/lib/chaos.sh" reset >/dev/null 2>&1 || echo "CHƯA tắt được sự cố ở cổng thanh toán: mở lại đường hầm rồi chạy TARGET=$TARGET chaos.sh reset" >&2' EXIT
reasons=()
PHASES=(
  'duplicate|{"duplicateCount":3}'
  'delay16m|{"webhookDelayMs":960000}'
  'drop|{"dropWebhook":true}'
  'badsig|{"badSignature":true}'
  'outoforder|{"outOfOrder":true}'
  'fail50|{"failureRatePct":50}'
)

"$EXP/lib/check-invariants.sh" --save-restarts "$TMP/restarts"
shows=()
for p in "${PHASES[@]}"; do
  name=${p%%|*}; cfg=${p#*|}
  # Mỗi pha một suất riêng để ghế không cạn trước pha sau.
  "$EXP/lib/seed.sh" --room big > "$TMP/seed-$name.json"
  shows+=("$(jq -r .showtimeId "$TMP/seed-$name.json")")
  # Gán riêng: đặt trong echo thì mã lỗi của chaos.sh bị nuốt, pha chạy mà không có sự cố.
  chaos=$("$EXP/lib/chaos.sh" set "$cfg")
  echo "== pha $name: $chaos"
  PHASE=$name k6run e7-payment-chaos.js "$TMP/seed-$name.json" "$RAW/E7-$name-$TS.json" || reasons+=("ngưỡng k6 pha $name")
done
"$EXP/lib/chaos.sh" reset >/dev/null
SHOWS=$(IFS=,; echo "${shows[*]}")

# Chờ tối đa 25 phút: hết đơn treo/chờ hoàn tiền và hết webhook chờ gửi của các suất này.
pending_sql="select
  (select count(*) from booking.orders where showtime_id = any('{$SHOWS}'::uuid[]) and status in ('PENDING_PAYMENT','PAID_NO_SEAT')),
  (select count(*) from paymock.webhook_delivery d join paymock.payment p on p.id = d.payment_id
     join booking.orders o on o.id::text = p.order_ref where o.showtime_id = any('{$SHOWS}'::uuid[]) and d.status = 'PENDING')"
for i in $(seq 1 25); do
  IFS='|' read -r orders hooks < <(psql_cinema "$pending_sql")
  echo "phút $i: đơn chưa xong=$orders, webhook chờ=$hooks"
  [ "$orders" = 0 ] && [ "$hooks" = 0 ] && break
  sleep 60
done
[ "$orders" = 0 ] || reasons+=("còn $orders đơn PENDING_PAYMENT/PAID_NO_SEAT")
[ "$hooks" = 0 ] || reasons+=("còn $hooks webhook chờ gửi")

"$EXP/lib/check-invariants.sh" --restarts-baseline "$TMP/restarts" || reasons+=("bất biến hoặc pod khởi động lại")
mismatch=$(psql_cinema "select count(*) from paymock.payment p join booking.orders o on o.id::text = p.order_ref
  where o.showtime_id = any('{$SHOWS}'::uuid[]) and ((p.status = 'SUCCESS' and o.status <> 'PAID') or (o.status = 'PAID' and p.status <> 'SUCCESS'))")
IFS='|' read -r refunded_orders refunded_payments < <(psql_cinema "select
  (select count(*) from booking.orders where showtime_id = any('{$SHOWS}'::uuid[]) and status = 'REFUNDED'),
  (select count(*) from paymock.payment p join booking.orders o on o.id::text = p.order_ref
     where o.showtime_id = any('{$SHOWS}'::uuid[]) and p.status = 'REFUNDED')")
echo "lệch SUCCESS↔PAID=$mismatch; REFUNDED: booking=$refunded_orders, paymock=$refunded_payments"
[ "$mismatch" = 0 ] || reasons+=("thanh toán SUCCESS và đơn PAID không khớp")
[ "$refunded_orders" = "$refunded_payments" ] || reasons+=("số hoàn tiền hai bên lệch")

echo "== theo trạng thái đơn"
psql_cinema "select status, count(*) from booking.orders where showtime_id = any('{$SHOWS}'::uuid[]) group by 1 order by 1" | tee "$RAW/E7-orders-$TS.txt"
# Bộ đếm webhook tính riêng từng pod ⇒ đọc từng pod (mỗi pod một cổng) rồi cộng.
port=18093
for pod in $(kubectl -n cinema get pod -l app.kubernetes.io/name=booking-service -o name); do
  kubectl -n cinema port-forward "$pod" "$port:8080" >/dev/null 2>&1 & PF=$!
  for _ in $(seq 1 20); do curl -sf "localhost:$port/actuator/health/liveness" >/dev/null && break; sleep 0.5; done
  curl -s "localhost:$port/actuator/prometheus" | grep '^booking_webhooks_total' || true
  kill $PF 2>/dev/null || true
  port=$((port + 1))
done | awk '{split($1, a, "\""); n[a[2]] += $2} END {for (k in n) printf "booking_webhooks_total{result=\"%s\"} %d\n", k, n[k]}' \
  | sort | tee "$RAW/E7-webhooks-$TS.txt"

if [ ${#reasons[@]} -eq 0 ]; then echo "E7 PASS"; else echo "E7 FAIL: ${reasons[*]}"; exit 1; fi
