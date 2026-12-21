"""Verify the production ingress and PostgreSQL privileges with synthetic loopback data."""
import json
import os
import ssl
import subprocess
from http.client import HTTPConnection
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import Request, urlopen
from uuid import uuid4

from assistant_fixture import BASE, account, api, entry

origin = urlsplit(BASE)
assert origin.scheme == "https" and origin.hostname == "127.0.0.1" and origin.port
redirect_port = int(os.environ["FINGUARD_TEST_HTTP_PORT"])
context = ssl.create_default_context()

connection = HTTPConnection("127.0.0.1", redirect_port, timeout=5)
try:
    connection.request("GET", "/login?fixture=redirect", headers={"Host": "unexpected.example.test"})
    response = connection.getresponse()
    assert response.status == 308
    assert response.getheader("Location") == BASE + "/login?fixture=redirect"
finally:
    connection.close()

for protocol in (ssl.TLSVersion.TLSv1_2, ssl.TLSVersion.TLSv1_3):
    context.minimum_version = context.maximum_version = protocol
    with urlopen(BASE + "/login", context=context, timeout=6) as page:
        assert page.status == 200
        assert page.headers["Strict-Transport-Security"] == "max-age=31536000"
        assert page.headers["X-Frame-Options"] == "DENY"
        assert page.headers["X-Content-Type-Options"] == "nosniff"
        assert page.headers["Referrer-Policy"] == "no-referrer"
        assert "frame-ancestors 'none'" in page.headers["Content-Security-Policy"]
api("/health/live")
assert api("/health/ready") == {"status": "ready", "database": "ready", "ml": "ready"}

credentials = {"email": f"deploy-{uuid4().hex}@example.test", "password": "Synthetic deployment fixture 67"}
api("/auth/register", 201, "POST", body={**credentials, "displayName": "Synthetic deployment"})
api("/auth/login", 403, "POST", body=credentials, headers={"Origin": f"http://{origin.netloc}"})
login = Request(BASE + "/api/v1/auth/login", data=json.dumps(credentials).encode(),
                headers={"Origin": BASE, "Content-Type": "application/json"})
with urlopen(login, context=context, timeout=6) as signed_in:
    cookies = sorted(signed_in.headers.get_all("Set-Cookie"))
    assert len(cookies) == 2
    csrf, refresh = cookies
    assert csrf.startswith("fg_csrf=") and refresh.startswith("fg_refresh=")
    for cookie in cookies:
        assert "; Secure" in cookie and "; SameSite=Strict" in cookie
    assert "; HttpOnly" in refresh and "; Path=/api/v1/auth;" in refresh
    token = json.load(signed_in)["accessToken"]

wallet = account(token, "USD")
record = entry(token, wallet, "2024-04-08", "17.42", merchant="Synthetic deployment ledger")
assert api("/transactions/" + record["id"], token=token)["amount"] == "17.42"
api("/admin/health", 403, token=token)
api("/notifications/stream", 401)
try:
    urlopen(BASE + "/internal/v1/health", context=context, timeout=6)
except HTTPError as error:
    assert error.status == 404
else:
    raise AssertionError("Internal route reachable through ingress")

compose = ["docker", "compose"]
assert os.environ["COMPOSE_PROJECT_NAME"] == "finguard-phase17-prod"
for service in ("postgres", "backend", "ml"):
    result = subprocess.check_output(compose + ["ps", "--format", "json", service], text=True)
    assert not any(port["PublishedPort"] for port in json.loads(result)["Publishers"] or [])
sql = """
SELECT string_agg(version, ',' ORDER BY installed_rank) FROM flyway_schema_history WHERE success;
SELECT NOT rolsuper AND NOT rolcreaterole AND NOT rolcreatedb FROM pg_roles WHERE rolname = 'finguard_migrator';
SELECT NOT has_schema_privilege('finguard_runtime', 'public', 'CREATE')
   AND NOT has_table_privilege('finguard_runtime', 'flyway_schema_history', 'SELECT,INSERT,UPDATE,DELETE')
   AND has_table_privilege('finguard_runtime', 'transactions', 'SELECT,INSERT,UPDATE,DELETE');
SELECT tableowner FROM pg_tables WHERE schemaname = 'public' AND tablename = 'transactions';
"""
privileges = subprocess.run(compose + ["exec", "-T", "postgres", "psql", "-XAtq", "-U", "postgres", "-d", "finguard",
                                       "-v", "ON_ERROR_STOP=1"], input=sql, text=True, check=True, capture_output=True)
assert privileges.stdout.splitlines() == [",".join(map(str, range(1, 13))), "t", "t", "finguard_migrator"]
print("PASS: TLS 1.2/1.3, canonical redirect, HTTPS headers, secure cookies, origin and role checks, exact ledger, private services and Flyway V1–V12")
