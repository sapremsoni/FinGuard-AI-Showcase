"""Check authenticated SSE completion and error-free async redispatch."""
from datetime import datetime, timezone
import json
import subprocess
from urllib.request import Request, urlopen

from assistant_fixture import BASE, api, user

since = datetime.now(timezone.utc).isoformat()
path = "/notifications/stream"
api(path, 401)
token = user()
with urlopen(Request(BASE + "/api/v1" + path, headers={
        "Authorization": "Bearer " + token,
        "Accept": "text/event-stream",
        "Last-Event-ID": "999999999",
}), timeout=8) as response:
    assert response.status == 200
    lines = response.read().decode().splitlines()
    assert "event:resync" in lines
    assert [json.loads(line[5:]) for line in lines if line.startswith("data:")] == [{"lastEventId": "0"}]
logs = subprocess.check_output(["docker", "compose", "logs", "--no-color", "--since", since, "backend"], text=True)
assert "AuthorizationDeniedException" not in logs
assert "response is already committed" not in logs
print("PASS: initial stream authentication, resync, clean EOF and async redispatch")
