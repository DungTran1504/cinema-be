-- Phim ngừng chiếu: suất chỉ còn bán ở quầy.
alter table showtime_state add column online_sales boolean not null default true;
