"""Verify the Phase 10 contracts in an isolated Compose project."""
from concurrent.futures import ThreadPoolExecutor
from math import fsum, isclose
import json
import os
import subprocess
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
PASSWORD = "explanation integration fixture password 23"
ASSESSMENTS = "/fraud/assessments"


def api(path, status=200, method="GET", token=None, body=None, headers=None):
    values = {"Origin": BASE, **(headers or {})}
    if token:
        values["Authorization"] = "Bearer " + token
    if body is not None:
        values["Content-Type"] = "application/json"
    try:
        response = urlopen(Request(BASE + "/api/v1" + path,
                                   None if body is None else json.dumps(body).encode(), values, method=method),
                           timeout=15)
    except HTTPError as error:
        response = error
    with response:
        data = response.read()
        result = json.loads(data) if data else None
        assert response.status == status, (path, response.status, status, result)
        return result


def user():
    email = f"explain-{uuid4().hex[:12]}@example.test"
    api("/auth/register", 201, "POST", body={"email": email, "password": PASSWORD, "displayName": "Explanation fixture"})
    return api("/auth/login", method="POST", body={"email": email, "password": PASSWORD})["accessToken"]


def route(entry_id, action, ledger="LEDGER"):
    return f"{ASSESSMENTS}/{entry_id}/{action}?ledger={ledger}"


def await_version(token, entry_id, revision=0, ledger="LEDGER"):
    deadline = time.monotonic() + 25
    while time.monotonic() < deadline:
        rows = api(route(entry_id, "history", ledger), token=token)["items"]
        for row in rows:
            if row["revision"] == revision and row["evaluatedAt"] is not None:
                return row
        time.sleep(.15)
    raise AssertionError(f"Evaluation did not complete for revision {revision}")


def post_feedback(token, entry_id, verdict, revision=0, status=200, ledger="LEDGER"):
    return api(route(entry_id, "feedback", ledger), status, "PUT", token, {"revision": revision, "verdict": verdict})


def compose(*args):
    return subprocess.check_output(["docker", "compose", *args], text=True).strip()


owner, other = user(), user()
account = api("/accounts", 201, "POST", owner, {
    "name": "Explanation test ledger", "currency": "INR", "openingAmount": "0.00",
    "openingDate": "2025-01-01", "type": "CHECKING",
})["id"]


def entry(day, amount):
    return {"accountId": account, "postedOn": f"2025-02-{day:02d}", "amount": amount,
            "direction": "EXPENSE", "merchant": f"Explanation fixture {day}"}


def write(day, amount):
    return api("/transactions", 201, "POST", owner, entry(day, amount), {"Idempotency-Key": str(uuid4())})["id"]


for day in range(1, 4):
    sparse_id = write(day, "300.00")
sparse = await_version(owner, sparse_id)
assert sparse["explanationStatus"] == "UNAVAILABLE" and sparse["attribution"] is None
assert sparse["classification"] == "UNABLE"
assert post_feedback(owner, sparse_id, "MISSED_FRAUD")["verdict"] == "MISSED_FRAUD"

regular_id, suspicious_id = write(4, "300.00"), write(5, "3000.00")
regular = await_version(owner, regular_id)
suspicious = await_version(owner, suspicious_id)
assert regular["classification"] == "REGULAR"
assert suspicious["classification"] == "REVIEW"
assert suspicious["rules"] == ["AMOUNT_ABOVE_HISTORY"]
legacy = next(row for row in api(ASSESSMENTS, token=owner)["items"] if row["id"] == suspicious_id)
assert set(legacy) == {"id", "source", "description", "amount", "currency", "activityDate", "method",
                       "classification", "score", "modelVersion", "evaluatedAt", "reasons"}
if os.getenv("FINGUARD_TEST_PHASE9_ML") == "true":
    assert suspicious["explanationStatus"] == "UNAVAILABLE" and suspicious["attribution"] is None
    assert suspicious["score"] == legacy["score"] and suspicious["modelVersion"] == legacy["modelVersion"]
    print("PASS: Phase 9 ML scores remain available when the explanation endpoint is missing")
else:
    for row in (regular, suspicious):
        assert row["explanationStatus"] == "ATTRIBUTED", row
        assert row["modelVersion"] == row["attribution"]["modelVersion"]
        assert row["attribution"]["explanationVersion"] == "exact-shap-v1"
        risk, anomaly = row["attribution"]["components"]
        assert risk["kind"] == "SUPERVISED" and anomaly["kind"] == "ISOLATION"
        assert isclose(risk["output"], row["score"], abs_tol=1e-9, rel_tol=0)
        for component in (risk, anomaly):
            values = component["contributions"]
            assert [item["feature"] for item in values] == ["amount_inr", "amount_vs_prior_mean", "history_count"]
            assert isclose(component["baseValue"] + fsum(item["value"] for item in values),
                           component["output"], abs_tol=1e-9, rel_tol=0)

history_path = route(suspicious_id, "history")
api(history_path, 401)
api(history_path, 404, token=other)
api(route(suspicious_id, "history", "SIMULATION"), 404, token=owner)
api(history_path + "&page=-1", 400, token=owner)
post_feedback(other, suspicious_id, "CONFIRMED_FRAUD", status=404)
post_feedback(owner, suspicious_id, "MISSED_FRAUD", status=400)
post_feedback(owner, regular_id, "FALSE_POSITIVE", status=400)
path = route(suspicious_id, "feedback")
api(path, 401, "PUT", body={"revision": 0, "verdict": "FALSE_POSITIVE"})
for invalid in ({"revision": -1, "verdict": "FALSE_POSITIVE"},
                {"revision": "0", "verdict": "FALSE_POSITIVE"},
                {"revision": 0, "verdict": "UNKNOWN"},
                {"revision": 0, "verdict": "FALSE_POSITIVE", "ownerId": str(uuid4())}):
    api(path, 400, "PUT", owner, invalid)
with ThreadPoolExecutor(max_workers=2) as pool:
    left, right = pool.map(lambda _: post_feedback(owner, suspicious_id, "FALSE_POSITIVE"), range(2))
assert left == right and left["verdict"] == "FALSE_POSITIVE"
post_feedback(owner, suspicious_id, "CONFIRMED_FRAUD", status=409)
assert post_feedback(owner, regular_id, "GENUINE")["verdict"] == "GENUINE"

api(f"/transactions/{suspicious_id}", 200, "PATCH", owner, entry(5, "310.00"), {"If-Match": '"0"'})
await_version(owner, suspicious_id, 1)
history = api(history_path, token=owner)["items"]
assert [row["revision"] for row in history] == [1, 0]
assert history[0]["current"] and not history[1]["current"]
assert history[1]["attribution"] == suspicious["attribution"] and history[1]["feedback"] == left
assert post_feedback(owner, suspicious_id, "FALSE_POSITIVE") == left
post_feedback(owner, suspicious_id, "GENUINE", revision=99, status=409)

virtual = api("/virtual/accounts", 201, "POST", owner, {"name": "Explanation simulation", "currency": "INR"})["id"]
for _ in range(3):
    api("/virtual/transactions", 200, "POST", owner, {"accountId": virtual, "kind": "CREDIT", "amount": "300.00"},
        {"Idempotency-Key": str(uuid4())})
attempt = api("/virtual/transactions", 200, "POST", owner, {"accountId": virtual, "scenario": "SUSPICIOUS_SPIKE"},
              {"Idempotency-Key": str(uuid4())})["id"]
simulation = await_version(owner, attempt, 1, "SIMULATION")
assert simulation["classification"] == "REVIEW"
api(route(attempt, "history"), 404, token=owner)
post_feedback(owner, attempt, "CONFIRMED_FRAUD", revision=1, status=404)
post_feedback(other, attempt, "CONFIRMED_FRAUD", revision=1, status=404, ledger="SIMULATION")
assert post_feedback(owner, attempt, "CONFIRMED_FRAUD", revision=1, ledger="SIMULATION")["verdict"] == "CONFIRMED_FRAUD"
print("PASS: attribution, explanation history, four feedback verdicts, concurrent replay and owner/ledger denial")

paths = api("/openapi")["paths"]
for suffix, verb in (("history", "get"), ("feedback", "put")):
    assert {"accessToken": []} in paths[f"/api/v1{ASSESSMENTS}/{{id}}/{suffix}"][verb]["security"]

if os.getenv("FINGUARD_TEST_EXPLANATION_OUTAGE") == "true":
    compose("stop", "ml")
    try:
        fallback = await_version(owner, write(6, "6000.00"))
        assert fallback["explanationStatus"] == "RULES_ONLY" and fallback["attribution"] is None
        assert fallback["rules"] == ["AMOUNT_ABOVE_HISTORY"] and "ML_UNAVAILABLE" in fallback["reasons"]
        no_rule = await_version(owner, write(7, "300.00"))
        assert no_rule["explanationStatus"] == "RULES_ONLY" and no_rule["rules"] == []
        assert api(history_path, token=owner)["items"][1]["attribution"] == suspicious["attribution"]
    finally:
        compose("start", "ml")
    print("PASS: actual outage, rules that fired, no-trigger result and stored history", flush=True)

sql = "SELECT string_agg(version, ',' ORDER BY installed_rank) FROM flyway_schema_history WHERE success AND version::int <= 9;"
assert compose("exec", "-T", "postgres", "sh", "-ec",
               'psql -At -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$1"', "sh", sql) == "1,2,3,4,5,6,7,8,9"
print("PASS: Flyway versions 1 through 9 and authenticated OpenAPI")
