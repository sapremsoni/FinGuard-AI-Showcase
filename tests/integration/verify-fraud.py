"""Exercise Phase 9 on a disposable Compose project with real and fault-injection inference."""
from concurrent.futures import ThreadPoolExecutor
import json
import os
import subprocess
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
COMPOSE = ["docker", "compose"]
PASSWORD = "fraud integration fixture password 71"
ASSESSMENTS = "/fraud/assessments"


def api(path, status=200, method="GET", token=None, body=None, headers=None):
    values = {"Origin": BASE, **(headers or {})}
    if token:
        values["Authorization"] = "Bearer " + token
    if body is not None and not isinstance(body, bytes):
        values["Content-Type"] = "application/json"
        body = json.dumps(body).encode()
    try:
        response = urlopen(Request(BASE + "/api/v1" + path, body, values, method=method), timeout=12)
    except HTTPError as error:
        response = error
    with response:
        data = response.read()
        result = json.loads(data) if data else None
        assert response.status == status, (path, response.status, status, result)
        return result


def user():
    email = f"fraud-{uuid4().hex[:12]}@example.test"
    api("/auth/register", 201, "POST", body={"email": email, "password": PASSWORD, "displayName": "Fraud fixture"})
    return api("/auth/login", method="POST", body={"email": email, "password": PASSWORD})["accessToken"]


def await_assessment(token, entry_id, simulation=False, expected_amount=None):
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        items = api(ASSESSMENTS + ("?ledger=SIMULATION" if simulation else ""), token=token)["items"]
        matches = [item for item in items if item["id"] == entry_id]
        if matches and matches[0]["evaluatedAt"] and (
            expected_amount is None or float(matches[0]["amount"]) == expected_amount
        ):
            assert len(matches) == 1
            return matches[0]
        time.sleep(.15)
    raise AssertionError(f"Evaluation did not complete for test record {entry_id}")


def compose(*args):
    return subprocess.check_output([*COMPOSE, *args], text=True).strip()


api(ASSESSMENTS, 401)
owner, other = user(), user()
api(ASSESSMENTS + "?ledger=UNKNOWN", 400, token=owner)
api(ASSESSMENTS + "?page=-1", 400, token=owner)
contract = api("/openapi")["paths"]["/api/v1/fraud/assessments"]["get"]
assert {"accessToken": []} in contract["security"]

account = api("/accounts", 201, "POST", owner, {
    "name": "Fraud test ledger", "currency": "INR", "openingAmount": "0.00",
    "openingDate": "2025-01-01", "type": "CHECKING",
})["id"]
virtual = api("/virtual/accounts", 201, "POST", owner, {"name": "Fraud test simulation", "currency": "INR"})["id"]


def ledger_body(day, amount, merchant=None):
    return {"accountId": account, "postedOn": f"2025-02-{day:02d}", "amount": amount,
            "direction": "EXPENSE", "merchant": merchant or f"Fixture merchant {day}"}


def ledger(day, amount, key=None):
    return api("/transactions", 201, "POST", owner, ledger_body(day, amount),
               {"Idempotency-Key": key or str(uuid4())})["id"]


def simulate(payment, key=None):
    return api("/virtual/transactions", 200, "POST", owner, {"accountId": virtual, **payment},
               {"Idempotency-Key": key or str(uuid4())})["id"]


for day in range(1, 4):
    entry = ledger(day, "300.00")
    assessment = await_assessment(owner, entry)
    assert assessment["classification"] == "UNABLE" and assessment["score"] is None
    assert assessment["reasons"] == ["INSUFFICIENT_HISTORY"]

normal = await_assessment(owner, ledger(4, "300.00"))
assert normal["method"] == "MODEL_AND_RULES" and normal["classification"] == "REGULAR", normal
assert 0 <= normal["score"] <= 1 and normal["modelVersion"].endswith("-live-v1")

request_key = str(uuid4())
with ThreadPoolExecutor(max_workers=2) as pool:
    first, replay = pool.map(lambda _: ledger(5, "3000.00", request_key), range(2))
assert first == replay
risk = await_assessment(owner, first)
assert risk["classification"] == "REVIEW" and risk["method"] == "MODEL_AND_RULES", risk
assert "AMOUNT_ABOVE_HISTORY" in risk["reasons"]
assert await_assessment(owner, ledger(5, "3000.00", request_key)) == risk
assert api(ASSESSMENTS, token=other)["items"] == []

boundary = uuid4().hex
payload = (
    f'--{boundary}\r\nContent-Disposition: form-data; name="accountId"\r\n\r\n{account}\r\n'
    f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="synthetic.csv"\r\n'
    f'Content-Type: text/csv\r\n\r\nDate,Description,Amount\n2025-02-06,Fixture imported payment,-300.00\n\r\n'
    f'--{boundary}--\r\n'
).encode()
job = api("/imports", 201, "POST", owner, payload,
          {"Content-Type": f"multipart/form-data; boundary={boundary}"})
job_id = job["id"]
rows = api(f"/imports/{job_id}/rows", token=owner)["items"]
confirmed = api(f"/imports/{job_id}/confirm", 200, "POST", owner, {"rowIds": [rows[0]["id"]]},
                {"If-Match": f'"{job["revision"]}"', "Idempotency-Key": str(uuid4())})
assert confirmed["imported"] == 1
imported = next(row for row in api("/transactions", token=owner)["items"] if row["source"] == "STATEMENT")
assert await_assessment(owner, imported["id"])["source"] == "STATEMENT"

first_sim = simulate({"kind": "CREDIT", "amount": "300.00"})
assert await_assessment(owner, first_sim, True)["classification"] == "UNABLE"
for _ in range(2):
    simulate({"kind": "CREDIT", "amount": "300.00"})
simulation_key = str(uuid4())
simulated = simulate({"scenario": "SUSPICIOUS_SPIKE"}, simulation_key)
sim_risk = await_assessment(owner, simulated, True)
assert sim_risk["classification"] == "REVIEW" and sim_risk["method"] == "MODEL_AND_RULES", sim_risk
assert sim_risk["source"] == "SIMULATION" and "AMOUNT_ABOVE_HISTORY" in sim_risk["reasons"]
assert simulate({"scenario": "SUSPICIOUS_SPIKE"}, simulation_key) == simulated
assert await_assessment(owner, simulated, True) == sim_risk
assert all(row["source"] != "SIMULATION" for row in api(ASSESSMENTS, token=owner)["items"])
assert api(ASSESSMENTS + "?ledger=SIMULATION", token=other)["items"] == []

api(f"/transactions/{first}", 200, "PATCH", owner, ledger_body(5, "310.00"), {"If-Match": '"0"'})
edited = await_assessment(owner, first, expected_amount=310)
assert edited["evaluatedAt"] != risk["evaluatedAt"]
api(f"/transactions/{first}", 204, "DELETE", owner, headers={"If-Match": '"1"'})
assert all(row["id"] != first for row in api(ASSESSMENTS, token=owner)["items"])
print("PASS: real inference, normal and suspicious activity, statement separation, ownership, revisions and replay", flush=True)

if os.getenv("FINGUARD_TEST_FRAUD_FAULTS") == "true":
    fake = """
import hmac
import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import time

class Faults(BaseHTTPRequestHandler):
    def do_POST(self):
        if not hmac.compare_digest(self.headers.get('Authorization', ''), 'Bearer ' + os.environ['ML_INTERNAL_TOKEN']):
            self.send_error(401)
            return
        request = json.loads(self.rfile.read(int(self.headers['Content-Length'])))
        if request['amount_inr'] == 423.0:
            self.send_response(200)
            self.send_header('Content-Type', 'application/json')
            self.end_headers()
            self.wfile.flush()
            time.sleep(8)
            return
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.end_headers()
        self.wfile.write(b'{"score":"malformed"}')

ThreadingHTTPServer(('0.0.0.0', 8000), Faults).serve_forever()
"""
    compose("stop", "ml")
    container = f"finguard-fraud-faults-{uuid4().hex[:8]}"
    try:
        outage = await_assessment(owner, ledger(7, "4000.00"))
        assert outage["method"] == "RULES_ONLY" and outage["classification"] == "REVIEW"
        assert outage["score"] is None and outage["modelVersion"] is None
        assert "ML_UNAVAILABLE" in outage["reasons"]
        compose("run", "-d", "--no-deps", "--use-aliases", "--name", container, "ml", "python", "-c", fake)
        for _ in range(30):
            try:
                subprocess.check_call(["docker", "exec", container, "python", "-c",
                                       "import socket; socket.create_connection(('127.0.0.1',8000),1).close()"],
                                      stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                break
            except subprocess.CalledProcessError:
                time.sleep(.2)
        else:
            raise AssertionError("Fault fixture did not listen")
        malformed = await_assessment(owner, ledger(8, "422.00"))
        before = time.monotonic()
        timeout = await_assessment(owner, ledger(9, "423.00"))
        assert time.monotonic() - before < 5, "Inference response body stalled the worker"
        for fallback in (malformed, timeout):
            assert fallback["method"] == "RULES_ONLY" and fallback["score"] is None
            assert fallback["reasons"] == ["ML_UNAVAILABLE"]
        requests = subprocess.check_output(["docker", "logs", container], stderr=subprocess.STDOUT, text=True)
        assert requests.count('"POST /internal/v1/fraud/score HTTP/1.1" 200') >= 2, requests
    finally:
        subprocess.run(["docker", "rm", "-f", container], check=False, stdout=subprocess.DEVNULL)
        compose("start", "ml")
    for _ in range(30):
        if api("/health/ready")["ml"] == "ready":
            break
        time.sleep(.3)
    assert await_assessment(owner, ledger(10, "300.00"))["method"] == "MODEL_AND_RULES"
    print("PASS: outage, malformed response, stalled response body, advisory rules-only fallback and recovery", flush=True)

sql = "SELECT string_agg(version, ',' ORDER BY installed_rank) FROM flyway_schema_history WHERE success AND version::int <= 8;"
assert compose("exec", "-T", "postgres", "sh", "-ec",
               'psql -At -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$1"', "sh", sql) == "1,2,3,4,5,6,7,8"
print("PASS: Flyway migrations 1 through 8", flush=True)
