"""Bounded subprocess for a local Ollama request."""
import json
import os
import sys
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def main():
    values = json.load(sys.stdin)
    payload = {
        "model": os.environ["ASSISTANT_OLLAMA_MODEL"],
        "stream": False,
        "options": {"temperature": 0, "num_predict": 24},
        "format": {
            "type": "object",
            "additionalProperties": False,
            "required": ["trend"],
            "properties": {"trend": {"enum": ["higher", "lower", "unchanged"]}},
        },
        "system": "Compare current spending with previous spending. Return the trend as JSON.",
        "prompt": json.dumps(values),
    }
    url = os.environ["ASSISTANT_OLLAMA_URL"].rstrip("/") + "/api/generate"
    request = Request(url, data=json.dumps(payload).encode(), headers={"Content-Type": "application/json"})
    opener = build_opener(ProxyHandler({}), NoRedirect())
    with opener.open(request, timeout=1) as response:
        raw = response.read(8193)
    if len(raw) > 8192:
        raise ValueError("Response exceeds limit")
    parsed = json.loads(raw)
    if parsed.get("done") is True and isinstance(parsed.get("response"), str):
        print(json.dumps(json.loads(parsed["response"])))


if __name__ == "__main__":
    main()
