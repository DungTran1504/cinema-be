-- Tổng quan hỏi lại 15 giây một lần.
create index orders_cinema_paid_idx on orders (cinema_id, paid_at) where status = 'PAID';
create index orders_showtime_idx on orders (showtime_id);
create index orders_cinema_no_seat_idx on orders (cinema_id, updated_at) where status in ('PAID_NO_SEAT', 'REFUNDED');
create index showtime_state_cinema_idx on showtime_state (cinema_id, starts_at);
