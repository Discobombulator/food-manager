#!/bin/sh
set -eu

export PGPASSWORD="$DB_ADMIN_PASSWORD"

psql -v ON_ERROR_STOP=1 \
  --host "$POSTGRES_HOST" \
  --username "$POSTGRES_USER" \
  --dbname postgres \
  --set=food_manager_password="$DB_PASSWORD" \
  --set=autentigo_password="$AUTENTIGO_DB_PASSWORD" \
  --set=rajtigo_password="$RAJTIGO_DB_PASSWORD" <<'SQL'
SELECT format('CREATE ROLE food_manager LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD %L', :'food_manager_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'food_manager')
\gexec
ALTER ROLE food_manager LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'food_manager_password';

SELECT format('CREATE DATABASE food_manager OWNER food_manager')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'food_manager')
\gexec
ALTER DATABASE food_manager OWNER TO food_manager;

SELECT format('CREATE ROLE autentigo LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD %L', :'autentigo_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'autentigo')
\gexec
ALTER ROLE autentigo LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'autentigo_password';

SELECT format('CREATE DATABASE autentigo OWNER autentigo')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'autentigo')
\gexec
ALTER DATABASE autentigo OWNER TO autentigo;

SELECT format('CREATE ROLE rajtigo LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD %L', :'rajtigo_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'rajtigo')
\gexec
ALTER ROLE rajtigo LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'rajtigo_password';

SELECT format('CREATE DATABASE rajtigo OWNER rajtigo')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'rajtigo')
\gexec
ALTER DATABASE rajtigo OWNER TO rajtigo;
SQL
