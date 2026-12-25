# syntax=docker/dockerfile:1
FROM node:24.11.1-alpine@sha256:682368d8253e0c3364b803956085c456a612d738bd635926d73fa24db3ce53d7 AS frontend-build
WORKDIR /app
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM eclipse-temurin:21.0.9_10-jdk-alpine@sha256:9beec3237cb1488f6fb4b584cbead82a0344569f5115c783a42c310126d5f366 AS backend-build
WORKDIR /app
COPY backend/ ./
RUN ./mvnw -B -ntp verify

FROM eclipse-temurin:21.0.9_10-jre-jammy AS java-runtime

FROM python:3.12.12-slim-bookworm@sha256:593bd06efe90efa80dc4eee3948be7c0fde4134606dd40d8dd8dbcade98e669c AS ml-build
WORKDIR /app
ENV OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=1
RUN python -m venv /opt/finguard-python
COPY ml-service/requirements.txt ./
RUN /opt/finguard-python/bin/pip install --no-cache-dir --require-hashes -r requirements.txt
COPY ml-service/fraud_training/ fraud_training/
RUN /opt/finguard-python/bin/pip install --no-cache-dir -r fraud_training/requirements.txt \
    && /opt/finguard-python/bin/pip check \
    && /opt/finguard-python/bin/python -m fraud_training.live /app/fraud-live.joblib

FROM python:3.12.12-slim-bookworm@sha256:593bd06efe90efa80dc4eee3948be7c0fde4134606dd40d8dd8dbcade98e669c
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates fontconfig libstdc++6 nginx openssl tini \
    && rm -rf /var/lib/apt/lists/*
ENV JAVA_HOME=/opt/java/openjdk \
    PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 \
    FINGUARD_FRAUD_BUNDLE=/app/fraud-live.joblib \
    OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=1
WORKDIR /app
COPY --from=java-runtime /opt/java/openjdk /opt/java/openjdk
COPY --from=backend-build /app/target/finguard-api-0.1.0.jar /app/app.jar
COPY --from=ml-build /opt/finguard-python /opt/finguard-python
COPY --from=ml-build /app/fraud-live.joblib /app/fraud-live.joblib
COPY ml-service/app/ /app/app/
COPY --from=frontend-build /app/dist /usr/share/nginx/html/
COPY frontend/routes.conf /etc/nginx/finguard-routes.conf
COPY frontend/nginx.conf /etc/nginx/finguard-site.conf
RUN sed -i \
    -e '/^resolver /d' \
    -e 's|http://backend:8080|http://127.0.0.1:18080|' \
    /etc/nginx/finguard-routes.conf \
    && sed -i \
    -e 's|access_log /var/log/nginx/access.log finguard;|access_log off;|' \
    -e 's|error_log /var/log/nginx/error.log crit;|error_log stderr crit;|' \
    /etc/nginx/finguard-site.conf

COPY <<'NGINX' /app/nginx.conf
worker_processes 1;
pid /tmp/finguard-nginx/nginx.pid;
error_log stderr crit;

events {
    worker_connections 256;
}

http {
    include /etc/nginx/mime.types;
    default_type application/octet-stream;
    client_body_temp_path /tmp/finguard-nginx/client;
    proxy_temp_path /tmp/finguard-nginx/proxy;
    fastcgi_temp_path /tmp/finguard-nginx/fastcgi;
    uwsgi_temp_path /tmp/finguard-nginx/uwsgi;
    scgi_temp_path /tmp/finguard-nginx/scgi;
    include /tmp/finguard-nginx/site.conf;
}
NGINX

COPY <<'START' /app/start.sh
#!/usr/bin/env bash
set -euo pipefail
umask 077

public_port=${PORT:-10000}
if [[ ! "$public_port" =~ ^[0-9]{1,5}$ ]] || (( 10#$public_port < 1024 || 10#$public_port > 65535 )); then
    printf 'Invalid public port\n' >&2
    exit 1
fi

export APP_PUBLIC_ORIGIN="${APP_PUBLIC_ORIGIN:-${RENDER_EXTERNAL_URL:?External HTTPS URL is required}}"
export SERVER_ADDRESS=127.0.0.1 SERVER_PORT=18080
export ML_INTERNAL_URL=http://127.0.0.1:18000
export SMTP_HOST="${SMTP_HOST:-smtp.invalid}"
export SERVER_TOMCAT_THREADS_MAX=24
if [[ -z "${JAVA_TOOL_OPTIONS:-}" ]]; then
    export JAVA_TOOL_OPTIONS="-Xms32m -Xmx144m -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -XX:ReservedCodeCacheSize=32m -Xss512k -XX:+ExitOnOutOfMemoryError"
fi
if [[ -z "${AUTH_SIGNING_KEY:-}" ]]; then
    AUTH_SIGNING_KEY="$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null \
        | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A)"
    export AUTH_SIGNING_KEY
fi
if [[ -z "${ML_INTERNAL_TOKEN:-}" ]]; then
    ML_INTERNAL_TOKEN="$(openssl rand -hex 32)"
    export ML_INTERNAL_TOKEN
fi

mkdir -p /tmp/finguard-nginx
sed "s/listen 8080;/listen 0.0.0.0:$public_port;/" \
    /etc/nginx/finguard-site.conf > /tmp/finguard-nginx/site.conf
nginx -t -c /app/nginx.conf

pids=()
stop_services() {
    if (( ${#pids[@]} )); then
        kill -TERM "${pids[@]}" 2>/dev/null || true
        wait "${pids[@]}" 2>/dev/null || true
    fi
}
trap stop_services EXIT
trap 'exit 0' TERM INT

env -u AUTH_SIGNING_KEY -u DATABASE_PASSWORD -u MIGRATION_DATABASE_PASSWORD \
    /opt/finguard-python/bin/python -m uvicorn app.main:app_factory \
    --factory --host 127.0.0.1 --port 18000 --no-access-log &
pids+=("$!")
"$JAVA_HOME/bin/java" -jar /app/app.jar &
pids+=("$!")
env -u AUTH_SIGNING_KEY -u ML_INTERNAL_TOKEN -u DATABASE_PASSWORD -u MIGRATION_DATABASE_PASSWORD \
    nginx -c /app/nginx.conf -g 'daemon off;' &
pids+=("$!")

wait -n "${pids[@]}" || exit "$?"
printf 'A FinGuard service exited unexpectedly\n' >&2
exit 1
START

USER 10001:10001
EXPOSE 10000
ENTRYPOINT ["/usr/bin/tini", "--", "/bin/bash", "/app/start.sh"]
