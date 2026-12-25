-- Số phiên bản để hai người cùng sửa không đè nhau. Giữ default để bản core-api cũ còn chạy lúc cập nhật cuốn chiếu.
alter table room add column version int not null default 0;
alter table movie add column version int not null default 0;
create index showtime_tenant_start_idx on showtime (tenant_id, starts_at);
