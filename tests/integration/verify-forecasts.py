"""Forecast a synthetic ledger through the actual Compose services."""
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal
import json
import os
import subprocess
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
ORIGIN = os.getenv("APP_PUBLIC_ORIGIN", BASE)
PASSWORD = "test-only forecast password 83"


def api(path, status=200, method="GET", token=None, body=None, **headers):
    headers = {"Origin": ORIGIN, **headers}
    if token:
        headers["Authorization"] = "Bearer " + token
    if body is not None:
        headers["Content-Type"] = "application/json"
    try:
        response = urlopen(Request(BASE + "/api/v1" + path, method=method, headers=headers,
                                   data=None if body is None else json.dumps(body).encode()), timeout=15)
    except HTTPError as error:
        response = error
    with response:
        data = response.read()
        result = json.loads(data) if data else None
        assert response.status in (status if isinstance(status, tuple) else (status,)), (
            path, response.status, status, result)
        return result


def user():
    credentials = {"email": f"forecast-{uuid4().hex}@example.test", "password": PASSWORD}
    api("/auth/register", 201, "POST", body={**credentials, "displayName": "Forecast fixture"})
    return api("/auth/login", method="POST", body=credentials)["accessToken"]


def account(token, currency):
    return api("/accounts", 201, "POST", token, {
        "name": f"{currency} checking", "currency": currency, "type": "CHECKING",
        "openingDate": "2023-01-01", "openingAmount": "0.00",
    })["id"]


def entry(token, account_id, posted, amount, merchant, category=None, direction="EXPENSE"):
    return api("/transactions", 201, "POST", token, {
        "accountId": account_id, "postedOn": posted, "amount": amount, "direction": direction,
        "merchant": merchant, "categoryId": category,
    }, **{"Idempotency-Key": str(uuid4())})


def category(token):
    return next(row["id"] for row in api("/categories", token=token)["items"] if row["scope"] == "EXPENSE")


def await_run(token, run):
    until = time.monotonic() + 15
    while time.monotonic() < until:
        result = api(f"/forecasts/{run['id']}", token=token)
        if result["run"]["status"] != "queued":
            return result
        time.sleep(.15)
    raise AssertionError("Forecast stayed queued")


def compose(*args):
    return subprocess.check_output(["docker", "compose", *args], text=True).strip()


migration = compose("exec", "-T", "postgres", "sh", "-ec",
    'psql -XAt -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$1"', "sh",
    "SELECT string_agg(version, ',' ORDER BY installed_rank) FROM flyway_schema_history "
    "WHERE success AND version::int <= 10;")
assert migration == "1,2,3,4,5,6,7,8,9,10", migration

api("/forecasts", 401)
owner, other = user(), user()
inr, usd, foreign = account(owner, "INR"), account(owner, "USD"), account(other, "INR")
category_id = category(owner)
settings = {"target": "MONTHLY", "cutoff": "2025-01-01", "horizon": 3, "currency": "INR"}

for invalid in ({"horizon": 4}, {"horizon": 1.5}, {"horizon": "1"}, {"cutoff": "2025-01-15"}, {"cutoff": "2099-01-01"}, {"currency": "EUR"},
                {"target": "CATEGORY"}):
    api("/forecasts", 400, "POST", owner, {**settings, **invalid})
api("/forecasts", 404, "POST", owner, {**settings, "target": "CATEGORY", "categoryId": category(other)})
empty = await_run(owner, api("/forecasts", 202, "POST", owner, settings))
assert empty["run"]["status"] == "insufficient_data" and empty["actuals"] == empty["points"] == []
print("PASS: authentication, request validation and insufficient history", flush=True)

for index in range(24):
    month = f"{2023 + index // 12}-{index % 12 + 1:02d}"
    amount = 100 + 7 * index + (12 if index % 4 == 0 else 0)
    entry(owner, inr, month + "-05", f"{amount}.00", f"Groceries {index}", category_id)
for month in (10, 11, 12):
    entry(owner, inr, f"2024-{month}-05", "30.00", "Streaming")
entry(owner, usd, "2024-12-05", "5000.00", "Different currency")
entry(other, foreign, "2024-12-05", "9000.00", "Different owner")
entry(owner, inr, "2025-01-01", "2000.00", "After cutoff")
entry(owner, inr, "2024-12-12", "8000.00", "Income", direction="INCOME")
deleted = entry(owner, inr, "2024-12-13", "8000.00", "Deleted")
api(f"/transactions/{deleted['id']}", 204, "DELETE", owner, **{"If-Match": '"0"'})

total = await_run(owner, api("/forecasts", 202, "POST", owner, settings))
target = await_run(owner, api("/forecasts", 202, "POST", owner, {
    **settings, "target": "CATEGORY", "categoryId": category_id,
}))
for detail, amount in ((total, "291.00"), (target, "261.00")):
    assert detail["run"]["status"] == "complete" and detail["modelVersion"] == "rolling-v1", detail
    assert len(detail["actuals"]) == 24
    assert detail["actuals"][-1] == {"month": "2024-12-01", "amount": amount}
    assert detail["recurring"] == [{"name": "Streaming", "cadence": "MONTHLY",
                                     "lastPayment": "2024-12-05", "nextPayment": "2025-01-05", "monthlyCost": "30.00"}]
    assert [point["month"] for point in detail["points"]] == ["2025-01-01", "2025-02-01", "2025-03-01"]
    assert all(0 <= Decimal(p["lower"]) <= Decimal(p["estimate"]) <= Decimal(p["upper"]) for p in detail["points"])
    assert [row["samples"] for row in detail["evaluation"]] == [17, 15, 13]
    assert all(set(row["mae"]) == {"selected", "last_month", "mean_3", "damped_trend"}
               and 0 <= row["covered"] <= row["samples"] for row in detail["evaluation"])
    api(f"/forecasts/{detail['run']['id']}", 404, token=other)
    print(f"METRICS {detail['run']['target']} {json.dumps(detail['evaluation'], sort_keys=True)}", flush=True)
assert api("/forecasts", token=other)["items"] == []
assert len(api("/forecasts", token=owner)["items"]) == 3
entry(owner, inr, "2024-12-15", "300.00", "Added after snapshot")
assert api(f"/forecasts/{total['run']['id']}", token=owner) == total
spec = api("/openapi")
assert all(path in spec["paths"] for path in ("/api/v1/forecasts", "/api/v1/forecasts/{id}"))
print("PASS: immutable actuals, category and currency scope, recurrence, rolling metrics and OpenAPI", flush=True)

# Hold the worker while submitting two requests, then exercise the failure state in real Compose.
if os.getenv("FINGUARD_TEST_FORECAST_OUTAGE") == "true":
    compose("stop", "ml")
    try:
        with ThreadPoolExecutor(max_workers=2) as pool:
            responses = list(pool.map(lambda _: api("/forecasts", (202, 409), "POST", owner, settings), range(2)))
        queued = [response for response in responses if "id" in response]
        assert queued
        for pending in queued:
            unavailable = await_run(owner, pending)
            assert unavailable["run"]["status"] == "unavailable" and unavailable["points"] == []
            assert unavailable["actuals"][-1]["amount"] == "591.00"
    finally:
        compose("start", "ml")
    deadline = time.monotonic() + 30
    while api("/health/ready")["ml"] != "ready":
        assert time.monotonic() < deadline
        time.sleep(.25)
    assert await_run(owner, api("/forecasts", 202, "POST", owner, settings))["run"]["status"] == "complete"
    print("PASS: concurrent submission, real inference outage, actuals retained and recovery", flush=True)
