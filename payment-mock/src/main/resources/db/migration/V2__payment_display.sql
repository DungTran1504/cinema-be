-- Chỉ để hiện trên trang cổng: mã đơn ngắn và nội dung (vd "Vé xem phim · 2 ghế").
alter table payment
    add column order_code  text,
    add column description text;
