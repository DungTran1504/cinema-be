-- Màn Đơn hàng: danh sách theo cụm, mới nhất trước; tìm theo số điện thoại.
create index orders_cinema_created_idx on orders (cinema_id, created_at desc);
create index orders_phone_idx on orders (tenant_id, phone_normalized) where phone_normalized is not null;
