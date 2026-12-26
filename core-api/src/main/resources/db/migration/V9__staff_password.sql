-- Mật khẩu tạm: đăng nhập được nhưng phải đổi mới dùng tiếp. Giữ default để bản core-api cũ còn chạy lúc cập nhật cuốn chiếu.
alter table user_account
    add column must_change_password     boolean not null default false,
    add column temp_password_expires_at timestamptz,
    add column last_seen_at             timestamptz;
