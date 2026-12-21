"""Exercise the running Compose project, including real dependency outages."""
import json
import os
import re
import subprocess
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
COMPOSE = ["docker", "compose"]


def request(path, status, expected=None):
    try:
        response = urlopen(Request(BASE + path, headers={"X-Correlation-ID": "phase-1"}), timeout=6)
    except HTTPError as error:
        response = error
    with response:
        assert response.headers["X-Content-Type-Options"] == "nosniff"
        assert response.status == status, (path, response.status)
        if expected is not None:
            assert json.load(response) == expected
            assert response.headers["X-Correlation-ID"] == "phase-1"
            assert response.headers["Cache-Control"] == "no-store"


def readiness(status, database, ml):
    for attempt in range(20):
        try:
            request("/api/v1/health/ready", status, {"status": database, "database": database, "ml": ml})
            return
        except (AssertionError, URLError):
            if attempt == 19:
                raise
            time.sleep(1)


def compose(*args):
    return subprocess.check_output([*COMPOSE, *args], text=True).strip()


request("/", 200)
request("/api/v1/health/live", 200, {"status": "live"})
readiness(200, "ready", "ready")

sql = "SELECT version || ':' || success FROM flyway_schema_history WHERE version = '1';"
assert compose("exec", "-T", "postgres", "sh", "-ec",
               'psql -At -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$1"', "sh", sql) == "1:true"

for service in ["postgres", "ml", "backend"]:
    entry = json.loads(compose("ps", "--format", "json", service))
    assert not any(port["PublishedPort"] for port in entry["Publishers"] or [])

request("/internal/v1/health", 404)
with urlopen(Request(BASE + "/api/v1/health/live",
                     headers={"X-Correlation-ID": "invalid id"}), timeout=6) as response:
    assert re.fullmatch(r"[0-9a-f-]{36}", response.headers["X-Correlation-ID"])
assert compose(
    "exec", "-T", "ml", "python", "-c", """
from urllib.error import HTTPError
from urllib.request import urlopen

try:
    urlopen("http://127.0.0.1:8000/internal/v1/health", timeout=3)
except HTTPError as error:
    print(error.code)
"""
) == "401"
print("PASS: ingress, database migration, liveness and service isolation", flush=True)

for dependency, status, database, ml in [
    ("ml", 200, "ready", "unavailable"),
    ("postgres", 503, "unavailable", "ready"),
]:
    try:
        compose("stop", dependency)
        readiness(status, database, ml)
        request("/api/v1/health/live", 200, {"status": "live"})
    finally:
        compose("start", dependency)
    readiness(200, "ready", "ready")
    print(f"PASS: {dependency} outage and recovery", flush=True)
