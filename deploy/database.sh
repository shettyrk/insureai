#!/bin/sh
set -eu
export APP_DB_PASSWORD="$(cat /secrets/DATABASE_PASSWORD)"
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
\getenv app_password APP_DB_PASSWORD
create role insureai_runtime login password :'app_password' nosuperuser nobypassrls;
grant usage on schema public to insureai_runtime;
alter default privileges in schema public grant select,insert,update,delete on tables to insureai_runtime;
create extension if not exists vector;
SQL
