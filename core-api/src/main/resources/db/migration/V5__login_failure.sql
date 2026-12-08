-- Lần đăng nhập sai, để chặn dò mật khẩu. Không RLS: lúc đăng nhập chưa biết rạp.
create table login_failure (
    id    uuid primary key default gen_random_uuid(),
    email text        not null,
    ip    text        not null,
    at    timestamptz not null
);
create index login_failure_email_ip_idx on login_failure (email, ip, at);
create index login_failure_ip_idx on login_failure (ip, at);
create index login_failure_at_idx on login_failure (at);
