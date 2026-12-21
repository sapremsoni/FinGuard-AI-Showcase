"""Exercise persistent notification delivery and status administration through Compose."""
from datetime import datetime, timedelta, timezone
import json
import subprocess
import time
from urllib.request import Request, urlopen
from uuid import uuid4

from assistant_fixture import BASE, PASSWORD, account, api, entry

INBOX = "/notifications"
PREFERENCES = "/notification-preferences"


def sql(statement):
    return subprocess.check_output(["docker", "compose", "exec", "-T", "postgres", "sh", "-ec",
        'psql -v ON_ERROR_STOP=1 -XAtq -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$1"', "sh", statement], text=True).strip()


def login(email, status=200):
    return api("/auth/login", status, "POST", body={"email": email, "password": PASSWORD})


def register():
    email = f"phase13-{uuid4().hex}@example.test"
    profile = api("/auth/register", 201, "POST", body={
        "email": email, "password": PASSWORD, "displayName": "Phase 13 synthetic fixture"})
    return profile["id"], email, login(email)["accessToken"]


def eventually(check, delay=.15):
    deadline = time.monotonic() + 18
    while time.monotonic() < deadline:
        result = check()
        if result:
            return result
        time.sleep(delay)
    raise AssertionError("Condition did not become true")


def items(token):
    return api(INBOX + "?limit=100", token=token)["items"]


def matching(token, code, source=None):
    return [item for item in items(token) if item["eventCode"] == code and (source is None or item["sourceId"] == source)]


def stream(token, cursor):
    request = Request(BASE + "/api/v1/notifications/stream", headers={
        "Authorization": "Bearer " + token, "Accept": "text/event-stream", "Last-Event-ID": cursor})
    return urlopen(request, timeout=6)


def next_frame(response):
    while True:
        raw = response.readline()
        assert raw, "Stream closed before expected event"
        line = raw.decode().rstrip("\r\n")
        if not line:
            continue
        fields = {}
        while line:
            if not line.startswith(":"):
                key, value = line.split(":", 1)
                fields[key] = value.strip()
            line = response.readline().decode().rstrip("\r\n")
        if "event" in fields:
            return fields


def upload(token, wallet):
    body = (f'--phase13\r\nContent-Disposition: form-data; name="accountId"\r\n\r\n{wallet}\r\n'
        '--phase13\r\nContent-Disposition: form-data; name="file"; filename="phase13.csv"\r\n'
        'Content-Type: text/csv\r\n\r\nDate,Description,Amount\n2024-04-05,Test rent,-20.00\n\r\n--phase13--\r\n')
    return api("/imports", 201, "POST", token, body.encode(),
               {"Content-Type": "multipart/form-data; boundary=phase13"})


assert sql("SELECT string_agg(version, ',' ORDER BY installed_rank) FROM flyway_schema_history WHERE success") == (
    "1,2,3,4,5,6,7,8,9,10,11,12")
api(INBOX, 401)
api(INBOX + "/stream", 401)
owner_id, email, owner = register()
other_id, other_email, other = register()
admin_id, admin_email, admin = register()
for endpoint in ("users", "health", "statistics", "audit"):
    api("/admin/" + endpoint, 403, token=owner)
api("/admin/users/" + other_id + "/status", 403, "PATCH", owner, {"suspended": True, "reason": "Denied"})
subprocess.run(["./scripts/grant-admin.sh", admin_email], check=True, stdout=subprocess.DEVNULL)
admin = login(admin_email)["accessToken"]
assert api("/admin/health", token=admin) == {"application": "live", "database": "ready", "ml": "ready"}
redacted = api("/admin/users?id=" + owner_id, token=admin)["items"][0]
assert set(redacted) == {"id", "suspended", "administrator", "createdAt"} and redacted["id"] == owner_id
assert not redacted["suspended"] and not redacted["administrator"]
status_path = "/admin/users/" + other_id + "/status"
api(status_path, 400, "PATCH", admin, {"suspended": True, "reason": " "})
api(status_path, 400, "PATCH", admin, {"suspended": "true", "reason": "Invalid"})
api("/admin/users/" + admin_id + "/status", 409, "PATCH", admin, {"suspended": True, "reason": "Protected"})
with stream(other, "0") as suspended_stream:
    assert suspended_stream.readline().startswith(b":connected")
    assert api(status_path, method="PATCH", token=admin, body={
        "suspended": True, "reason": "Synthetic policy review"},
        headers={"X-Correlation-ID": "phase13-suspend"})["suspended"]
    assert b"event:notification" not in suspended_stream.read()
assert api(status_path, method="PATCH", token=admin, body={
    "suspended": True, "reason": "Repeated synthetic request"})["suspended"]
api("/users/me", 401, token=other)
login(other_email, 401)
assert api(status_path, method="PATCH", token=admin, body={
    "suspended": False, "reason": "Synthetic review completed"})["suspended"] is False
api("/users/me", 401, token=other)
other = login(other_email)["accessToken"]
audit = [item for item in api("/admin/audit", token=admin)["items"] if item["subjectId"] == other_id]
assert [item["action"] for item in audit] == ["REACTIVATE", "SUSPEND"]
assert all(item["actorId"] == admin_id for item in audit)
assert audit[1]["traceId"] == "phase13-suspend" and audit[1]["reason"] == "Synthetic policy review"
print("PASS: ADMIN-only health, redaction, reason, suspension, session revocation, reactivation and audit", flush=True)

wallet = account(owner, "INR")
assert all(item["enabled"] for item in api(PREFERENCES, token=owner)["items"])
api(PREFERENCES, 400, "PATCH", owner, {"kind": "IMPORT", "enabled": "false"})
api(INBOX + "?cursor=-1", 400, token=owner)
budget = api("/budgets", 201, "POST", owner, {
    "month": "2024-03", "currency": "INR", "categoryId": None, "amount": "100.00", "threshold": 80})
cursor = api(INBOX, token=owner)["lastEventId"]
with stream(owner, cursor) as open_stream:
    assert "text/event-stream" in open_stream.headers["Content-Type"]
    entry(owner, wallet, "2024-03-04", "80.00")
    frame = next_frame(open_stream)
    first = json.loads(frame["data"])
    assert frame["event"] == "notification" and first["eventCode"] == "THRESHOLD" and first["sourceId"] == budget["id"]
entry(owner, wallet, "2024-03-06", "22.00")
with stream(owner, frame["id"]) as reconnect:
    replayed = next_frame(reconnect)
    assert replayed["event"] == "notification" and int(replayed["id"]) > int(frame["id"])
    assert json.loads(replayed["data"])["eventCode"] == "OVERSPENT"
with stream(owner, "99999") as stale:
    resync = next_frame(stale)
    assert resync["event"] == "resync" and json.loads(resync["data"])["lastEventId"] == replayed["id"]
assert api(INBOX, token=other)["items"] == []
api(INBOX + "/" + first["id"], 404, "PATCH", other, {"read": True})
api(INBOX + "/" + first["id"], 400, "PATCH", owner, {"read": 1})
assert api(INBOX + "/" + first["id"], method="PATCH", token=owner, body={"read": True})["read"]
assert first["id"] not in {item["id"] for item in api(INBOX + "?unread=true", token=owner)["items"]}
assert api(INBOX + "/" + first["id"], method="PATCH", token=owner, body={"read": False})["read"] is False
assert len(api(INBOX + "?limit=1", token=owner)["items"]) == 1
assert len(matching(owner, "THRESHOLD", budget["id"])) == 1
print("PASS: budget crossings, live authenticated stream, reconnect replay, stale resync, owner isolation and read state", flush=True)

api(PREFERENCES, method="PATCH", token=owner, body={"kind": "IMPORT", "enabled": False})
preview = upload(owner, wallet)
import_id = preview["id"]
assert upload(owner, wallet)["id"] == import_id
assert api(PREFERENCES, token=other)["items"] != api(PREFERENCES, token=owner)["items"]
event_query = f"SELECT count(*) FROM notification_outbox WHERE source_id='{import_id}' AND event_code='READY'"
assert sql(event_query) == "1"
eventually(lambda: sql(event_query + " AND processed_at IS NOT NULL") == "1")
assert not matching(owner, "READY", import_id)
api(PREFERENCES, method="PATCH", token=owner, body={"kind": "IMPORT", "enabled": True})
rows = api(f"/imports/{import_id}/rows", token=owner)["items"]
confirmation = {"rowIds": [rows[0]["id"]]}
headers = {"If-Match": '"0"', "Idempotency-Key": str(uuid4())}
api(f"/imports/{import_id}/confirm", method="POST", token=owner, body=confirmation, headers=headers)
api(f"/imports/{import_id}/confirm", method="POST", token=owner, body=confirmation, headers=headers)
assert len(eventually(lambda: matching(owner, "CONFIRMED", import_id))) == 1
assert sql(f"SELECT count(*) FROM notification_outbox WHERE source_id='{import_id}' AND event_code='CONFIRMED'") == "1"

for day in (2, 3, 4):
    entry(owner, wallet, f"2024-02-{day:02d}", "10.00")
fraud = entry(owner, wallet, "2024-04-06", "4000.00")
assert len(eventually(lambda: matching(owner, "FINANCIAL_REVIEW", fraud["id"]))) == 1
today = datetime.now(timezone.utc).date()
for weeks in (3, 2, 1):
    entry(owner, wallet, (today - timedelta(weeks=weeks)).isoformat(), "5.00", merchant="Phase 13 recurring")
subscription = next(item for item in api("/subscriptions?state=CANDIDATE", token=owner)["items"]
                    if item["name"] == "Phase 13 recurring")
api("/subscriptions/" + subscription["id"], method="PATCH", token=owner,
    body={"name": "Phase 13 recurring", "state": "CONFIRMED", "cadence": "WEEKLY",
          "amount": "5.00", "nextDue": today.isoformat(), "reminderDays": 5},
    headers={"If-Match": f'"{subscription["revision"]}"'})
assert len(eventually(lambda: matching(owner, "PAYMENT_DUE", subscription["id"]))) == 1
stats = api("/admin/statistics", token=admin)
assert any(item["status"] == "CONFIRMED" and item["count"] > 0 for item in stats["imports"])
assert any(item["ledger"] == "FINANCIAL" and item["classification"] == "REVIEW" for item in stats["fraud"])
assert owner_id not in json.dumps(stats) and email not in json.dumps(stats)
print("PASS: import dedup and preferences, confirmed outcome, real fraud alert, recurring reminder and redacted statistics", flush=True)

retry_source = uuid4()
sql(f"""
    CREATE FUNCTION phase13_test_block_delivery() RETURNS trigger LANGUAGE plpgsql AS $$
    BEGIN
        IF NEW.source_id = '{retry_source}'::uuid THEN RAISE EXCEPTION 'Synthetic retry fixture'; END IF;
        RETURN NEW;
    END;
    $$;
    CREATE TRIGGER phase13_test_block BEFORE INSERT ON notifications
        FOR EACH ROW EXECUTE FUNCTION phase13_test_block_delivery();
    INSERT INTO notification_outbox (owner_id,kind,event_key,source_id,event_code)
        VALUES ('{owner_id}','IMPORT','retry:{retry_source}','{retry_source}','FAILED');
""")
try:
    eventually(lambda: int(sql(f"SELECT attempts FROM notification_outbox WHERE source_id='{retry_source}'")) > 0)
    assert not matching(owner, "FAILED", str(retry_source))
finally:
    sql("DROP TRIGGER phase13_test_block ON notifications; DROP FUNCTION phase13_test_block_delivery();")
assert len(eventually(lambda: matching(owner, "FAILED", str(retry_source)))) == 1
assert sql(f"SELECT count(*) FROM notification_outbox WHERE source_id='{retry_source}' AND processed_at IS NOT NULL") == "1"
assert sql(f"SELECT count(*)=max(sequence) FROM notifications WHERE owner_id='{owner_id}'") == "t"

spec = api("/openapi", token=owner)["paths"]
for path, methods in {
    INBOX: ("get",), INBOX + "/{id}": ("patch",), INBOX + "/stream": ("get",),
    PREFERENCES: ("get", "patch"), "/admin/users": ("get",), "/admin/health": ("get",),
    "/admin/statistics": ("get",), "/admin/audit": ("get",), "/admin/users/{id}/status": ("patch",),
}.items():
    for method in methods:
        operation = spec["/api/v1" + path][method]
        assert {"accessToken": []} in operation["security"] and "200" in operation["responses"]
api("/users/me", 204, "DELETE", other, {"password": PASSWORD})
assert all(item["subjectId"] is None for item in api("/admin/audit", token=admin)["items"] if item["actorId"] == admin_id)
print("PASS: durable retry, no duplicate or sequence gap, authenticated OpenAPI, V12 and audit reference anonymization", flush=True)
api("/users/me", 204, "DELETE", owner, {"password": PASSWORD})
assert sql(f"SELECT count(*) FROM notifications WHERE owner_id='{owner_id}'") == "0"
assert sql(f"SELECT count(*) FROM notification_outbox WHERE owner_id='{owner_id}'") == "0"
assert sql(f"SELECT count(*) FROM notification_preferences WHERE owner_id='{owner_id}'") == "0"
print("PASS: account deletion cascades through notification state and durable events", flush=True)
