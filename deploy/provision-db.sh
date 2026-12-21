#!/bin/sh
# Run once on a freshly initialized deployment database, as the container's root user.
set -eu
export MIGRATOR_PASSWORD="$(cat /run/secrets/migration_password)"
export RUNTIME_PASSWORD="$(cat /run/secrets/runtime_password)"
[ -n "$MIGRATOR_PASSWORD" ] && [ -n "$RUNTIME_PASSWORD" ]
exec psql -Xq -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" <<'SQL'
\getenv migrator_password MIGRATOR_PASSWORD
\getenv runtime_password RUNTIME_PASSWORD
BEGIN;
CREATE ROLE finguard_migrator LOGIN PASSWORD :'migrator_password';
CREATE ROLE finguard_runtime LOGIN PASSWORD :'runtime_password';
REVOKE CONNECT, TEMPORARY ON DATABASE finguard FROM PUBLIC;
GRANT CONNECT ON DATABASE finguard TO finguard_migrator, finguard_runtime;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO finguard_migrator;
GRANT USAGE ON SCHEMA public TO finguard_runtime;
ALTER DEFAULT PRIVILEGES FOR ROLE finguard_migrator IN SCHEMA public
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO finguard_runtime;
ALTER DEFAULT PRIVILEGES FOR ROLE finguard_migrator IN SCHEMA public
  GRANT USAGE, SELECT ON SEQUENCES TO finguard_runtime;
COMMIT;
SQL
