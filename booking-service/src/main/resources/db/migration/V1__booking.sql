create table tenant_ref (
    id                 uuid primary key,
    slug               text not null unique,
    name               text not null,
    status             text not null,
    hold_minutes       int  not null,
    max_seats_per_hold int  not null,
    merchant_code      text unique,
    merchant_secret    text
);

create table showtime_state (
    showtime_id    uuid primary key,
    tenant_id      uuid        not null,
    cinema_id      uuid        not null,
    cinema_name    text        not null,
    room_name      text        not null,
    movie_title    text        not null,
    rows           int         not null default 0,
    cols           int         not null default 0,
    row_labels     text[]      not null default '{}',
    starts_at      timestamptz not null,
    sales_close_at timestamptz not null,
    sales_status   text        not null default 'ON_SALE',
    version        bigint      not null default 0
);

create table seat_inventory (
    tenant_id       uuid        not null,
    showtime_id     uuid        not null references showtime_state (showtime_id),
    seat_id         uuid        not null,
    seat_label      text        not null,
    seat_type       text        not null,
    row_idx         int         not null default 0,
    col_idx         int         not null default 0,
    col_span        int         not null default 1,
    price           bigint      not null,
    status          text        not null,
    held_by         text,
    hold_id         uuid,
    hold_expires_at timestamptz,
    updated_at      timestamptz not null default now(),
    primary key (showtime_id, seat_id)
);
create index seat_inventory_hold_idx on seat_inventory (hold_id);
create index seat_inventory_expiry_idx on seat_inventory (hold_expires_at) where status = 'HELD';

create table hold (
    id         uuid primary key,
    tenant_id  uuid        not null,
    showtime_id uuid       not null,
    owner_type text        not null,
    owner_ref  uuid,
    token_hash text,
    status     text        not null,
    expires_at timestamptz not null,
    created_at timestamptz not null
);

create table orders (
    id                 uuid primary key,
    tenant_id          uuid        not null,
    code               text        not null,
    showtime_id        uuid        not null,
    cinema_id          uuid        not null,
    hold_id            uuid,
    channel            text        not null,
    status             text        not null,
    amount             bigint      not null,
    customer_name      text,
    phone              text,
    phone_normalized   text,
    email              text,
    payment_method     text        not null,
    payment_expires_at timestamptz,
    paid_at            timestamptz,
    created_by         uuid,
    created_at         timestamptz not null,
    updated_at         timestamptz not null,
    unique (tenant_id, code)
);
create index orders_hold_idx on orders (hold_id);
create index orders_pending_idx on orders (payment_expires_at) where status = 'PENDING_PAYMENT';

create table order_seat (
    tenant_id  uuid   not null,
    order_id   uuid   not null references orders (id),
    seat_id    uuid   not null,
    seat_label text   not null,
    price      bigint not null,
    primary key (order_id, seat_id)
);

create table order_event (
    id        uuid primary key,
    tenant_id uuid        not null,
    order_id  uuid        not null references orders (id),
    status    text        not null,
    note      text,
    at        timestamptz not null
);

create table payment (
    id                  uuid primary key,
    tenant_id           uuid        not null,
    order_id            uuid        not null references orders (id),
    provider_payment_id text        not null unique,
    status              text        not null,
    amount              bigint      not null,
    pay_url             text,
    created_at          timestamptz not null
);

create table payment_event (
    event_id    text primary key,
    tenant_id   uuid        not null,
    received_at timestamptz not null,
    result      text
);

create table ticket (
    id          uuid primary key,
    tenant_id   uuid not null,
    order_id    uuid not null references orders (id),
    showtime_id uuid not null,
    seat_id     uuid not null,
    seat_label  text not null,
    status      text not null,
    used_at     timestamptz
);
create unique index ticket_one_per_seat on ticket (showtime_id, seat_id) where status <> 'VOID';
create index ticket_order_idx on ticket (order_id);

create table shedlock (
    name       varchar(64) primary key,
    lock_until timestamp    not null,
    locked_at  timestamp    not null,
    locked_by  varchar(255) not null
);

alter table showtime_state enable row level security;
alter table seat_inventory enable row level security;
alter table hold enable row level security;
alter table orders enable row level security;
alter table order_seat enable row level security;
alter table order_event enable row level security;
alter table payment enable row level security;
alter table payment_event enable row level security;
alter table ticket enable row level security;
create policy tenant_isolation on showtime_state using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on seat_inventory using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on hold using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on orders using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on order_seat using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on order_event using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on payment using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on payment_event using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on ticket using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Endpoint nội bộ chỉ biết id suất: tra rạp của suất mà không mở RLS.
create function showtime_tenant(p_showtime uuid) returns uuid
    language sql stable security definer set search_path = booking as
$$ select tenant_id from showtime_state where showtime_id = p_showtime $$;
revoke all on function showtime_tenant(uuid) from public;
grant execute on function showtime_tenant(uuid) to booking_app, booking_jobs;
