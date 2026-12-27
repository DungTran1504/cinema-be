-- Trang nền tảng đếm xuyên rạp một tháng đơn và 24 giờ thanh toán, hỏi lại mỗi phút: không quét cả bảng.
create index orders_paid_idx on orders (paid_at) where status = 'PAID';
create index payment_created_idx on payment (created_at);
