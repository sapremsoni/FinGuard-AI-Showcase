# FinGuard AI deployment runbook

## Deployment scope

[compose.production.yml](../compose.production.yml) defines a single Linux
Docker host. Nginx serves the frontend and the same-origin API over HTTPS.
Only its redirect and TLS ports are published. PostgreSQL and FastAPI run
on separate private bridges, and the backend uses an outbound network for
SMTP. East-west traffic uses HTTP and PostgreSQL over the trusted local
host. A deployment spanning hosts requires authenticated encrypted transport
and a separate infrastructure review. This topology has a single host and
database failure domain. Public binding and paid infrastructure require
separate approval.

The development Compose stack remains available for local HTTP and Mailpit.
The release stack uses file-mounted credentials, an authenticated STARTTLS
relay, restricted database roles, and persistent PostgreSQL storage. The
application stores normalized statement data, extracted document data and
records in PostgreSQL. Preserve the release image containing the inference
bundle as part of the release manifest.

## Prepare a release

1. Build and verify all three application images from the reviewed Git SHA.
   Record their resolved registry digests, the PostgreSQL image digest, the
   Git SHA, and the configuration revision. Keep the previous manifest
   available. A public or paid registry workflow requires approval.
2. Copy [the release environment template](../deploy/release.env.example)
   outside the repository as `/srv/finguard/release.env`. Set the three image
   references to `registry/repository@sha256:…` and keep this file free of
   secret values. Set `DEPLOY_AUTHORITY` to the canonical DNS name with its
   external port only when nonstandard. Use a bare host and optional numeric
   port. The frontend redirect and backend Origin checks share this setting.
   The checked-in template binds to loopback.
3. Install the certificate chain and matching key for that DNS name from the
   approved certificate provider. The chain file starts with the leaf
   certificate. Use automated expiration monitoring and renewal. The
   management health port inside Nginx is container-local. The published
   HTTP listener only sends a 308 to the configured HTTPS authority.
4. Provision an encrypted data disk for Docker storage and a separate
   encrypted backup destination with restricted access. Allow inbound 443
   and optional 80 only at the approved ingress. Limit administrative access
   and outbound SMTP to the approved relay. Keep Docker socket access
   restricted to deployment operators.

Run the following from the release checkout. Use the same project name for
later operations on this deployment.

```bash
deploy() {
  docker compose --env-file /srv/finguard/release.env -p finguard-release \
    -f compose.production.yml "$@"
}
deploy config --quiet
deploy config --images
deploy pull
```

Review the image list against the release manifest before pulling. A tested
isolated run can use locally built image IDs or unique local tags and skip
the pull.

## Provision secrets

Stage files in the absolute `DEPLOY_SECRETS_DIR` using the approved secret
store. Restrict the parent directory to trusted host operators. Compose
mounts each file only in its listed service. File-backed secrets keep the
host's numeric ownership and mode. Use root ownership and mode 0400 for the
two root-only private files. Give UID or GID 10001 read access to the Java
and Python files, for example root:10001 with mode 0440. Apply the equivalent
mapping on a rootless or remapped daemon and verify readability inside the
containers. Keep secret values out of environment files, commands, build
arguments, and shell tracing.

| File | Content and consumers |
|---|---|
| `postgres_password` | Distinct random PostgreSQL administrator password. PostgreSQL root entrypoint reads it at initial volume setup. |
| `migration_password`, `runtime_password` | Independent strong PostgreSQL passwords. The root provisioning command reads them in PostgreSQL and the backend reads them through Spring config trees. |
| `signing_key` | Base64 PKCS#8 DER RSA private key, at least 2048 bits, written as a single value. The backend uses it to sign access tokens. |
| `ml_token` | Shared high-entropy token of at least 32 characters. Only backend and ML use it. |
| `smtp_password` | Password for the configured SMTP service identity. The backend requires STARTTLS with hostname verification. |
| `tls_chain.pem`, `tls_key.pem` | TLS certificate chain and root-only matching key. Nginx reads both. |

Preserve signing material across ordinary rollouts. Rotating the key
invalidates outstanding access JWTs. Coordinate ML token rotation on both
services and rotate PostgreSQL passwords through SQL before restarting clients
with the new files. Updating `postgres_password` alone does not alter an
existing database password. Force-recreate consumers after atomically replacing
mounted files so they see the new inode. For TLS renewal, verify the certificate,
key and issuer offline, recreate the frontend during the maintenance window,
and run a trusted-chain HTTPS probe.

## Initialize, migrate and verify

Start PostgreSQL alone on an empty volume. Run the bootstrap command once.
The migration role owns application objects and can create in `public`. The
runtime role receives table DML and sequence use, with schema creation and
Flyway history denied. The Flyway callback reapplies the history restriction
after migrations. The bootstrap administrator stays out of backend
configuration. The installer and database socket are operator-only.

```bash
deploy up -d --wait postgres
deploy exec -u 0 -T postgres sh /deployment/provision-db.sh
deploy up -d --no-build --wait ml backend
deploy exec -T postgres psql -XAt -U postgres -d finguard -v ON_ERROR_STOP=1 \
  -c 'SELECT version, checksum, success FROM flyway_schema_history ORDER BY installed_rank'
deploy up -d --no-build --wait frontend
deploy exec -T frontend nginx -t
deploy ps
```

Flyway validates and applies forward migrations on backend startup before
Hibernate validates the schema. Compare the versions and checksums with the
release evidence. For Phase 17 expect V1–V12. Stop if validation fails, retain
logs and fix the cause on an isolated copy. Never edit an applied migration,
run `flyway clean`, or repair checksums to suppress an unexplained mismatch.

Use trusted HTTPS with the canonical authority for external health probes.
During smoke, require valid certificate identity, HTTP redirect, HSTS and
`nosniff`, API liveness, ready database and ready ML. Exercise registration,
login, Secure cookies, exact ledger round trips, cross-owner and non-ADMIN
denial and authenticated stream delivery. Send a reset email to an approved
test mailbox and verify delivery and the HTTPS link before opening real
traffic.

```bash
origin=https://finance.example.test
curl --fail --silent --show-error "$origin/api/v1/health/live"
curl --fail --silent --show-error "$origin/api/v1/health/ready"
```

Database unavailability causes readiness to fail. ML unavailability may leave
readiness HTTP 200 while the body reports ML degraded, so monitor the field
and the protected inference workflows. The ingress and backend probes cover
different processes. Alert on certificate expiry, HTTP 5xx, latency, DB pool
saturation, disk space, fraud and notification queue depth and oldest job, and
failed backup or restore checks. Test alert delivery during environment setup.

## Backup and restore

The provisional objectives are RPO 24 hours and RTO four hours. Schedule
daily backups and additional pre-release backups. Measure encrypted off-host
retrieval and restore with representative volumes before treating those
objectives as met. Keep retention and deletion records independent of the
archives. Verify encryption, recoverability and expiration with the storage
operator.

Write a custom PostgreSQL archive into an already mounted encrypted,
access-controlled destination. Record its SHA-256 through an independent
trusted channel, verify the archive catalogue and only then promote the
backup to retention. Preserve the release manifest and provisioning
configuration with the backup metadata. Keep secrets in their own managed
store. For a rollback checkpoint, quiesce ingress and backend writers before
taking the backup.

```bash
umask 077
backup=/mnt/encrypted-backup/finguard-YYYYMMDDThhmmssZ.dump
deploy exec -T postgres pg_dump -Fc --no-owner --no-acl -U postgres finguard > "$backup.partial"
deploy exec -T postgres pg_restore --list < "$backup.partial"
mv "$backup.partial" "$backup"
sha256sum "$backup" > "$backup.sha256"
```

Run each next command only after the previous one succeeds. Use a new target
project, new volume and isolated ports. Keep its ingress stopped during
provisioning and restore. Define `recovery` like `deploy` above with the
target project name and target release environment.

```bash
sha256sum --check "$backup.sha256"
recovery up -d --wait postgres
recovery exec -u 0 -T postgres sh /deployment/provision-db.sh
recovery exec -T postgres psql -XAt -U postgres -d finguard \
  -c "SELECT count(*) FROM pg_tables WHERE schemaname='public'"
# Proceed only when the target has zero application tables.
recovery exec -T postgres pg_restore --list < "$backup"
recovery exec -T postgres pg_restore --exit-on-error --single-transaction \
  --no-owner --no-acl -U postgres --role=finguard_migrator -d finguard < "$backup"
```

Before enabling any worker or ingress, compare Flyway history and checksums.
Reconcile confirmed post-snapshot account deletions, password or privilege
changes, and pending notification and fraud jobs against independent records.
Replay reviewed deletion actions transactionally and confirm their cascades.
Invalidate restored sessions, refresh tokens through their session cascade,
and password-reset tokens. Explicitly protect Flyway history on the restored
database before starting the backend.

```bash
recovery exec -T postgres psql -X -v ON_ERROR_STOP=1 -U postgres -d finguard <<'SQL'
BEGIN;
DELETE FROM sessions;
DELETE FROM password_reset_tokens;
REVOKE ALL ON public.flyway_schema_history FROM finguard_runtime;
COMMIT;
SQL
recovery up -d --no-build --wait ml backend
```

Compare Flyway history again, then start ingress on the isolated binding.
Run authenticated smoke, verify denied old sessions and deleted owners,
reconcile exact ledger samples, and check application ownership and
privileges. Obtain approval for any cutover. The logical drill verifies a
point-in-time dump. WAL replay, cross-region recovery and production-volume
timings are separate checks.

## Rollout and rollback

1. Validate the candidate on an isolated stack. Record migration compatibility,
   image digests, certificate state and the prior working release manifest.
   Rehearse restoration and confirm storage capacity. Schedule a maintenance
   window for this single-host stack.
2. Stop frontend ingress, allow in-flight work to finish, and stop the
   backend before the pre-change backup. Preserve the database volume.
   Point the release environment at the candidate digests and validate it
   again.
3. Bring up ML and backend, wait for health and validate Flyway. Start
   the frontend, then complete TLS and authenticated smoke while traffic
   remains restricted. Reopen approved traffic only after smoke and
   operational checks pass.
4. For an application regression on a compatible schema, stop ingress and
   backend, restore the prior compatible image and configuration manifest,
   and repeat health and smoke. Preserve credentials and database files.
   For an incompatible schema, stop traffic and prefer an approved forward
   fix. A data rollback uses the isolated restore path and requires a
   decision about post-snapshot writes and deletions before cutover.

This runbook uses service replacement in a maintenance window. Availability
during single-host replacement and multi-node rolling deployment are outside
its verified scope.

## Release status and launch gates

Phase 17 uses isolated loopback deployment and restore projects with synthetic
data. See the [test report](TEST_REPORT.md#phase-17-verification-log) for
observed results. Both isolated deployments passed TLS and application
smoke. The restore completed in 26.52 seconds from target startup and the
same-schema Phase 16 backend rollback and Phase 17 redeploy passed.
Before public launch, obtain approval and verify the real
domain, certificate automation, approved SMTP relay, encrypted off-host
storage and retention, representative restore timing, host and base image
security scans, monitoring and alert
ownership, traffic limits, and incident response. Review the residual
[security controls](SECURITY.md) and [model card](ML_MODEL_CARD.md).

Phase 15 reported synchronous p95 of 29.354 ms in its synthetic workload
alongside 215,241 pending fraud jobs and a 613.873-second oldest job at the
end. There is no verified sustained full-model throughput or backlog drain
target for production. Forecasting and fraud model evidence is synthetic or
fixture-based. Treat outputs as advisory. Production model quality, privacy
and capacity require separate validation. The previously reviewed Spring
view-rendering advisories remain tracked in the security report.

## Phase 14 recovery drill

The historical development-stack drill used
[verify-recovery.py](../tests/integration/verify-recovery.py), including
simulated post-snapshot account deletion replay, session clearing and exact
ledger reconciliation. Phase 17 uses the production PostgreSQL roles,
privilege restrictions and HTTPS ingress described above.
