"""Verify planning against an actual ledger and database."""
from datetime import date, timedelta
import json
import os
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
ORIGIN = os.getenv("APP_PUBLIC_ORIGIN", BASE)
PASSWORD = "test-only planning password 63"


def api(path, status=200, method="GET", access=None, body=None, **headers):
    headers = {"Origin": ORIGIN, **headers}
    if access:
        headers["Authorization"] = "Bearer " + access
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = Request(BASE + "/api/v1" + path, headers=headers, method=method,
                      data=None if body is None else json.dumps(body).encode())
    try:
        response = urlopen(request, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        raw = response.read()
        data = json.loads(raw) if raw else None
        assert response.status == status, (method, path, response.status, status, data and data.get("code"))
        return data


def signup():
    email = f"plan-{uuid4().hex}@example.test"
    api("/auth/register", 201, "POST", body={"email": email, "password": PASSWORD, "displayName": "Planning fixture"})
    return api("/auth/login", method="POST", body={"email": email, "password": PASSWORD})["accessToken"]


def revision(item):
    return {"If-Match": f'"{item["revision"]}"'}


api("/budgets", 401)
owner, other = signup(), signup()
account = api("/accounts", 201, "POST", owner, {
    "name": "Planning account", "type": "CHECKING", "currency": "INR", "openingAmount": "0", "openingDate": "2025-01-01",
})["id"]


def tx(merchant, amount, direction="EXPENSE", posted="2025-03-08", category=None):
    record = {"accountId": account, "categoryId": category, "direction": direction, "amount": amount,
              "merchant": merchant, "postedOn": posted}
    return api("/transactions", 201, "POST", owner, record, **{"Idempotency-Key": uuid4().hex}), record


food = next(row["id"] for row in api("/categories", access=owner)["items"] if row["name"] == "Food & groceries")
settings = {"month": "2025-03", "currency": "INR", "categoryId": food, "amount": "100.00", "threshold": 80}
budget = api("/budgets", 201, "POST", owner, settings)
api("/budgets", 409, "POST", owner, settings)
api(f"/budgets/{budget['id']}", 404, "PATCH", other, settings, **revision(budget))
api(f"/budgets/{budget['id']}", 412, "PATCH", owner, settings, **{"If-Match": '"2"'})
budget = api(f"/budgets/{budget['id']}", 200, "PATCH", owner, settings, **revision(budget))
assert api("/budgets", access=other)["items"] == []
general = api("/budgets", 201, "POST", owner, {**settings, "categoryId": None})
tx("Prior groceries", "40.00", posted="2025-02-28", category=food)
expense, payload = tx("March groceries", "80.00", category=food)
tx("General charge", "25.00")


def read_budget(id):
    return next(item for item in api("/budgets?month=2025-03", access=owner)["items"] if item["id"] == id)


assert read_budget(budget["id"])["alert"] == "THRESHOLD"
assert read_budget(general["id"])["alert"] == "OVERSPENT"
changed = api(f"/transactions/{expense['id']}", 200, "PATCH", owner, {**payload, "amount": "101.00"}, **revision(expense))
result = read_budget(budget["id"])
assert (result["spent"], result["remaining"], result["previousSpending"], result["spendingChange"], result["alert"]) == (
    "101.00", "-1.00", "40.00", "61.00", "OVERSPENT")
api(f"/transactions/{expense['id']}", 204, "DELETE", owner, **revision(changed))
assert read_budget(budget["id"])["alert"] == "ON_TRACK"
api(f"/budgets/{general['id']}", 204, "DELETE", owner, **revision(general))
print("PASS: budget CRUD, monthly and category totals, comparisons, thresholds and ownership", flush=True)

goal_data = {"name": "Travel", "currency": "INR", "target": "200.00", "targetOn": "2027-04-01"}
goal = api("/savings-goals", 201, "POST", owner, goal_data)
backup = api("/savings-goals", 201, "POST", owner, {**goal_data, "name": "Emergency"})
goal = api(f"/savings-goals/{goal['id']}", 200, "PATCH", owner, {**goal_data, "name": "Travel fund"}, **revision(goal))
income, payload = tx("Recorded income", "100.00", direction="INCOME")
path = f"/savings-goals/{goal['id']}/contributions"
api(path, 404, access=other)
goal = api(path, 201, "POST", owner, {"transactionId": income["id"], "amount": "60.00"}, **revision(goal))
backup_path = f"/savings-goals/{backup['id']}/contributions"
api(backup_path, 409, "POST", owner, {"transactionId": income["id"], "amount": "40.01"}, **revision(backup))
backup = api(backup_path, 201, "POST", owner, {"transactionId": income["id"], "amount": "40.00"}, **revision(backup))
assert goal["saved"] == "60.00" and goal["progress"] == "30.0"
changed = api(f"/transactions/{income['id']}", 200, "PATCH", owner, {**payload, "amount": "70.00"}, **revision(income))
assert api(backup_path, access=owner)["items"][0]["effective"] == "10.00"
api(f"/transactions/{income['id']}", 204, "DELETE", owner, **revision(changed))
allocation = api(path, access=owner)["items"][0]
assert allocation["effective"] == "0.00"
api(f"{path}/{allocation['id']}", 204, "DELETE", owner, **revision(goal))
api(f"/savings-goals/{backup['id']}", 204, "DELETE", owner, **revision(backup))
print("PASS: savings goals, shared income caps, edit/deletion reconciliation and removal", flush=True)

now = date.today()
video = [tx("Video fixture", "12.00", posted=(now-timedelta(days=days)).isoformat())
         for days in (15, 8, 1)]
for index, days in enumerate((15, 8, 1)):
    tx("Variable fixture", f"{12 + index}.00", posted=(now-timedelta(days=days)).isoformat())
candidates = api("/subscriptions?state=CANDIDATE", access=owner)["items"]
assert len(candidates) == 1
payment = candidates[0]
assert payment["state"] == "CANDIDATE" and payment["cadence"] == "WEEKLY" and payment["reminder"] == "NONE"
assert payment["annualCost"] == "624.00" and payment["monthlyCost"] == "52.00"
assert len(payment["history"]) == 3
latest, latest_payload = video[-1]
changed = api(f"/transactions/{latest['id']}", 200, "PATCH", owner,
              {**latest_payload, "amount": "12.01"}, **revision(latest))
assert api("/subscriptions?state=CANDIDATE", access=owner)["items"] == []
api(f"/transactions/{latest['id']}", 200, "PATCH", owner, latest_payload, **revision(changed))
assert api("/subscriptions?state=CANDIDATE", access=owner)["items"][0]["id"] == payment["id"]
review = {"name": "Streaming fixture", "state": "CONFIRMED", "cadence": "MONTHLY", "amount": "15.00",
          "nextDue": (now + timedelta(days=2)).isoformat(), "reminderDays": 5}
route = f"/subscriptions/{payment['id']}"
api(route, 404, "PATCH", other, review, **revision(payment))
confirmed = api(route, 200, "PATCH", owner, review, **revision(payment))
assert confirmed["reminder"] == "UPCOMING" and confirmed["annualCost"] == "180.00"
assert api("/subscriptions?state=CONFIRMED", access=owner)["items"][0]["name"] == review["name"]
api(route, 412, "PATCH", owner, review, **revision(payment))
review["state"] = "DISMISSED"
dismissed = api(route, 200, "PATCH", owner, review, **revision(confirmed))
assert dismissed["reminder"] == "NONE"
assert api("/subscriptions?state=CANDIDATE", access=owner)["items"] == []
export = api("/users/me/export", access=owner)["planning"]
assert len(export["budgets"]) == 1 and export["subscriptions"][0]["id"] == payment["id"]
contract=api("/openapi")
assert contract["paths"]["/api/v1/budgets"]["get"]["security"] == [{"accessToken": []}]
for access in (owner,other):
    api("/users/me", 204, "DELETE", access, {"password": PASSWORD})
print("PASS: conservative recurring detection, confirmed reminders, correction, dismissal, export and deletion", flush=True)
