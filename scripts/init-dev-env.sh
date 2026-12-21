#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
umask 077

if [ ! -e .env ]; then
    postgres_password=$(python3 -c 'import secrets; print(secrets.token_hex(32))')
    ml_token=$(python3 -c 'import secrets; print(secrets.token_hex(32))')
    (
        set -C
        cat > .env <<CONFIG
POSTGRES_DB=finguard
POSTGRES_USER=finguard_app
POSTGRES_PASSWORD=$postgres_password
ML_INTERNAL_TOKEN=$ml_token
FINGUARD_BIND_ADDRESS=127.0.0.1
FINGUARD_PORT=3000
CONFIG
    )
fi

if ! grep -q '^AUTH_SIGNING_KEY=.' .env; then
    key_dir=$(mktemp -d)
    trap 'rm -rf "$key_dir"' EXIT
    openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$key_dir/private.pem" 2>/dev/null
    openssl pkcs8 -in "$key_dir/private.pem" -topk8 -nocrypt -outform DER -out "$key_dir/private.der"
    signing_key=$(openssl base64 -A -in "$key_dir/private.der")
    printf '\nAUTH_SIGNING_KEY=%s\n' "$signing_key" >> .env
fi

printf '%s\n' 'Local .env is ready.'
