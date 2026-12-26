-- Người và lúc sửa giá gần nhất. Dòng cũ để trống; bản core-api cũ còn chạy lúc cập nhật cuốn chiếu cũng không ghi hai cột này.
alter table price
    add column updated_at timestamptz,
    add column updated_by uuid;
