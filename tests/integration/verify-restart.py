"""Verify retained owner data and authorization after a full Compose stop/start."""
import os
import subprocess
import time

from assistant_fixture import BASE, ROOT, account, api, entry, user

# The script stops and starts the selected project, so require an isolated phase stack.
isolated_origins = {
    "finguard-phase15": "http://127.0.0.1:3115",
    "finguard-phase16": "http://127.0.0.1:3116",
    "finguard-phase17": "http://127.0.0.1:3117",
}
assert isolated_origins.get(os.environ.get("COMPOSE_PROJECT_NAME")) == BASE


def compose(*args):
    subprocess.run(["docker", "compose", *args], check=True)


owner = user()
other = user()
wallet = account(owner, "USD")
transaction = entry(owner, wallet, "2024-04-08", "42.19", merchant="Synthetic restart record")
conversation = api(ROOT, 201, "POST", owner, {"title": "Synthetic restart history"})
upload = (f'--restart\r\nContent-Disposition: form-data; name="accountId"\r\n\r\n{wallet}\r\n'
          '--restart\r\nContent-Disposition: form-data; name="file"; filename="restart.csv"\r\n'
          'Content-Type: text/csv\r\n\r\nDate,Description,Amount\n2024-04-05,Synthetic restart rent,-20.00\n'
          '\r\n--restart--\r\n').encode()
job = api("/imports", 201, "POST", owner, upload, {"Content-Type": "multipart/form-data; boundary=restart"})
started = time.monotonic()
while True:
    items = api("/notifications", token=owner)["items"]
    notification = next((item for item in items if item["sourceId"] == job["id"]), None)
    if notification:
        break
    assert time.monotonic() - started < 15, "Import notification never arrived"
    time.sleep(0.2)

before = {
    "/accounts/" + wallet: api("/accounts/" + wallet, token=owner),
    "/transactions/" + transaction["id"]: api("/transactions/" + transaction["id"], token=owner),
    "/imports/" + job["id"]: api("/imports/" + job["id"], token=owner),
    ROOT: api(ROOT, token=owner),
    "/notifications": api("/notifications", token=owner),
}
try:
    compose("stop")
finally:
    compose("up", "--no-build", "-d", "--wait")
assert api("/health/ready") == {"status": "ready", "database": "ready", "ml": "ready"}
for path, previous in before.items():
    assert api(path, token=owner) == previous, f"Restored record changed at {path}"
for path in ("/accounts/" + wallet, "/transactions/" + transaction["id"], "/imports/" + job["id"],
             ROOT + "/" + conversation["id"] + "/messages"):
    api(path, 404, token=other)
assert all(item["id"] != notification["id"] for item in api("/notifications", token=other)["items"])
assert entry(owner, wallet, "2024-04-09", "5.00", merchant="Synthetic post restart write")["amount"] == "5.00"
print("PASS: complete stack restart retained sessions, account, ledger, import, assistant and inbox records")
print("PASS: foreign owner denied after restart and new writes succeeded")
