"""Verify the financial ledger against the running development stack."""
from concurrent.futures import ThreadPoolExecutor
import json
import os
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
ORIGIN = os.getenv("APP_PUBLIC_ORIGIN", BASE)
PASSWORD = "test-only ledger password 48"


def request(path, method="GET", access=None, body=None, **headers):
    headers = {"Origin": ORIGIN, **headers}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if access:
        headers["Authorization"] = "Bearer " + access
    query = Request(BASE + "/api/v1" + path, method=method, headers=headers,
                    data=None if body is None else json.dumps(body).encode())
    try:
        response = urlopen(query, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        value = response.read()
        return response.status, json.loads(value) if value else None, response.headers


def api(path, expected=200, method="GET", access=None, body=None, **headers):
    status, value, response_headers = request(path, method, access, body, **headers)
    assert status == expected, (method, path.split("?")[0], status, expected,
                                value.get("code") if isinstance(value, dict) else None)
    return value, response_headers


def account(name, currency="INR", opening="0.10"):
    return {"name": name, "currency": currency, "type": "CHECKING", "openingAmount": opening,
            "openingDate": "2025-01-01"}


def entry(account_id, **changes):
    return {"accountId": account_id, "merchant": "Test café", "direction": "EXPENSE", "amount": "0.10",
            "postedOn": "2025-03-10", **changes}


def signup(label):
    email = f"ledger-{label}-{uuid4().hex[:10]}@example.test"
    profile, _ = api("/auth/register", 201, "POST", body={
        "email": email, "password": PASSWORD, "displayName": "Ledger integration test",
    })
    login, _ = api("/auth/login", method="POST", body={"email": email, "password": PASSWORD})
    return profile["email"], login["accessToken"]


def add(access, value, key=None, expected=201):
    return api("/transactions", expected, "POST", access, value, **{"Idempotency-Key": key or str(uuid4())})


def filter_transactions(access, **filters):
    data, _ = api("/transactions?" + urlencode(filters), access=access)
    return data


api("/accounts", 401)
owner_email, owner = signup("owner")
_, other = signup("other")
main, main_headers = api("/accounts", 201, "POST", owner, account("Test checking"))
foreign, _ = api("/accounts", 201, "POST", other, account("Foreign checking"))
foreign_category, _ = api("/categories", 201, "POST", other, {"name": "Private", "scope": "EXPENSE"})
main_id = main["id"]
assert main_headers["ETag"] == '"0"' and main["balance"] == "0.10"
assert {row["id"] for row in api("/accounts", access=owner)[0]["items"]} == {main_id}
api(f"/accounts/{foreign['id']}", 404, access=owner)
api(f"/accounts/{foreign['id']}", 404, "PATCH", owner, {"name": "Denied", "type": "CASH"},
    **{"If-Match": '"0"'})
api(f"/categories/{foreign_category['id']}", 404, "DELETE", owner, **{"If-Match": '"0"'})
add(owner, entry(foreign["id"]), expected=404)
add(owner, entry(main_id, categoryId=foreign_category["id"]), expected=404)
api("/categories", access=owner)
category, cat_headers = api("/categories", 201, "POST", owner, {"name": "Test coffee", "scope": "BOTH"})
category_id = category["id"]
category, cat_headers = api(f"/categories/{category_id}", 200, "PATCH", owner,
                            {"name": "Test coffee purchases", "scope": "EXPENSE"}, **{"If-Match": cat_headers["ETag"]})
api(f"/accounts/{main_id}", 428, "PATCH", owner, {"name": "No revision", "type": "CHECKING"})
main, main_headers = api(f"/accounts/{main_id}", 200, "PATCH", owner,
                         {"name": "Updated checking", "type": "SAVINGS"}, **{"If-Match": main_headers["ETag"]})
api(f"/accounts/{main_id}", 412, "PATCH", owner, {"name": "Stale", "type": "CASH"}, **{"If-Match": '"0"'})
print("PASS: account and category CRUD, revision checks, starter categories and owner isolation", flush=True)

base = entry(main_id, categoryId=category_id, sourceRef="test-source")
api("/transactions", 400, "POST", owner, base)
key = str(uuid4())
with ThreadPoolExecutor(max_workers=2) as executor:
    futures = [executor.submit(add, owner, base, key) for _ in range(2)]
    first, replay = [future.result() for future in futures]
expense, expense_headers = first
assert expense == replay[0] and expense_headers["ETag"] == '"0"'
add(owner, {**base, "amount": "0.11"}, key, expected=409)
assert add(owner, {**base, "sourceRef": None}, expected=409)[0]["code"] == "POSSIBLE_DUPLICATE"
assert add(owner, {**base, "merchant": "Changed label"}, expected=409)[0]["code"] == "SOURCE_REFERENCE_EXISTS"
duplicate, duplicate_headers = add(owner, {**base, "sourceRef": None, "allowDuplicate": True})
assert duplicate["id"] != expense["id"]
api(f"/transactions/{duplicate['id']}", 204, "DELETE", owner, **{"If-Match": duplicate_headers["ETag"]})
assert add(owner, {**base, "amount": 0.1}, expected=400)[0]["code"] == "INVALID_REQUEST"
add(owner, {**base, "amount": "0.001"}, expected=400)
add(owner, {**base, "postedOn": "2024-12-31"}, expected=400)
add(owner, {**base, "direction": "INCOME"}, expected=400)
foreign_entry, _ = add(other, entry(foreign["id"], merchant="Foreign transaction"))
api(f"/transactions/{foreign_entry['id']}", 404, access=owner)
api(f"/transactions/{foreign_entry['id']}/history", 404, access=owner)
api(f"/transactions/{foreign_entry['id']}", 404, "DELETE", owner, **{"If-Match": '"0"'})
print("PASS: concurrent idempotency, matching-entry confirmation, legal amounts and transaction ownership", flush=True)

for amount in ("0.20", "0.30"):
    add(owner, entry(main_id, merchant="Test income " + amount, direction="INCOME", amount=amount))
summary, _ = api(f"/accounts/{main_id}", access=owner)
assert (summary["balance"], summary["totalIncome"], summary["totalExpense"], summary["transactionCount"]) == (
    "0.50", "0.50", "0.10", 3
)
precise, _ = api("/accounts", 201, "POST", owner, account("Large balance", opening="999999999999999.99"))
add(owner, entry(precise["id"], merchant="One paisa", direction="INCOME", amount="0.01"))
assert api(f"/accounts/{precise['id']}", access=owner)[0]["balance"] == "1000000000000000.00"
kwd, _ = api("/accounts", 201, "POST", owner, account("Kuwaiti cash", "KWD", "-0.010"))
add(owner, entry(kwd["id"], merchant="One fils", direction="INCOME", amount="0.001"))
assert api(f"/accounts/{kwd['id']}", access=owner)[0]["balance"] == "-0.009"

first_page = filter_transactions(owner, accountId=main_id, limit=1)
second_page = filter_transactions(owner, accountId=main_id, limit=1, cursor=first_page["nextCursor"])
third_page = filter_transactions(owner, accountId=main_id, limit=1, cursor=second_page["nextCursor"])
assert len({page["items"][0]["id"] for page in (first_page, second_page, third_page)}) == 3
assert third_page["nextCursor"] is None
assert [row["amount"] for row in filter_transactions(owner, accountId=main_id, sort="lowest")["items"]] == [
    "0.10", "0.20", "0.30"
]
assert len(filter_transactions(owner, search="CAFÉ", categoryId=category_id, direction="EXPENSE",
                               to="2025-03-11", **{"from": "2025-03-10"})["items"]) == 1
assert filter_transactions(owner, to="2025-03-10")["items"] == []
api("/transactions?" + urlencode({"accountId": main_id, "cursor": first_page["nextCursor"], "sort": "oldest"}),
    400, access=owner)
api("/transactions?" + urlencode({"cursor": first_page["nextCursor"]}), 400, access=other)
api("/transactions?sort=highest", 400, access=owner)
api("/transactions?limit=101", 400, access=owner)
print("PASS: exact multi-currency balances, search, date and category filters, stable keyset pagination", flush=True)

tx_path = f"/transactions/{expense['id']}"
expense, revised = api(tx_path, 200, "PATCH", owner, {**base, "amount": "0.15"},
                       **{"If-Match": expense_headers["ETag"]})
assert expense["revision"] == 1 and expense["amount"] == "0.15"
api(tx_path, 412, "PATCH", owner, base, **{"If-Match": '"0"'})
assert api(f"/accounts/{main_id}", access=owner)[0]["balance"] == "0.45"
api(f"/categories/{category_id}", 204, "DELETE", owner, **{"If-Match": cat_headers["ETag"]})
api(f"/accounts/{main_id}", 204, "DELETE", owner, **{"If-Match": main_headers["ETag"]})
assert api(f"/accounts/{main_id}", access=owner)[0]["archived"]
add(owner, entry(main_id), expected=409)
api(tx_path, 204, "DELETE", owner, **{"If-Match": revised["ETag"]})
assert api(f"/accounts/{main_id}", access=owner)[0]["balance"] == "0.60"
history, _ = api(tx_path + "/history", access=owner)
assert [row["action"] for row in history["items"]] == ["DELETED", "UPDATED", "CREATED"]
assert [row["transaction"]["amount"] for row in history["items"]] == ["0.15", "0.15", "0.10"]
assert filter_transactions(owner, includeDeleted="true", search="Test café")["items"][0]["deleted"]
export, export_headers = api("/users/me/export", access=owner)
financial = export["financial"]
assert export["profile"]["email"] == owner_email and "attachment" in export_headers["Content-Disposition"]
assert {row["id"] for row in financial["accounts"]} == {main_id, precise["id"], kwd["id"]}
assert len(financial["transactions"]) == 6 and len(financial["history"]) == 9
assert all(row["id"] != foreign_entry["id"] for row in financial["transactions"])
assert add(owner, base, key)[0] == first[0]
for access in (owner, other):
    api("/users/me", 204, "DELETE", access, {"password": PASSWORD})
    api("/accounts", 401, access=access)
contract, _ = api("/openapi")
assert contract["paths"]["/api/v1/transactions"]["post"]["security"] == [{"accessToken": []}]
print("PASS: edit/delete history, archive policy, owner export, deletion cascade and OpenAPI", flush=True)
