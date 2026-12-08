create table cinema (
    id            uuid primary key,
    tenant_id     uuid        not null references tenant (id),
    name          text        not null,
    address       text,
    opening_hours text,
    created_at    timestamptz not null default now()
);

create table room (
    id         uuid primary key,
    tenant_id  uuid        not null,
    cinema_id  uuid        not null references cinema (id),
    name       text        not null,
    rows       int         not null,
    cols       int         not null,
    row_labels text[]      not null,
    created_at timestamptz not null default now()
);

create table seat (
    id        uuid primary key,
    tenant_id uuid    not null,
    room_id   uuid    not null references room (id) on delete cascade,
    row_idx   int     not null,
    col_idx   int     not null,
    col_span  int     not null,
    seat_type text    not null,
    label     text    not null,
    broken    boolean not null default false
);
create index seat_room_idx on seat (room_id);

create table price (
    tenant_id uuid   not null,
    cinema_id uuid   not null references cinema (id),
    seat_type text   not null,
    amount    bigint not null,
    primary key (cinema_id, seat_type)
);

alter table cinema enable row level security;
alter table room enable row level security;
alter table seat enable row level security;
alter table price enable row level security;
create policy tenant_isolation on cinema using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on room using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on seat using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on price using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Chủ nền tảng cần đếm cụm của mọi rạp: hàm chạy bằng quyền chủ bảng (không bị RLS).
create function cinema_counts() returns table (tenant_id uuid, n bigint)
    language sql security definer set search_path = core as
$$ select tenant_id, count(*) from cinema group by tenant_id $$;
revoke all on function cinema_counts() from public;
grant execute on function cinema_counts() to core_app;
