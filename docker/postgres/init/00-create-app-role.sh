#!/bin/bash
set -euo pipefail

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  --set=ON_ERROR_STOP=1 <<'SQL'
CREATE ROLE uhims_app LOGIN;
CREATE ROLE anon NOLOGIN;
CREATE ROLE authenticated NOLOGIN;
CREATE ROLE service_role NOLOGIN;

-- Emulate the permissive object defaults commonly found in Supabase projects.
ALTER DEFAULT PRIVILEGES IN SCHEMA public
  GRANT ALL ON TABLES TO anon, authenticated, service_role;
ALTER DEFAULT PRIVILEGES IN SCHEMA public
  GRANT ALL ON SEQUENCES TO anon, authenticated, service_role;
ALTER DEFAULT PRIVILEGES IN SCHEMA public
  GRANT ALL ON FUNCTIONS TO anon, authenticated, service_role;
SQL

# Set the runtime app role password from the local environment. The value is
# supplied via UHIMS_DB_PASSWORD (kept in sync with UHIMS_APP_DB_PASSWORD in .env)
# and is never hardcoded in this repository.
PGPASSWORD="${UHIMS_DB_PASSWORD:?Set UHIMS_DB_PASSWORD in .env}" psql \
  --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  --set=ON_ERROR_STOP=1 \
  -v app_password="${UHIMS_DB_PASSWORD}" \
  -c "ALTER ROLE uhims_app WITH PASSWORD :'app_password';"
