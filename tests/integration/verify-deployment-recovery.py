"""Rehearse the release runbook on two dedicated synthetic HTTPS projects."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import time
from uuid import UUID, uuid4

import assistant_fixture as fixture

assert os.environ["COMPOSE_PROJECT_NAME"] == "finguard-phase17-prod"
assert fixture.BASE == "https://127.0.0.1:3443"
target_env = {
    **os.environ,
    "COMPOSE_PROJECT_NAME": "finguard-phase17-restore",
    "COMPOSE_FILE": os.environ["FINGUARD_RESTORE_COMPOSE_FILE"],
    "DEPLOY_BIND_ADDRESS": "127.0.0.1",
    "DEPLOY_AUTHORITY": "127.0.0.1:3543",
    "DEPLOY_HTTP_PORT": "3180",
    "DEPLOY_HTTPS_PORT": "3543",
}


def compose(*args, target=False, **kwargs):
    return subprocess.run(["docker", "compose", *args], check=True,
                          env=target_env if target else os.environ, **kwargs)


def pg(*args, target=False, **kwargs):
    return compose("exec", "-T", "postgres", *args, target=target, **kwargs)


def sql(statement, target=False):
    return pg("psql", "-XAtq", "-v", "ON_ERROR_STOP=1", "-U", "postgres", "-d", "finguard",
              target=target, input=statement, capture_output=True, text=True).stdout.strip()


def register():
    credentials = {"email": f"release-restore-{uuid4().hex}@example.test", "password": fixture.PASSWORD}
    user = fixture.api("/auth/register", 201, "POST", body={**credentials, "displayName": "Synthetic restore"})
    token = fixture.api("/auth/login", method="POST", body=credentials)["accessToken"]
    return str(UUID(user["id"])), credentials, token


assert not compose("ps", "-aq", target=True, capture_output=True).stdout.strip(), "Use a fresh restore project"
survivor, credentials, old_token = register()
deleted, deleted_credentials, deleted_token = register()
wallet = fixture.account(old_token, "USD")
record = fixture.entry(old_token, wallet, "2024-05-07", "25.67", merchant="Synthetic restore check")
fixture.account(deleted_token, "USD")
conversation = fixture.api(fixture.ROOT, 201, "POST", old_token, {"title": "Synthetic restore"})
history = "SELECT version || ':' || checksum || ':' || success FROM flyway_schema_history ORDER BY installed_rank;"
original_history = sql(history)

os.umask(0o077)
with tempfile.TemporaryDirectory(prefix="finguard17-restore-") as directory:
    archive = Path(directory) / "finguard.dump"
    with archive.open("xb") as output:
        pg("pg_dump", "-Fc", "--no-owner", "--no-acl", "-U", "postgres", "finguard", stdout=output)
    with archive.open("rb") as data:
        checksum = hashlib.file_digest(data, "sha256").hexdigest()
    fixture.api("/users/me", 204, "DELETE", deleted_token, {"password": fixture.PASSWORD})

    started = time.monotonic()
    compose("up", "-d", "--wait", "postgres", target=True)
    compose("exec", "-u", "0", "-T", "postgres", "sh", "/deployment/provision-db.sh", target=True)
    assert sql("SELECT count(*) FROM pg_tables WHERE schemaname = 'public';", True) == "0"
    with archive.open("rb") as data:
        assert hashlib.file_digest(data, "sha256").hexdigest() == checksum
        data.seek(0)
        listing = pg("pg_restore", "--list", target=True, stdin=data, capture_output=True).stdout
        assert b"flyway_schema_history" in listing and b"transactions" in listing
        data.seek(0)
        pg("pg_restore", "--exit-on-error", "--single-transaction", "--no-owner", "--no-acl",
           "-U", "postgres", "--role=finguard_migrator", "-d", "finguard", target=True, stdin=data)
    assert sql(history, True) == original_history
    assert sql(f"SELECT count(*) FROM users WHERE id = '{deleted}';", True) == "1"
    sql(f"""BEGIN;
        DELETE FROM users WHERE id = '{deleted}';
        DELETE FROM sessions;
        DELETE FROM password_reset_tokens;
        REVOKE ALL ON public.flyway_schema_history FROM finguard_runtime;
        COMMIT;""", True)
    assert sql("SELECT count(*) FROM refresh_tokens;", True) == "0"
    assert sql("SELECT count(*) FROM password_reset_tokens;", True) == "0"
    assert sql(f"SELECT count(*) FROM financial_accounts WHERE owner_id = '{deleted}';", True) == "0"

    compose("up", "-d", "--no-build", "--wait", "ml", "backend", target=True)
    assert sql(history, True) == original_history
    assert sql("SELECT tableowner FROM pg_tables WHERE tablename = 'transactions';", True) == "finguard_migrator"
    compose("up", "-d", "--no-build", "--wait", "frontend", target=True)
    fixture.BASE = "https://" + target_env["DEPLOY_AUTHORITY"]
    assert fixture.api("/health/ready")["ml"] == "ready"
    fixture.api("/users/me", 401, token=old_token)
    fixture.api("/auth/login", 401, "POST", body=deleted_credentials)
    new_token = fixture.api("/auth/login", method="POST", body=credentials)["accessToken"]
    assert fixture.api("/users/me", token=new_token)["id"] == survivor
    assert fixture.api("/transactions/" + record["id"], token=new_token)["amount"] == "25.67"
    assert any(item["id"] == conversation["id"]
               for item in fixture.api(fixture.ROOT, token=new_token)["items"])
    print(f"PASS: logical restore in {time.monotonic() - started:.2f}s, SHA-256 {checksum}, exact values and revoked sessions")
