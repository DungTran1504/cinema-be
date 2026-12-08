create table merchant (
    code   text primary key,
    name   text not null,
    secret text not null
);

create table payment (
    id            text primary key,
    merchant_code text        not null references merchant (code),
    order_ref     text        not null,
    amount        bigint      not null,
    status        text        not null,
    return_url    text        not null,
    ipn_url       text        not null,
    expires_at    timestamptz not null,
    created_at    timestamptz not null,
    updated_at    timestamptz not null
);

create table webhook_delivery (
    id              uuid primary key,
    payment_id      text        not null references payment (id),
    event_id        text        not null,
    payload         text        not null,
    signature       text        not null,
    attempt         int         not null default 0,
    next_attempt_at timestamptz not null,
    status          text        not null,
    last_error      text,
    created_at      timestamptz not null
);
create index webhook_delivery_due_idx on webhook_delivery (next_attempt_at) where status = 'PENDING';

create table chaos_config (
    id               int primary key check (id = 1),
    webhook_delay_ms bigint  not null default 0,
    failure_rate_pct int     not null default 0,
    duplicate_count  int     not null default 0,
    drop_webhook     boolean not null default false,
    out_of_order     boolean not null default false,
    bad_signature    boolean not null default false
);
insert into chaos_config (id) values (1);
