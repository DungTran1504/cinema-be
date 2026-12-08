-- Ảnh công khai (poster, logo); chỉ tra theo id nên không cần RLS.
create table media (
    id           uuid primary key,
    tenant_id    uuid        not null,
    content_type text        not null,
    bytes        bytea       not null,
    created_at   timestamptz not null default now()
);
