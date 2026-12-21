"""Verify dashboard arithmetic against the real authorized ledger."""
import json
import os
from decimal import Decimal
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
ORIGIN = os.getenv("APP_PUBLIC_ORIGIN", BASE)
PASSWORD = "test-only analytics password 61"


def api(path, expected=200, method="GET", access=None, body=None, **headers):
    headers = {"Origin": ORIGIN, **headers}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if access:
        headers["Authorization"] = "Bearer " + access
    request = Request(BASE + "/api/v1" + path, method=method, headers=headers,
                      data=None if body is None else json.dumps(body).encode())
    try:
        response = urlopen(request, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        data = response.read()
        value = json.loads(data) if data else None
        assert response.status == expected, (method, path.split("?")[0], response.status, expected,
                                            value.get("code") if isinstance(value, dict) else None)
        return value, response.headers


def signup():
    email = f"analytics-{uuid4().hex[:12]}@example.test"
    api("/auth/register", 201, "POST", body={"email": email, "password": PASSWORD, "displayName": "Analytics fixture"})
    return api("/auth/login", method="POST", body={"email": email, "password": PASSWORD})[0]["accessToken"]


def account(access, name, currency, opening):
    return api("/accounts", 201, "POST", access, {"name": name, "type": "CHECKING",
               "currency": currency, "openingDate": "2025-01-01", "openingAmount": opening})[0]["id"]


def add(access, account_id, date, merchant, direction, amount, category_id=None):
    return api("/transactions", 201, "POST", access, {
        "accountId": account_id, "categoryId": category_id, "postedOn": date, "merchant": merchant,
        "direction": direction, "amount": amount,
    }, **{"Idempotency-Key": uuid4().hex})[0]


def analytics(access, path="/analytics", expected=200, **filters):
    query = {"from": "2025-03-01", "to": "2025-04-01", **filters}
    return api(path + "?" + urlencode(query), expected, access=access)[0]


analytics(None, expected=401)
owner, other = signup(), signup()
empty = analytics(owner)
assert empty["scope"]["currencies"] == []
assert empty["summary"] is None and empty["balances"] == [] and empty["recent"] == []
a = account(owner, "Current account", "INR", "100.00")
b = account(owner, "Reserve account", "INR", "50.00")
yen = account(owner, "Yen account", "JPY", "10")
foreign = account(other, "Private account", "INR", "9999.00")
add(other, foreign, "2025-03-01", "Private source", "INCOME", "99.99")
analytics(owner, expected=404, accountId=foreign)
analytics(owner, expected=400, accountId=a, currency="JPY")
analytics(owner, expected=400, currency="XYZ")
analytics(owner, expected=400, **{"from": "2025-04-01"})
analytics(owner, expected=400, to="2027-04-01")
analytics(owner, expected=400, **{"from": "no-date"})
print("PASS: authenticated scope, foreign-account denial, filter validation and no-account state", flush=True)

food = next(item["id"] for item in api("/categories", access=owner)[0]["items"]
            if item["name"] == "Food & groceries")
add(owner, a, "2025-01-28", "Before comparison", "EXPENSE", "9.00")
add(owner, a, "2025-01-29", "Previous boundary", "EXPENSE", "20.00")
add(owner, a, "2025-02-28", "Before window", "INCOME", "50.00")
add(owner, a, "2025-03-01", "Salary", "INCOME", "300.10")
add(owner, a, "2025-03-01", "Cafe Shift", "EXPENSE", "0.10", food)
entry = add(owner, a, "2025-03-15", "Corrected charge", "EXPENSE", "10.00")
api(f"/transactions/{entry['id']}", 200, "PATCH", owner, {
    "accountId": a, "postedOn": entry["postedOn"], "merchant": entry["merchant"],
    "direction": "EXPENSE", "amount": "12.34",
}, **{"If-Match": '"0"'})
add(owner, b, "2025-03-31", "cafe shift", "EXPENSE", "0.20", food)
add(owner, a, "2025-04-01", "Future boundary", "INCOME", "2000.00")
removed = add(owner, a, "2025-03-20", "Deleted charge", "EXPENSE", "1234.56")
api(f"/transactions/{removed['id']}", 204, "DELETE", owner, **{"If-Match": '"0"'})
add(owner, yen, "2025-03-08", "Yen sale", "INCOME", "500")

march = analytics(owner, currency="INR")
assert march["scope"]["currencies"] == ["INR", "JPY"]
assert march["scope"]["period"] == {"from": "2025-03-01", "to": "2025-04-01", "previousFrom": "2025-01-29"}
assert march["summary"] == {
    "income": "300.10", "expenses": "12.64", "netSavings": "287.46", "transactionCount": 4,
    "previousExpenses": "20.00", "expenseChange": "-7.36", "expenseChangePercent": "-36.8",
    "savingsRate": "95.8", "flowState": "SAVING",
}
assert {item["accountId"]: item["balance"] for item in march["balances"]} == {a: "408.66", b: "49.80"}
assert march["trends"] == [{"month": "2025-03", "income": "300.10", "expenses": "12.64"}]
assert {item["label"]: item["amount"] for item in march["categories"]} == {
    "Food & groceries": "0.30", "Uncategorized": "12.34"
}
assert {item["label"].lower(): item["amount"] for item in march["merchants"]} == {
    "cafe shift": "0.30", "corrected charge": "12.34"
}
assert {item["merchant"] for item in march["recent"]} == {"Salary", "Cafe Shift", "cafe shift", "Corrected charge"}
transactions, _ = api("/transactions?" + urlencode({"from": "2025-03-01", "to": "2025-04-01"}), access=owner)
ledger_expenses = sum(Decimal(item["amount"]) for item in transactions["items"]
                      if item["currency"] == "INR" and item["direction"] == "EXPENSE")
assert ledger_expenses == Decimal(march["summary"]["expenses"])
print("PASS: exact totals, month and date boundaries, comparisons, as-of balances and ledger reconciliation", flush=True)

yen_report = analytics(owner, currency="JPY")
assert yen_report["summary"]["income"] == "500" and yen_report["summary"]["expenses"] == "0"
assert yen_report["summary"]["expenseChangePercent"] is None
assert [row["balance"] for row in yen_report["balances"]] == ["510"]
account_report = analytics(owner, accountId=b)
assert account_report["summary"]["expenses"] == "0.20"
assert account_report["summary"]["savingsRate"] is None and account_report["summary"]["flowState"] == "DEFICIT"
api(f"/accounts/{b}", 204, "DELETE", owner, **{"If-Match": '"0"'})
archived = analytics(owner, accountId=b)
assert archived["balances"][0]["archived"] and archived["summary"] == account_report["summary"]
no_activity = analytics(owner, currency="INR", **{"from": "2025-05-01", "to": "2025-07-01"})
assert no_activity["summary"]["flowState"] == "NO_ACTIVITY"
assert no_activity["summary"]["transactionCount"] == 0
assert no_activity["summary"]["savingsRate"] is None
assert [row["month"] for row in no_activity["trends"]] == ["2025-05", "2025-06"]
assert all(row["expenses"] == "0.00" for row in no_activity["trends"])
assert analytics(owner, "/analytics/summary", currency="INR")["summary"] == march["summary"]
assert analytics(owner, "/analytics/trends", currency="INR")["items"] == march["trends"]
assert analytics(owner, "/analytics/breakdown", currency="INR", group="MERCHANT")["items"] == march["merchants"]
print("PASS: independent currencies, archived accounts, empty ranges and focused analytics endpoints", flush=True)

for index in range(1, 11):
    add(owner, a, "2025-08-01", f"Merchant {index:02d}", "EXPENSE", f"{index}.00")
august = analytics(owner, accountId=a, **{"from": "2025-08-01", "to": "2025-09-01"})
assert len(august["merchants"]) == 9
assert august["merchants"][-1] == {"key": "other", "label": "Other merchants", "amount": "3.00"}
assert sum(Decimal(group["amount"]) for group in august["merchants"]) == Decimal(august["summary"]["expenses"])
contract, _ = api("/openapi")
assert contract["paths"]["/api/v1/analytics"]["get"]["security"] == [{"accessToken": []}]
for access in (owner, other):
    api("/users/me", 204, "DELETE", access, {"password": PASSWORD})
print("PASS: bounded expense charts reconcile their remainder and OpenAPI records authorization", flush=True)
