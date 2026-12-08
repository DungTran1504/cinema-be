create table movie (
    id               uuid primary key,
    tenant_id        uuid        not null,
    title            text        not null,
    duration_minutes int         not null,
    age_rating       text        not null,
    genres           text[]      not null default '{}',
    language         text,
    description      text,
    director         text,
    cast_names       text,
    poster_url       text,
    release_date     date,
    status           text        not null default 'COMING_SOON',
    created_at       timestamptz not null default now()
);

create table showtime (
    id             uuid primary key,
    tenant_id      uuid        not null,
    cinema_id      uuid        not null references cinema (id),
    room_id        uuid        not null references room (id),
    movie_id       uuid        not null references movie (id),
    starts_at      timestamptz not null,
    ends_at        timestamptz not null,
    format         text        not null,
    language       text        not null,
    status         text        not null default 'DRAFT',
    price_normal   bigint      not null,
    price_vip      bigint      not null,
    price_couple   bigint      not null,
    sales_close_at timestamptz not null,
    created_at     timestamptz not null default now(),
    constraint showtime_no_overlap exclude using gist (room_id with =, tstzrange(starts_at, ends_at) with &&)
        where (status <> 'CANCELLED')
);
create index showtime_cinema_start_idx on showtime (cinema_id, starts_at);

alter table movie enable row level security;
alter table showtime enable row level security;
create policy tenant_isolation on movie using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
create policy tenant_isolation on showtime using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
