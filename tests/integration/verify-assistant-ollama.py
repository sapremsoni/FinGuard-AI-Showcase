"""Connected timeout and invalid-response checks with a synthetic local Ollama HTTP server."""
import os
import subprocess
import time

from assistant_fixture import ROOT, account, api, entry, user

FIXTURE = """
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import time

class Ollama(BaseHTTPRequestHandler):
    def do_POST(self):
        payload = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        values = json.loads(payload["prompt"])
        assert self.path == "/api/generate" and set(values) == {"current", "previous"}
        assert values["previous"] == "0.00" and "tools" not in payload
        self.send_response(200)
        self.end_headers()
        if values["current"] == "45.50":
            self.wfile.flush()
            time.sleep(6)
            return
        trend = "higher" if values["current"] == "44.50" else "lower"
        self.wfile.write(json.dumps({"done": True, "response": json.dumps({"trend": trend})}).encode())

ThreadingHTTPServer(("127.0.0.1", 11434), Ollama).serve_forever()
"""


def compose(env, *args):
    subprocess.run(["docker", "compose", *args], check=True, env=env)


def ask(token, path, day, currency="INR"):
    return api(path, 201, "POST", token, {"question": "Spending", "from": f"2024-03-{day:02d}",
        "to": f"2024-03-{day + 1:02d}", "currency": currency})["answer"]


owner = user()
wallet = account(owner, "INR")
conversation = api(ROOT, 201, "POST", owner, {"title": "Interpretation test"})
path = ROOT + "/" + conversation["id"] + "/messages"
for day, amount in ((3, "44.50"), (13, "45.50"), (23, "46.50")):
    entry(owner, wallet, f"2024-03-{day:02d}", amount)
baseline = {day: ask(owner, path, day) for day in (3, 13, 23)}
assert all(answer["interpretation"] is None and answer["status"] == "ANSWERED" for answer in baseline.values())
defaults = {**os.environ, "ASSISTANT_OLLAMA_ENABLED": "false"}
enabled = {**defaults, "ASSISTANT_OLLAMA_ENABLED": "true", "ASSISTANT_OLLAMA_MODEL": "synthetic-fixture",
           "ASSISTANT_OLLAMA_URL": "http://127.0.0.1:11434"}
try:
    compose(enabled, "up", "-d", "--no-build", "--no-deps", "--wait", "ml", "backend")
    compose(enabled, "exec", "-d", "ml", "python", "-c", FIXTURE)
    compose(enabled, "exec", "-T", "ml", "python", "-c", """
import socket
import time

for attempt in range(30):
    try:
        with socket.create_connection(("127.0.0.1", 11434), .2):
            break
    except OSError:
        time.sleep(.1)
else:
    raise RuntimeError("Ollama fixture never started")
""")
    valid = ask(owner, path, 3)
    assert valid == {**baseline[3], "interpretation": "Spending was higher compared with the preceding period."}
    start = time.monotonic()
    assert ask(owner, path, 13) == baseline[13]
    elapsed = time.monotonic() - start
    assert 0.7 < elapsed < 3.5, elapsed
    assert ask(owner, path, 23) == baseline[23]
    print(f"PASS: hosted-local fixture, invalid trend and stalled body ({elapsed:.2f}s), unchanged verified facts")
finally:
    compose(defaults, "up", "-d", "--no-build", "--no-deps", "--wait", "ml", "backend")
