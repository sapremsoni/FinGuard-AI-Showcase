"""Check Phase 14 boundary controls at the local ingress."""
import subprocess
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

from assistant_fixture import BASE, api, user


def request(path, status, *, data=None, headers=None):
    try:
        response = urlopen(Request(BASE + path, headers=headers or {}, data=data), timeout=8)
    except HTTPError as error:
        response = error
    with response:
        assert response.status == status, (path, response.status, status)
        assert response.headers["X-Content-Type-Options"] == "nosniff"
        return response.read()


token = user()
for raw in (b'{"kind":"FRAUD","enabled":false,"enabled":true}',
            b'{"kind":"FRAUD","enabled":false} {}'):
    api("/notification-preferences", 400, "PATCH", token, raw, {"Content-Type": "application/json"})

marker = "synthetic-private-" + uuid4().hex
api("/notifications/stream?access_token=" + marker, 401)
assert marker.encode() not in request("/" + marker + "?value=" + marker, 404)
request("/api/v1/documents", 401, data=b"invalid multipart", headers={
    "Content-Type": "multipart/form-data; boundary=fixture"})
upload = (b'--fixture\r\nContent-Disposition: form-data; name="file"; filename="synthetic.pdf"\r\n'
          b'Content-Type: application/pdf\r\n\r\n%PDF-' + bytes(2 * 1024 * 1024) + b'\r\n--fixture--\r\n')
request("/api/v1/documents", 413, data=upload, headers={
    "Content-Type": "multipart/form-data; boundary=fixture", "Authorization": "Bearer " + token})
request("/api/v1/notifications", 413, data=bytes(33 * 1024))
logs = subprocess.check_output(["docker", "compose", "logs", "--no-color", "frontend", "backend"], text=True)
assert marker not in logs and token not in logs
print("PASS: strict JSON, bearer-only stream, authorization before multipart parsing, upload limits, ingress log redaction")
