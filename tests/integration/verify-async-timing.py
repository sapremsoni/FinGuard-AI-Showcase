"""Measure fraud completion on the quiet Phase 15 functional project."""
from collections import Counter
import json
import math
import os
import subprocess
import time
from uuid import UUID

from assistant_fixture import BASE, account, api, entry, user

assert os.environ["COMPOSE_PROJECT_NAME"] == "finguard-phase15"
assert BASE == "http://127.0.0.1:3115"


def sql(statement):
    return subprocess.check_output(
        ["docker", "compose", "exec", "-T", "postgres", "sh", "-ec",
         'exec psql -XAtq -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'],
        text=True, input=statement).strip()


token = user()
owner = UUID(api("/users/me", token=token)["id"])
wallet = account(token, "INR")
for index in range(1, 11):
    entry(token, wallet, f"2024-05-{index:02d}", "250.00", merchant=f"Synthetic queue timing {index}")
deadline = time.monotonic() + 30
while True:
    rows = json.loads(sql(f"""
        SELECT coalesce(json_agg(json_build_object(
            'ms',round(extract(epoch FROM evaluated_at-queued_at)*1000,3),
            'method',method
        )), '[]'::json)::text
        FROM fraud_evaluations
        WHERE owner_id='{owner}' AND evaluated_at IS NOT NULL;
        """))
    if len(rows) == 10:
        break
    assert time.monotonic() < deadline, "Quiet fraud queue did not complete all ten writes"
    time.sleep(0.25)
latencies = sorted(row["ms"] for row in rows)
methods = Counter(row["method"] for row in rows)
assert methods["MODEL_AND_RULES"], "Quiet INR probe did not reach the model path"
print(json.dumps({"samples": len(rows), "method_counts": methods,
    "completion_ms": {f"p{p}": latencies[math.ceil(p * len(rows) / 100) - 1] for p in (50, 95, 99)}}))
