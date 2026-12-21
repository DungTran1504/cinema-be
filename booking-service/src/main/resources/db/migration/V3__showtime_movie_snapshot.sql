-- Thông tin phim chụp lúc mở bán cho màn vé; suất mở trước bản vá để null.
alter table showtime_state
    add column format     text,
    add column language   text,
    add column age_rating text,
    add column poster_url text;
