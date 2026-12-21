"""Exercise authentication against the local Compose API, PostgreSQL and Mailpit."""
from concurrent.futures import ThreadPoolExecutor
from http.cookies import SimpleCookie
import json
import os
import re
import subprocess
import time
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
ORIGIN = os.getenv("APP_PUBLIC_ORIGIN", BASE)
MAILPIT = os.getenv("FINGUARD_MAILPIT_URL", "http://127.0.0.1:8025")
PASSWORD = "test-only initial password 47"
NEW_PASSWORD = "test-only replacement password 82"


def request_api(path, method="GET", body=None, access=None, cookies=None,
        headers=None, origin=ORIGIN, csrf=True):
    request_headers = {"Origin": origin, **(headers or {})}
    if body is not None:
        request_headers["Content-Type"] = "application/json"
    if access:
        request_headers["Authorization"] = "Bearer " + access
    if cookies:
        request_headers["Cookie"] = "; ".join(f"{k}={v}" for k, v in cookies.items())
        if csrf:
            request_headers["X-CSRF-Token"] = cookies["fg_csrf"]
    request = Request(BASE + "/api/v1" + path, method=method, headers=request_headers,
                      data=None if body is None else json.dumps(body).encode())
    try:
        response = urlopen(request, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        data = response.read()
        return response.status, json.loads(data) if data else None, response.headers


def api(path, expected, method="GET", body=None, **options):
    status, payload, headers = request_api(path, method, body, **options)
    assert status == expected, (method, path, status, expected)
    return payload, headers


def login(email, password=PASSWORD):
    payload, headers = api("/auth/login", 200, "POST", {"email": email, "password": password})
    cookies = SimpleCookie()
    for value in headers.get_all("Set-Cookie"):
        cookies.load(value)
    assert cookies["fg_refresh"]["httponly"]
    assert cookies["fg_refresh"]["samesite"] == "Strict"
    assert cookies["fg_refresh"]["path"] == "/api/v1/auth"
    assert bool(cookies["fg_refresh"]["secure"]) == ORIGIN.startswith("https:")
    assert "no-store" in headers["Cache-Control"]
    return payload["accessToken"], {key: value.value for key, value in cookies.items()}


def mail_token(email, previous=None):
    url = MAILPIT + "/api/v1/search?" + urlencode({"query": "to:" + email})
    for _ in range(30):
        with urlopen(url, timeout=5) as response:
            messages = json.load(response)["messages"]
        if messages:
            with urlopen(MAILPIT + "/api/v1/message/" + messages[0]["ID"], timeout=5) as response:
                message = json.load(response)
            link = re.search(r"/reset-password#token=([A-Za-z0-9_-]{43})", message["Text"])
            assert link, "Expected a reset link in the collected email"
            if link.group(1) != previous:
                return link.group(1)
        time.sleep(0.25)
    raise AssertionError("Reset email did not reach Mailpit")


suffix = uuid4().hex[:12]
alice, bob = (f"phase2-{name}-{suffix}@example.test" for name in ("alice", "bob"))
for email in (alice, bob):
    profile, _ = api("/auth/register", 201, "POST", {
        "email": email.upper(), "displayName": "Phase 2 Test", "password": PASSWORD,
    })
    assert profile["email"] == email
    assert profile["roles"] == ["USER"]

api("/auth/register", 409, "POST", {"email": alice, "displayName": "Duplicate", "password": PASSWORD})
api("/auth/register", 400, "POST", {
    "email": f"invalid-{suffix}@example.test", "displayName": "Invalid",
    "password": PASSWORD, "roles": ["ADMIN"],
})
api("/auth/login", 401, "POST", {"email": alice, "password": "Incorrect for tests"})
api("/users/me", 401)
access, cookies = login(alice)
owner, headers = api("/users/me", 200, access=access)
assert owner["email"] == alice and owner["roles"] == ["USER"]
api("/users/me", 428, "PATCH", {"displayName": "New name"}, access=access)
api("/users/me", 200, "PATCH", {"displayName": "New name"}, access=access,
    headers={"If-Match": headers["ETag"]})
api("/users/me", 412, "PATCH", {"displayName": "Stale"}, access=access,
    headers={"If-Match": headers["ETag"]})
download, export_headers = api("/users/me/export", 200, access=access)
assert download["profile"]["displayName"] == "New name"
assert download["schemaVersion"] == 1 and "passwordHash" not in json.dumps(download)
assert "attachment" in export_headers["Content-Disposition"]
print("PASS: registration, normalization, validation, credentials, profile revision and export", flush=True)

bob_access, bob_cookies = login(bob)
bob_sessions, _ = api("/users/me/sessions", 200, access=bob_access)
bob_id = bob_sessions["items"][0]["id"]
api("/users/me/sessions/" + bob_id, 404, "DELETE", access=access)
api("/admin/access", 403, access=access)
subprocess.run(["./scripts/grant-admin.sh", bob], stdout=subprocess.DEVNULL, check=True)
assert api("/admin/access", 200, access=bob_access)[0] == {"role": "ADMIN"}
api("/auth/refresh", 403, "POST", cookies=cookies, csrf=False)
api("/auth/refresh", 403, "POST", cookies=cookies, origin="https://invalid-origin.example")
api("/auth/logout", 403, "POST", cookies=bob_cookies, csrf=False)


with ThreadPoolExecutor(max_workers=2) as executor:
    requests = [
        executor.submit(request_api, "/auth/refresh", "POST", cookies=cookies)
        for _ in range(2)
    ]
    results = sorted((request.result() for request in requests), key=lambda result: result[0])
assert [status for status, _, _ in results] == [200, 401]
rotated_cookies = SimpleCookie()
for value in results[0][2].get_all("Set-Cookie"):
    rotated_cookies.load(value)
assert rotated_cookies["fg_refresh"].value != cookies["fg_refresh"]
api("/users/me", 401, access=results[0][1]["accessToken"])
api("/users/me", 401, access=access)

access, cookies = login(alice)
api("/auth/logout", 204, "POST", cookies=cookies)
api("/users/me", 401, access=access)
api("/auth/refresh", 401, "POST", cookies=cookies)
print("PASS: ownership, live role checks, CSRF, concurrent rotation, replay and logout", flush=True)

access, _ = login(alice)
api("/auth/password-reset/request", 202, "POST", {"email": f"absent-{suffix}@example.test"})
api("/auth/password-reset/request", 202, "POST", {"email": alice})
expired = mail_token(alice)
subprocess.run(
    ["docker", "compose", "exec", "-T", "postgres", "sh", "-ec",
     'exec psql -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v email="$1"',
     "sh", alice],
    input="""UPDATE password_reset_tokens SET expires_at = now() - interval '1 minute'
             WHERE user_id = (SELECT id FROM users WHERE email = :'email');""",
    text=True, check=True,
)
api("/auth/password-reset/confirm", 400, "POST", {"token": expired, "newPassword": NEW_PASSWORD})
api("/auth/password-reset/request", 202, "POST", {"email": alice})
reset = mail_token(alice, previous=expired)
api("/auth/password-reset/confirm", 204, "POST", {"token": reset, "newPassword": NEW_PASSWORD})
api("/auth/password-reset/confirm", 400, "POST", {"token": reset, "newPassword": NEW_PASSWORD})
api("/users/me", 401, access=access)
api("/auth/login", 401, "POST", {"email": alice, "password": PASSWORD})
access, _ = login(alice, NEW_PASSWORD)
api("/users/me", 403, "DELETE", {"password": PASSWORD}, access=access)
api("/users/me", 204, "DELETE", {"password": NEW_PASSWORD}, access=access)
api("/users/me", 401, access=access)
api("/auth/login", 401, "POST", {"email": alice, "password": NEW_PASSWORD})
api("/users/me", 204, "DELETE", {"password": PASSWORD}, access=bob_access)
print("PASS: real reset email, one-time reset, session revocation and account deletion", flush=True)

for _ in range(8):
    api("/auth/login", 401, "POST", {"email": f"rate-{suffix}@example.test", "password": PASSWORD})
_, limited = api("/auth/login", 429, "POST", {"email": f"rate-{suffix}@example.test", "password": PASSWORD})
assert int(limited["Retry-After"]) > 0
contract, _ = api("/openapi", 200)
assert "/api/v1/users/me" in contract["paths"]
assert contract["paths"]["/api/v1/admin/access"]["get"]["security"] == [{"accessToken": []}]
print("PASS: authentication rate limiting and generated OpenAPI contract", flush=True)
