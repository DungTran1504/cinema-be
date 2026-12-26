-- Đơn còn nợ tiền khách: số đếm ở menu quản trị, job hoàn tiền và chỉ số giám sát đều hỏi liên tục.
create index orders_owed_idx on orders (cinema_id) where status in ('PAID_NO_SEAT', 'REFUND_PENDING');
