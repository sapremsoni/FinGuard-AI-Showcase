import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest
from fastapi.testclient import TestClient

from app.main import create_app

TOKEN = "test-fixture-assistant-service-token-only"
PATH = "/internal/v1/assistant/explain"
VALUES = {"current": "44.50", "previous": "16.00"}
AUTHORIZATION = {"Authorization": f"Bearer {TOKEN}"}


@pytest.fixture
def client():
    with TestClient(create_app(TOKEN)) as connection:
        yield connection


def test_disabled_and_request_allowlist(client, monkeypatch):
    monkeypatch.delenv("ASSISTANT_OLLAMA_ENABLED", raising=False)
    assert client.post(PATH, json=VALUES).status_code == 401
    assert client.post(PATH, headers=AUTHORIZATION, json=VALUES).json() == {"trend": None}
    for untrusted in ("question", "document", "owner"):
        assert client.post(PATH, headers=AUTHORIZATION,
                           json={**VALUES, untrusted: "untrusted payload"}).status_code == 422


@pytest.mark.parametrize(("mode", "expected"), [("valid", "higher"), ("wrong", None),
                                                 ("invalid", None), ("timeout", None)])
def test_local_interpretation_matches_facts_and_is_bounded(client, monkeypatch, mode, expected):
    requests = []

    class OllamaFixture(BaseHTTPRequestHandler):
        def do_POST(self):
            requests.append((self.path, json.loads(self.rfile.read(int(self.headers["Content-Length"])))))
            self.send_response(200)
            self.end_headers()
            if mode == "timeout":
                time.sleep(3)
                return
            trend = "higher" if mode == "valid" else "lower"
            result = {"trend": trend}
            if mode == "invalid":
                result = {"trend": "higher", "claim": "Spend 999999"}
            self.wfile.write(json.dumps({"done": True, "response": json.dumps(result)}).encode())

    with ThreadingHTTPServer(("127.0.0.1", 0), OllamaFixture) as server:
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            monkeypatch.setenv("ASSISTANT_OLLAMA_ENABLED", "true")
            monkeypatch.setenv("ASSISTANT_OLLAMA_URL", f"http://127.0.0.1:{server.server_port}")
            monkeypatch.setenv("ASSISTANT_OLLAMA_MODEL", "fixture")
            started = time.monotonic()
            response = client.post(PATH, headers=AUTHORIZATION, json=VALUES)
            assert time.monotonic() - started < 2
            assert response.status_code == 200 and response.json() == {"trend": expected}
            assert len(requests) == 1
            path, payload = requests[0]
            assert path == "/api/generate"
            assert json.loads(payload["prompt"]) == VALUES
            assert payload["stream"] is False and "tools" not in payload
        finally:
            server.shutdown()
            worker.join()
