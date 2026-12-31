-- Run by the postgres image only when the data volume is empty.
\getenv owner_password DB_OWNER_PASSWORD
\getenv app_password DB_APP_PASSWORD

-- stock_owner runs the Flyway migrations. stock_app is the one the application uses.
CREATE ROLE stock_owner LOGIN PASSWORD :'owner_password';
CREATE ROLE stock_app LOGIN PASSWORD :'app_password';

-- Every role can create temporary tables by default.
REVOKE TEMPORARY ON DATABASE :"DBNAME" FROM PUBLIC;

GRANT USAGE, CREATE ON SCHEMA public TO stock_owner;
GRANT USAGE ON SCHEMA public TO stock_app;

-- Covers the tables and sequences that stock_owner creates later. TRUNCATE is left out on purpose.
ALTER DEFAULT PRIVILEGES FOR ROLE stock_owner IN SCHEMA public
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO stock_app;
ALTER DEFAULT PRIVILEGES FOR ROLE stock_owner IN SCHEMA public
  GRANT USAGE ON SEQUENCES TO stock_app;
