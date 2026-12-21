"""Exercise a logical backup and restore using two dedicated synthetic Compose projects."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time
from uuid import UUID, uuid4

import assistant_fixture as fixture

SOURCE = "finguard-phase14"
run = os.getenv("FINGUARD_RESTORE_RUN", "")
assert re.fullmatch(r"[a-z0-9]{0,20}", run)
TARGET = "finguard-phase14-restore" + (f"-{run}" if run else "")
target_port = int(os.getenv("FINGUARD_RESTORE_PORT", "3115"))
mailpit_port = int(os.getenv("FINGUARD_RESTORE_MAILPIT_PORT", "8115"))
assert 1024 <= target_port <= 65535 and 1024 <= mailpit_port <= 65535
assert os.environ["COMPOSE_PROJECT_NAME"] == SOURCE
assert fixture.BASE == "http://127.0.0.1:3114"
assert os.environ["FINGUARD_RESTORE_COMPOSE_FILE"]
target_env = {
    **os.environ,
    "COMPOSE_PROJECT_NAME": TARGET,
    "COMPOSE_FILE": os.environ["FINGUARD_RESTORE_COMPOSE_FILE"],
    "APP_PUBLIC_ORIGIN": f"http://127.0.0.1:{target_port}",
    "FINGUARD_PORT": str(target_port),
    "MAILPIT_PORT": str(mailpit_port),
    "FINGUARD_BIND_ADDRESS": "127.0.0.1",
}


def compose(*args, target=False, **kwargs):
    return subprocess.run(["docker", "compose", *args], check=True,
                          env=target_env if target else os.environ, **kwargs)


def pg(command, target=False, **kwargs):
    return compose("exec", "-T", "postgres", "sh", "-ec", command, target=target, **kwargs)


def sql(statement, target=False):
    return pg('exec psql -XAtq -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"',
              target=target, input=statement, capture_output=True, text=True).stdout.strip()


def register():
    credentials = {"email": f"recovery-{uuid4().hex}@example.test", "password": fixture.PASSWORD}
    profile = fixture.api("/auth/register", 201, "POST",
                          body={**credentials, "displayName": "Synthetic recovery fixture"})
    token = fixture.api("/auth/login", method="POST", body=credentials)["accessToken"]
    return str(UUID(profile["id"])), credentials, token


assert not compose("ps", "-aq", target=True, capture_output=True).stdout.strip(), "Use a fresh restore project"
survivor, credentials, old_token = register()
deleted, deleted_credentials, deleted_token = register()
wallet = fixture.account(old_token, "USD")
transaction = fixture.entry(old_token, wallet, "2024-02-01", "17.42", merchant="Synthetic recovery record")
fixture.account(deleted_token, "USD")
conversation = fixture.api(fixture.ROOT, 201, "POST", old_token, {"title": "Synthetic recovery history"})
history_query = """SELECT version || ':' || checksum || ':' || success FROM flyway_schema_history
                   ORDER BY installed_rank;"""
history = sql(history_query)
assert [line.split(":")[0] for line in history.splitlines()] == [str(i) for i in range(1, 13)]
assert all(line.endswith(":true") for line in history.splitlines())
fixture.api("/auth/password-reset/request", 202, "POST", body={"email": credentials["email"]})
compose("build", target=True)

with tempfile.TemporaryDirectory(prefix="finguard-recovery-") as directory:
    archive = Path(directory) / "synthetic.dump"
    os.umask(0o077)
    with archive.open("xb") as output:
        pg('exec pg_dump -Fc --no-owner --no-acl -U "$POSTGRES_USER" "$POSTGRES_DB"', stdout=output)
    content = archive.read_bytes()
    checksum = hashlib.sha256(content).hexdigest()
    print(f"Synthetic archive: {len(content)} bytes, SHA-256 {checksum}", flush=True)

    # Simulate an account deletion after the snapshot. The drill records its
    # confirmed UUID independently of the archive and replays it before ingress.
    fixture.api("/users/me", 204, "DELETE", deleted_token, {"password": fixture.PASSWORD})
    assert sql(f"SELECT count(*) FROM users WHERE id='{deleted}'") == "0"

    started = time.monotonic()
    compose("up", "-d", "--no-build", "--wait", "postgres", target=True)
    assert sql("SELECT count(*) FROM pg_tables WHERE schemaname='public'", True) == "0"
    assert hashlib.sha256(archive.read_bytes()).hexdigest() == checksum
    with archive.open("rb") as data:
        listing = pg("exec pg_restore --list", True, stdin=data, capture_output=True).stdout
    assert b"flyway_schema_history" in listing and b"transactions" in listing
    with archive.open("rb") as data:
        pg('exec pg_restore --exit-on-error --single-transaction --no-owner --no-acl '
           '-U "$POSTGRES_USER" -d "$POSTGRES_DB"', True, stdin=data)
    assert sql(history_query, True) == history
    assert sql(f"SELECT count(*) FROM users WHERE id='{deleted}'", True) == "1"
    sql(f"""BEGIN;
        DELETE FROM users WHERE id='{deleted}';
        DELETE FROM sessions;
        DELETE FROM password_reset_tokens;
        COMMIT;""", True)
    assert sql(f"SELECT count(*) FROM financial_accounts WHERE owner_id='{deleted}'", True) == "0"
    assert sql("SELECT count(*) FROM refresh_tokens", True) == "0"
    assert sql("SELECT count(*) FROM password_reset_tokens", True) == "0"

    compose("up", "-d", "--no-build", "--wait", target=True)
    fixture.BASE = target_env["APP_PUBLIC_ORIGIN"]
    fixture.api("/health/ready")
    fixture.api("/users/me", 401, token=old_token)
    fixture.api("/auth/login", 401, "POST", body=deleted_credentials)
    new_token = fixture.api("/auth/login", method="POST", body=credentials)["accessToken"]
    assert fixture.api("/users/me", token=new_token)["id"] == survivor
    record = fixture.api("/transactions/" + transaction["id"], token=new_token)
    assert record["amount"] == "17.42" and record["accountId"] == wallet
    assert any(item["id"] == conversation["id"]
               for item in fixture.api(fixture.ROOT, token=new_token)["items"])
    assert sql(history_query, True) == history
    print(f"Recovery verified in {time.monotonic() - started:.2f}s from target startup through authenticated smoke.")
