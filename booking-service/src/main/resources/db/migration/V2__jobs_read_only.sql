-- booking_jobs (BYPASSRLS) chỉ quét; mọi thay đổi đi qua booking_app trong giao dịch có tenant (RLS).
REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON ALL TABLES IN SCHEMA booking FROM booking_jobs;
ALTER DEFAULT PRIVILEGES FOR ROLE cinema_owner IN SCHEMA booking REVOKE INSERT, UPDATE, DELETE ON TABLES FROM booking_jobs;
