-- Bất biến spec §8.6; mọi giá trị phải bằng 0.
select 'double_sold_seats', count(*) from (select showtime_id, seat_id from booking.ticket where status <> 'VOID'
  group by 1, 2 having count(*) > 1) x
union all select 'paid_missing_tickets', count(*) from booking.orders o where o.status = 'PAID'
  and (select count(*) from booking.ticket t where t.order_id = o.id) <> (select count(*) from booking.order_seat s where s.order_id = o.id)
union all select 'stuck_pending', count(*) from booking.orders where status = 'PENDING_PAYMENT'
  and payment_expires_at < now() - interval '5 minutes'
union all select 'unrefunded_paid_no_seat', count(*) from booking.orders where status = 'PAID_NO_SEAT'
  and updated_at < now() - interval '5 minutes';
