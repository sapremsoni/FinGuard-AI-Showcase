"""Exercise the virtual journal against PostgreSQL through the authenticated API."""
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal
import json
import os
import subprocess
from threading import Barrier
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
ORIGIN = os.getenv("APP_PUBLIC_ORIGIN", BASE)
PASSWORD = "test-only simulator password 63"


def api(path, status=200, method="GET", access=None, body=None, key=None):
    headers = {"Origin": ORIGIN}
    if access:
        headers["Authorization"] = "Bearer " + access
    if body is not None:
        headers["Content-Type"] = "application/json"
    if key is not None:
        headers["Idempotency-Key"] = str(key)
    request = Request(BASE + "/api/v1" + path, headers=headers, method=method,
                      data=None if body is None else json.dumps(body).encode())
    try:
        response = urlopen(request, timeout=18)
    except HTTPError as error:
        response = error
    with response:
        raw = response.read()
        data = json.loads(raw) if raw else None
        assert response.status == status, (method, path, response.status, status, data)
        return data


def signup():
    email = f"sim-{uuid4().hex}@example.test"
    body = {"email": email, "password": PASSWORD, "displayName": "Simulator fixture"}
    user = api("/auth/register", 201, "POST", body=body)
    session = api("/auth/login", method="POST", body={"email": email, "password": PASSWORD})
    return user["id"], session["accessToken"]


def account(name, currency="INR", access=None):
    return api("/virtual/accounts", 201, "POST", access or owner, {"name": name, "currency": currency})["id"]


def post(body, key=None, status=200, access=None):
    return api("/virtual/transactions", status, "POST", access or owner, body, key or uuid4())


def payment(account_id, kind, amount, destination=None):
    return {"accountId": account_id, "kind": kind, "amount": amount, "destinationId": destination}


def balances():
    view = api("/virtual", access=owner)
    assert view["consistent"]
    return {item["id"]: item["balance"] for item in view["accounts"]}


def sql_fixture(statement):
    subprocess.run([
        "docker", "compose", "exec", "-T", "postgres", "sh", "-ec",
        'exec psql -Xq -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"',
    ], input=statement, text=True, check=True, stdout=subprocess.DEVNULL)


api("/virtual", 401)
owner_id, owner = signup()
_, other = signup()
left, right, foreign, euro = account("Source"), account("Destination"), account("Other", access=other), account("Euro", "EUR")
assert balances() == {left: "0.00", right: "0.00", euro: "0.00"}
assert [item["id"] for item in api("/virtual", access=other)["accounts"]] == [foreign]
api("/virtual?page=-1", 400, access=owner)
credit = payment(left, "CREDIT", "100.00")
api("/virtual/transactions", 400, "POST", owner, credit)
post(payment(left, "CREDIT", "1.001"), status=400)
post(payment(left, "TRANSFER", "1.00", foreign), status=404)
post(payment(foreign, "CREDIT", "1.00"), status=404)
post(payment(left, "TRANSFER", "1.00", euro), status=400)
post(payment(left, "TRANSFER", "1.00", left), status=400)
assert api("/virtual", access=owner)["transactions"] == []
key = uuid4()
posted = post(credit, key)
assert post(payment(left, "CREDIT", "100"), key) == posted
assert post(payment(left, "CREDIT", "200"), key, 409)["code"] == "IDEMPOTENCY_CONFLICT"
decline_key = uuid4()
decline_body = payment(left, "DEBIT", "101")
declined = post(decline_body, decline_key)
assert declined["status"] == "DECLINED" and declined["reason"] == "INSUFFICIENT_FUNDS"
for kind in ("DEBIT", "CARD", "UPI"):
    assert post(payment(left, kind, "1.01"))["status"] == "POSTED"
assert balances()[left] == "96.97"
print("PASS: exact payment amounts, access isolation, insufficient funds and replay", flush=True)


def race(functions):
    gate = Barrier(len(functions))

    def run(function):
        gate.wait(timeout=10)
        return function()

    with ThreadPoolExecutor(max_workers=len(functions)) as pool:
        return list(pool.map(run, functions))


transfer = payment(left, "TRANSFER", "70", right)
results = race([lambda: post(transfer), lambda: post(transfer)])
assert sorted(item["status"] for item in results) == ["DECLINED", "POSTED"]
assert balances() == {left: "26.97", right: "70.00", euro: "0.00"}
duplicate_key = uuid4()
duplicate_body = payment(left, "TRANSFER", "3.24", right)
first, second = race([lambda: post(duplicate_body, duplicate_key), lambda: post(duplicate_body, duplicate_key)])
assert first == second
assert balances() == {left: "23.73", right: "73.24", euro: "0.00"}

# An error after journal INSERT must roll back both legs and release the key for retry.
trigger = "fg_sim_" + uuid4().hex[:12]
rollback_key = uuid4()
sql_fixture(f"""
CREATE FUNCTION {trigger}() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.owner_id = '{owner_id}'::uuid AND NEW.request_key = '{rollback_key}'::uuid THEN
    RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Synthetic simulator interruption';
  END IF;
  RETURN NEW;
END;
$$;
CREATE TRIGGER {trigger} AFTER INSERT ON virtual_operations FOR EACH ROW EXECUTE FUNCTION {trigger}();
""")
try:
    before = api("/virtual", access=owner)
    post(duplicate_body, rollback_key, 503)
    assert api("/virtual", access=owner) == before
finally:
    sql_fixture(f"DROP TRIGGER {trigger} ON virtual_operations; DROP FUNCTION {trigger}();")
assert post(duplicate_body, rollback_key)["status"] == "POSTED"
assert balances() == {left: "20.49", right: "76.48", euro: "0.00"}
print("PASS: concurrent overspend, simultaneous replay, balanced legs and forced rollback with retry", flush=True)

scenario_key = uuid4()
scenario_body = {"accountId": left, "scenario": "NORMAL_DEPOSIT"}
generated = post(scenario_body, scenario_key)
assert generated["kind"] == "CREDIT" and 25 <= Decimal(generated["amount"]) <= 150
assert post(scenario_body, scenario_key) == generated
scenario = post({"accountId": left, "scenario": "SUSPICIOUS_SPIKE"})
assert scenario["kind"] == "UPI" and scenario["status"] == "DECLINED"
assert 5000 <= Decimal(scenario["amount"]) <= 12000
assert post({"accountId": right, "scenario": "NORMAL_PURCHASE"})["status"] == "POSTED"
assert post({"accountId": left, "scenario": "SUSPICIOUS_TRANSFER", "destinationId": right})["status"] == "DECLINED"
post(payment(left, "CREDIT", "200"))
assert post(decline_body, decline_key) == declined
for _ in range(50):
    post(payment(euro, "CREDIT", "0.01"))
first_page = api("/virtual", access=owner)
second_page = api("/virtual?page=1", access=owner)
assert first_page["hasMore"] and len(first_page["transactions"]) == 50 and first_page["consistent"]
assert not second_page["hasMore"] and second_page["transactions"]
assert not ({item["id"] for item in first_page["transactions"]} & {item["id"] for item in second_page["transactions"]})
assert balances()[euro] == "0.50"
assert api("/accounts", access=owner)["items"] == [] and api("/transactions", access=owner)["items"] == []
export = api("/users/me/export", access=owner)["simulation"]
assert len(export["transactions"]) == len(first_page["transactions"]) + len(second_page["transactions"])
api("/users/me", 204, "DELETE", owner, {"password": PASSWORD})
api("/virtual", 401, access=owner)
schema = api("/openapi")
assert schema["paths"]["/api/v1/virtual/transactions"]["post"]["security"]
print("PASS: normal and suspicious generation, history pagination, financial separation, export, deletion and OpenAPI", flush=True)
