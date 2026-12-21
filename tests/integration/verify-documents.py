"""Exercise statement preview, atomic confirmation and document review on Compose."""
from concurrent.futures import ThreadPoolExecutor
import json
import os
from pathlib import Path
import re
import subprocess
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

BASE = os.getenv("FINGUARD_BASE_URL", "http://127.0.0.1:3000")
ORIGIN = os.getenv("APP_PUBLIC_ORIGIN", BASE)
FIXTURES = Path(__file__).resolve().parents[1] / "fixtures"
PASSWORD = "test-only document password 63"


def request(path, method="GET", access=None, body=None, **headers):
    headers = {"Origin": ORIGIN, **headers}
    if body is not None and not isinstance(body, bytes):
        headers["Content-Type"] = "application/json"
        body = json.dumps(body).encode()
    if access:
        headers["Authorization"] = "Bearer " + access
    query = Request(BASE + "/api/v1" + path, method=method, headers=headers, data=body)
    try:
        response = urlopen(query, timeout=18)
    except HTTPError as error:
        response = error
    with response:
        data = response.read()
        value = json.loads(data) if data and "json" in response.headers.get("Content-Type", "") else None
        return response.status, value, response.headers


def api(path, status=200, method="GET", access=None, body=None, **headers):
    actual, value, response_headers = request(path, method, access, body, **headers)
    assert actual == status, (method, path, actual, status, value.get("code") if isinstance(value, dict) else None)
    return value, response_headers


def upload(path, access, filename, content, media, status=201, **fields):
    boundary = uuid4().hex
    chunks = []
    for key, value in fields.items():
        chunks.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n'.encode())
    chunks.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{filename}"\r\n'
                  f'Content-Type: {media}\r\n\r\n'.encode() + content + b"\r\n")
    chunks.append(f"--{boundary}--\r\n".encode())
    return api(path, status, "POST", access, b"".join(chunks),
               **{"Content-Type": f"multipart/form-data; boundary={boundary}"})


def signup():
    email = f"document-{uuid4().hex[:12]}@example.test"
    user, _ = api("/auth/register", 201, "POST", body={
        "email": email, "password": PASSWORD, "displayName": "Document integration test",
    })
    session, _ = api("/auth/login", method="POST", body={"email": email, "password": PASSWORD})
    return user["id"], session["accessToken"]


def data(name):
    return (FIXTURES / name).read_bytes()


def preview(access, account, filename, contents, media="text/csv", status=201):
    return upload("/imports", access, filename, contents, media, status, accountId=account, profile="AUTO")


def csv_sheet(rows):
    return ("Date,Description,Amount\n" + "\n".join(rows) + "\n").encode()


def confirm_request(job, access, selected, key):
    return request(f"/imports/{job['id']}/confirm", "POST", access, {"rowIds": selected},
                   **{"If-Match": f'"{job["revision"]}"', "Idempotency-Key": key})


def confirm(job, access, selected, key=None, expected=200):
    status, value, _ = confirm_request(job, access, selected, key or uuid4().hex)
    assert status == expected, (status, expected, value.get("code"))
    return value


def rows(job, access):
    return api(f"/imports/{job['id']}/rows", access=access)[0]["items"]


def available_transactions(access):
    return api("/transactions", access=access)[0]["items"]


def sql_fixture(script):
    subprocess.run([
        "docker", "compose", "exec", "-T", "postgres", "sh", "-ec",
        'exec psql -Xq -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"',
    ], input=script, text=True, check=True, stdout=subprocess.DEVNULL)


owner_id, owner = signup()
_, other = signup()
account, _ = api("/accounts", 201, "POST", owner, {
    "name": "Document fixture account", "type": "CHECKING", "currency": "INR",
    "openingAmount": "100.00", "openingDate": "2025-01-01",
})
account_id = account["id"]
name = "synthetic-statement.csv"
statement = data(name)
preview(None, account_id, name, statement, status=401)
preview(other, account_id, name, statement, status=404)
preview(owner, account_id, "synthetic.txt", statement, status=415)
preview(owner, account_id, "../synthetic.csv", statement, status=400)
job, initial_headers = preview(owner, account_id, name, statement)
assert initial_headers["ETag"] == '"0"'
assert (job["status"], job["totalRows"], job["ready"], job["duplicate"], job["invalid"]) == ("READY", 5, 2, 1, 2)
assert available_transactions(owner) == []
assert api(f"/accounts/{account_id}", access=owner)[0]["balance"] == "100.00"
assert api("/imports", access=other)[0]["items"] == []
api(f"/imports/{job['id']}/rows", 404, access=other)
api(f"/imports/{job['id']}/errors", 404, access=other)
stage_rows = rows(job, owner)
assert [row["status"] for row in stage_rows] == ["READY", "READY", "DUPLICATE", "INVALID", "INVALID"]
assert stage_rows[0]["category"] == "Food & groceries"
assert stage_rows[4]["issueCode"] == "CURRENCY_MISMATCH"
selected = [row["id"] for row in stage_rows if row["status"] == "READY"]
confirm(job, other, selected, expected=404)
confirm(job, owner, [stage_rows[-1]["id"]], expected=400)
confirm({**job, "revision": 4}, owner, selected, expected=412)
report, headers = api(f"/imports/{job['id']}/errors", access=owner)
assert "attachment" in headers["Content-Disposition"] and len(report["rows"]) == 3
print("PASS: upload validation, ownership, normalized preview, categories and errors before any ledger writes", flush=True)

# A manual record saved after staging is rechecked at confirmation.
api("/transactions", 201, "POST", owner, {
    "accountId": account_id, "postedOn": "2025-03-02", "direction": "INCOME",
    "amount": "20.30", "merchant": "Synthetic Payroll",
}, **{"Idempotency-Key": uuid4().hex})
key = uuid4().hex
with ThreadPoolExecutor(max_workers=2) as pool:
    requests = [pool.submit(confirm, job, owner, selected, key) for _ in range(2)]
    first, second = [result.result() for result in requests]
assert first == second
assert (first["status"], first["imported"], first["duplicate"], first["ready"], first["revision"]) == (
    "CONFIRMED", 1, 2, 0, 1
)
assert api(f"/accounts/{account_id}", access=owner)[0]["balance"] == "120.20"
assert len(available_transactions(owner)) == 2
assert any(row["source"] == "STATEMENT" and row["amount"] == "0.10" for row in available_transactions(owner))
imported_ledger = available_transactions(owner)
virtual, _ = api("/virtual/accounts", 201, "POST", owner, {"name": "Isolation fixture", "currency": "INR"})
assert virtual["balance"] == "0.00"
api("/virtual/transactions", 200, "POST", owner, {
    "accountId": virtual["id"], "kind": "CREDIT", "amount": "22.40",
}, **{"Idempotency-Key": str(uuid4())})
assert available_transactions(owner) == imported_ledger
assert api(f"/accounts/{account_id}", access=owner)[0]["balance"] == "120.20"
assert api("/virtual", access=owner)[0]["accounts"][0]["balance"] == "22.40"
print("PASS: statement imports and virtual payments remain in separate ledgers", flush=True)
assert preview(owner, account_id, name, statement)[0]["id"] == job["id"]
confirm(job, owner, selected, expected=409)
confirm(job, owner, [selected[0]], key, expected=409)

pdf_name = "synthetic-text-statement.pdf"
pdf_job, _ = preview(owner, account_id, pdf_name, data(pdf_name), "application/pdf")
pdf_rows = rows(pdf_job, owner)
assert [row["direction"] for row in pdf_rows] == ["EXPENSE", "INCOME"]
pdf_confirmed = confirm(pdf_job, owner, [pdf_rows[0]["id"]])
assert (pdf_confirmed["imported"], pdf_confirmed["skipped"]) == (1, 1)
assert api(f"/accounts/{account_id}", access=owner)[0]["balance"] == "111.70"
print("PASS: real CSV and PDF imports, selected rows, racing duplicate detection and idempotent confirmation", flush=True)

# Fail row two of a test-only confirmation inside PostgreSQL and verify row one rolls back too.
suffix = uuid4().hex[:10]
reject = f"Rollback reject {suffix}"
rollback, _ = preview(owner, account_id, "rollback.csv", csv_sheet([
    f"2025-03-12,Rollback normal {suffix},1.50", f"2025-03-13,{reject},-2.30",
]))
rollback_ids = [row["id"] for row in rows(rollback, owner)]
assert len(rollback_ids) == 2 and re.fullmatch(r"[0-9a-f-]{36}", owner_id)
trigger = "finguard_test_import_" + suffix
sql_fixture(f"""
CREATE FUNCTION {trigger}() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.owner_id = '{owner_id}'::uuid AND NEW.source = 'STATEMENT' AND NEW.merchant = '{reject}' THEN
    RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Fixture interruption';
  END IF;
  RETURN NEW;
END;
$$;
CREATE TRIGGER {trigger} BEFORE INSERT ON transactions FOR EACH ROW EXECUTE FUNCTION {trigger}();
""")
rollback_key = uuid4().hex
try:
    confirm(rollback, owner, rollback_ids, rollback_key, expected=503)
    pending, _ = api(f"/imports/{rollback['id']}", access=owner)
    assert (pending["status"], pending["ready"], pending["imported"], pending["revision"]) == ("READY", 2, 0, 0)
    assert len(available_transactions(owner)) == 3
finally:
    sql_fixture(f"DROP TRIGGER IF EXISTS {trigger} ON transactions; DROP FUNCTION IF EXISTS {trigger}();")
assert confirm(rollback, owner, rollback_ids, rollback_key)["imported"] == 2
assert len(available_transactions(owner)) == 5

failed, _ = preview(owner, account_id, "bad.csv", b'Date,Description,Amount\n2025-03-02,"unterminated')
assert failed["status"] == "FAILED" and failed["errorCode"] == "INVALID_CSV"
scanned_name = "synthetic-no-text.pdf"
scanned, _ = preview(owner, account_id, scanned_name, data(scanned_name), "application/pdf")
assert scanned["status"] == "FAILED" and scanned["errorCode"] == "SCANNED_PDF"
preview(owner, account_id, "too-large.csv", b"x" * (2 * 1024 * 1024 + 1), status=413)
assert api("/imports?limit=1", access=owner)[0]["nextCursor"]
assert len(available_transactions(owner)) == 5
print("PASS: interrupted confirmation rolls back, retries safely, and malformed, scanned and oversized files are handled", flush=True)

invoice_name = "synthetic-invoice.pdf"
invoice, invoice_headers = upload("/documents", owner, invoice_name, data(invoice_name), "application/pdf")
doc_id = invoice["metadata"]["id"]
assert invoice["metadata"]["kind"] == "INVOICE"
assert "INR 16.50" in invoice["metadata"]["summary"] and "TAX INVOICE" in invoice["extractedText"]
api(f"/documents/{doc_id}", 404, access=other)
assert api("/documents", access=other)[0]["items"] == []
update = {"kind": "RECEIPT", "fields": [{"name": "total", "value": "INR 17.50"}]}
api(f"/documents/{doc_id}/extraction", 412, "PATCH", owner, update, **{"If-Match": '"1"'})
corrected, correction_headers = api(f"/documents/{doc_id}/extraction", 200, "PATCH", owner, update,
                                    **{"If-Match": invoice_headers["ETag"]})
assert corrected["metadata"]["classificationEvidence"] == "USER_CORRECTED"
assert corrected["metadata"]["fields"][0]["evidence"] == "USER_CORRECTED"
assert corrected["extractedText"] == invoice["extractedText"]
export, _ = api("/users/me/export", access=owner)
assert export["documentProcessing"]["documents"][0]["metadata"]["id"] == doc_id
assert job["id"] in [item["id"] for item in export["documentProcessing"]["imports"]]
api(f"/documents/{doc_id}", 204, "DELETE", owner, **{"If-Match": correction_headers["ETag"]})
api(f"/documents/{doc_id}", 404, access=owner)
control = "synthetic-active-marker.pdf"
assert upload("/documents", owner, control, data(control), "application/pdf", 422)[0]["code"] == "ACTIVE_PDF"
if os.getenv("FINGUARD_TEST_PARSER_OUTAGE") == "true":
    before_outage, _ = api("/imports", access=owner)
    subprocess.run(["docker", "compose", "stop", "ml"], check=True, stdout=subprocess.DEVNULL)
    try:
        unavailable, _ = preview(owner, account_id, "outage.csv",
                                 csv_sheet(["2025-04-01,Unavailable parser fixture,1.00"]), status=503)
        assert unavailable["code"] == "PARSER_UNAVAILABLE"
        assert api("/imports", access=owner)[0] == before_outage
    finally:
        subprocess.run(["docker", "compose", "start", "ml"], check=True, stdout=subprocess.DEVNULL)
    for _ in range(30):
        if api("/health/ready")[0]["ml"] == "ready":
            break
        time.sleep(0.5)
    else:
        raise AssertionError("Parser service did not recover")
    print("PASS: parser outage declines upload without creating a job and the service recovers", flush=True)

for access in (owner, other):
    api("/users/me", 204, "DELETE", access, {"password": PASSWORD})
    api("/imports", 401, access=access)
contract, _ = api("/openapi")
assert contract["paths"]["/api/v1/imports"]["post"]["security"] == [{"accessToken": []}]
print("PASS: private document extraction, field correction, owner export, deletion and versioned authorization", flush=True)
