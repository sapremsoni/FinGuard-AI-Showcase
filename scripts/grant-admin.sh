#!/bin/sh
set -eu
if [ "$#" -ne 1 ]; then
    printf 'Usage: %s registered-email\n' "$0" >&2
    exit 2
fi
cd "$(dirname "$0")/.."
result=$(
    docker compose exec -T postgres sh -ec '
        exec psql -XqAt -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v email="$1"
    ' sh "$1" <<'SQL'
WITH target AS (
    SELECT id FROM users WHERE email = lower(trim(:'email'))
), granted AS (
    INSERT INTO user_roles (user_id, role)
    SELECT id, 'ADMIN' FROM target
    ON CONFLICT DO NOTHING
)
SELECT count(*) FROM target;
SQL
)
if [ "$result" != "1" ]; then
    printf '%s\n' 'No registered account matches that email.' >&2
    exit 1
fi
printf '%s\n' 'Administrator role granted to the registered account.'
