-- Họ token: mọi token cùng một lần đăng nhập. Token cũ mỗi cái thành một họ riêng.
-- Giữ default để bản core-api cũ còn chạy lúc cập nhật cuốn chiếu vẫn chèn được.
alter table refresh_token
    add column family_id  uuid not null default gen_random_uuid(),
    add column rotated_at timestamptz;
create index refresh_token_family_idx on refresh_token (family_id);
