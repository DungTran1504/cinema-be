CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE ROLE cinema_owner LOGIN PASSWORD 'owner';
CREATE ROLE core_app LOGIN PASSWORD 'core';
CREATE ROLE booking_app LOGIN PASSWORD 'booking';
CREATE ROLE booking_jobs LOGIN PASSWORD 'jobs' BYPASSRLS;
CREATE ROLE paymock_app LOGIN PASSWORD 'paymock';

CREATE SCHEMA core AUTHORIZATION cinema_owner;
CREATE SCHEMA booking AUTHORIZATION cinema_owner;
CREATE SCHEMA paymock AUTHORIZATION cinema_owner;

GRANT USAGE ON SCHEMA core TO core_app;
GRANT USAGE ON SCHEMA booking TO booking_app, booking_jobs;
GRANT USAGE ON SCHEMA paymock TO paymock_app;

ALTER DEFAULT PRIVILEGES FOR ROLE cinema_owner IN SCHEMA core GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO core_app;
ALTER DEFAULT PRIVILEGES FOR ROLE cinema_owner IN SCHEMA core GRANT USAGE, SELECT ON SEQUENCES TO core_app;
ALTER DEFAULT PRIVILEGES FOR ROLE cinema_owner IN SCHEMA booking GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO booking_app;
ALTER DEFAULT PRIVILEGES FOR ROLE cinema_owner IN SCHEMA booking GRANT SELECT ON TABLES TO booking_jobs;
ALTER DEFAULT PRIVILEGES FOR ROLE cinema_owner IN SCHEMA booking GRANT USAGE, SELECT ON SEQUENCES TO booking_app, booking_jobs;
ALTER DEFAULT PRIVILEGES FOR ROLE cinema_owner IN SCHEMA paymock GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO paymock_app;
ALTER DEFAULT PRIVILEGES FOR ROLE cinema_owner IN SCHEMA paymock GRANT USAGE, SELECT ON SEQUENCES TO paymock_app;

ALTER ROLE cinema_owner SET search_path = core, booking, paymock, public;
ALTER ROLE core_app SET search_path = core, public;
ALTER ROLE booking_app SET search_path = booking, public;
ALTER ROLE booking_jobs SET search_path = booking, public;
ALTER ROLE paymock_app SET search_path = paymock, public;
