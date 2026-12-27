-- Từng lần gửi webhook: giờ gửi, mã trả lời, kết quả ngắn. Không lưu thân trả lời.
alter table webhook_delivery add column tries jsonb not null default '[]';

-- Trang nút vặn hỏi 20 giao dịch mới nhất mỗi 3 giây, màn nền tảng hỏi webhook 24 giờ: không quét cả bảng.
create index payment_created_idx on payment (created_at);
create index webhook_delivery_payment_idx on webhook_delivery (payment_id);
create index webhook_delivery_created_idx on webhook_delivery (created_at);
