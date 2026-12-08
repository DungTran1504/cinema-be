create table tenant (
    id                 uuid primary key,
    name               text        not null,
    slug               text        not null unique,
    status             text        not null default 'ACTIVE',
    logo_url           text,
    brand_color        text,
    hold_minutes       int         not null default 10,
    max_seats_per_hold int         not null default 8,
    created_at         timestamptz not null default now()
);

create table tenant_merchant (
    tenant_id     uuid primary key references tenant (id),
    merchant_code text not null unique,
    secret        text not null
);

create table user_account (
    id            uuid primary key,
    tenant_id     uuid references tenant (id),
    email         text        not null unique,
    name          text        not null,
    password_hash text        not null,
    roles         text[]      not null,
    cinema_ids    uuid[]      not null default '{}',
    active        boolean     not null default true,
    created_at    timestamptz not null default now()
);

create table refresh_token (
    id         uuid primary key,
    user_id    uuid        not null references user_account (id),
    token_hash text        not null unique,
    expires_at timestamptz not null,
    revoked_at timestamptz
);
