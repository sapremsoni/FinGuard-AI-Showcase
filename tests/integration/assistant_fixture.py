"""Shared synthetic assistant API fixtures."""
import json
import os
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
ROOT = "/assistant/conversations"
PASSWORD = "Assistant synthetic fixture 47"


def api(path, status=200, method="GET", token=None, body=None, headers=None):
    request_headers = {"Origin": BASE, **(headers or {})}
    if token:
        request_headers["Authorization"] = "Bearer " + token
    if body is not None and not isinstance(body, bytes):
        request_headers["Content-Type"] = "application/json"
        body = json.dumps(body).encode()
    try:
        response = urlopen(Request(BASE + "/api/v1" + path, method=method, headers=request_headers,
                                   data=body), timeout=8)
    except HTTPError as error:
        response = error
    with response:
        raw = response.read()
        payload = json.loads(raw) if raw else None
        assert response.status == status, (path, response.status, status, payload)
        return payload


def user():
    credentials = {"email": f"assistant-{uuid4().hex}@example.test", "password": PASSWORD}
    api("/auth/register", 201, "POST", body={**credentials, "displayName": "Assistant integration"})
    return api("/auth/login", method="POST", body=credentials)["accessToken"]


def account(token, currency):
    return api("/accounts", 201, "POST", token, {"name": f"{currency} fixture wallet", "type": "CHECKING",
        "currency": currency, "openingDate": "2023-01-01", "openingAmount": "0.00"})["id"]


def entry(token, wallet, date, amount, category=None, direction="EXPENSE", merchant=None):
    return api("/transactions", 201, "POST", token, {"accountId": wallet, "postedOn": date,
        "amount": amount, "direction": direction, "categoryId": category, "merchant": merchant or uuid4().hex},
        {"Idempotency-Key": str(uuid4())})
