"""Synthetic Phase 15 benchmark. Start only on the dedicated clean load project."""
import argparse
from base64 import b64encode, urlsafe_b64encode
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
import hashlib
from http.client import HTTPConnection, HTTPException
import json
import math
import os
from pathlib import Path
import random
import subprocess
import tempfile
import threading
import time
from uuid import UUID, uuid4

PORT = 3125
PROJECT = "finguard-phase15-load"
MIX = ["list", "summary", "list", "write", "list", "summary", "list", "write", "summary", "list"]


def run(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)


def compose(env, *args, **kwargs):
    return run("docker", "compose", *args, env=env, **kwargs)


def sql(env, query):
    return compose(env, "exec", "-T", "postgres", "sh", "-ec",
                   'exec psql -XAtq -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"',
                   input=query, text=True, stdout=subprocess.PIPE).stdout.strip()


def fixture_id(kind, number):
    return str(UUID(int=(kind << 120) + number))


def seed(env):
    query = """
    BEGIN;
    CREATE TEMP TABLE load_owners AS
      SELECT i, ('01000000-0000-0000-0000-' || lpad(to_hex(i),12,'0'))::uuid owner,
        ('02000000-0000-0000-0000-' || lpad(to_hex(i),12,'0'))::uuid account,
        ('03000000-0000-0000-0000-' || lpad(to_hex(i),12,'0'))::uuid session
      FROM generate_series(1,500) i;
    INSERT INTO users(id,email,display_name,password_hash)
      SELECT owner,'phase15-'||i||'@example.test','Synthetic Phase 15 '||i,'disabled-fixture-login' FROM load_owners;
    INSERT INTO user_roles SELECT owner,'USER' FROM load_owners;
    INSERT INTO sessions(id,user_id,expires_at) SELECT session,owner,now()+interval '1 hour' FROM load_owners;
    INSERT INTO financial_accounts(id,owner_id,name,currency,type,opening_amount,opening_date)
      SELECT account,owner,'Synthetic wallet','USD','CHECKING',0,date '2024-01-01' FROM load_owners;
    INSERT INTO transactions(id,owner_id,account_id,posted_on,direction,amount,merchant)
      SELECT gen_random_uuid(),owner,account,date '2024-01-01'+(j % 365),
        CASE WHEN j % 5 = 0 THEN 'INCOME' ELSE 'EXPENSE' END, (j % 90)+1,'Synthetic merchant '||(j % 50)
      FROM load_owners CROSS JOIN generate_series(1,500) j;
    UPDATE fraud_evaluations SET evaluated_at=queued_at,method='RULES_ONLY',classification='REGULAR'
      WHERE owner_id IN (SELECT owner FROM load_owners);
    COMMIT;
    ANALYZE;
    SELECT count(*) || ' users, ' || (SELECT count(*) FROM transactions) || ' transactions' FROM users;
    """
    assert sql(env, "SELECT count(*) FROM users;") == "0", "Benchmark requires a fresh project"
    result = sql(env, query)
    assert result == "500 users, 250000 transactions", result
    print(result, flush=True)


def tokens(private_key):
    def encode(data):
        return urlsafe_b64encode(data).rstrip(b"=")

    public = run("openssl", "pkey", "-in", str(private_key), "-pubout", "-outform", "DER",
                 capture_output=True).stdout
    kid = hashlib.sha256(b64encode(public)).hexdigest()[:24]
    now = int(time.time())
    result = {}
    for i in range(1, 501):
        header = {"alg": "RS256", "kid": kid}
        claims = {"sub": fixture_id(1, i), "sid": fixture_id(3, i), "iss": "finguard",
                  "aud": ["finguard-api"], "iat": now, "exp": now + 900}
        body = b".".join(encode(json.dumps(item).encode()) for item in (header, claims))
        signature = run("openssl", "dgst", "-sha256", "-sign", str(private_key),
                        input=body, capture_output=True).stdout
        result[i] = (body + b"." + encode(signature)).decode()
    return result


def request(client, token, method, path, body=None, headers=None):
    client.request(method, "/api/v1" + path, body=body, headers={
        "Authorization": "Bearer " + token, **(headers or {})})
    response = client.getresponse()
    return response.status, response.read()


def transaction(client, token, account, merchant):
    payload = json.dumps({"accountId": account, "postedOn": "2024-12-31",
                          "amount": "13.57", "direction": "EXPENSE", "merchant": merchant})
    return request(client, token, "POST", "/transactions", payload, {
        "Content-Type": "application/json", "Idempotency-Key": str(uuid4())})


def percentiles(values):
    ordered = sorted(values)
    return {f"p{p}": round(ordered[math.ceil(len(ordered) * p / 100) - 1], 3)
            for p in (50, 95, 99)} if ordered else {}


def measure(keys, warmup, duration):
    def worker(index):
        rng = random.Random(1500 + index)
        pool = list(range(1 + index, 501, 25))
        step = index
        client = HTTPConnection("127.0.0.1", PORT, timeout=8)
        try:
            barrier.wait()
            while time.monotonic() < stop:
                op = MIX[step % len(MIX)]
                owner = pool[rng.randrange(len(pool))]
                account = fixture_id(2, owner)
                started = time.monotonic()
                step += 1
                try:
                    if op == "write":
                        code, _ = transaction(client, keys[owner], account, f"Load {index}-{instance}-{step}")
                    else:
                        path = (f"/transactions?limit=25&accountId={account}" if op == "list" else
                                f"/analytics/summary?from=2024-01-01&to=2024-12-31&accountId={account}&currency=USD")
                        code, _ = request(client, keys[owner], "GET", path)
                except (OSError, HTTPException) as error:
                    code = type(error).__name__
                    client.close()
                if start <= started < stop:
                    counts[index][(op, str(code))] += 1
                    if code == (201 if op == "write" else 200):
                        results[index][op].append((time.monotonic() - started) * 1000)
        finally:
            client.close()

    started = time.monotonic()
    start, stop = started + warmup, started + warmup + duration
    barrier = threading.Barrier(25)
    counts = [Counter() for _ in range(25)]
    results = [defaultdict(list) for _ in range(25)]
    instance = uuid4().hex
    with ThreadPoolExecutor(max_workers=25) as workers:
        list(workers.map(worker, range(25)))
    total_counts = sum(counts, Counter())
    values = {op: [v for result in results for v in result[op]] for op in set(MIX)}
    total = sum(total_counts.values())
    success = sum(map(len, values.values()))
    return {"warmup_seconds": warmup, "measurement_seconds": duration, "clients": 25,
            "requests": total, "requests_per_second": round(total / duration, 3),
            "successes": success, "successful_requests_per_second": round(success / duration, 3),
            "errors": total - success, "latency_ms": percentiles(sum(values.values(), [])),
            "by_operation": {op: {"latency_ms": percentiles(values[op]),
                                  "statuses": {status: count for (kind, status), count in total_counts.items()
                                               if kind == op}} for op in sorted(values)}}


def queues(env):
    raw = sql(env, """
        SELECT json_build_object(
          'fraud_pending', (SELECT count(*) FROM fraud_evaluations WHERE evaluated_at IS NULL),
          'fraud_oldest_ms', (SELECT coalesce(round(1000*extract(epoch FROM now()-min(queued_at))),0)
                              FROM fraud_evaluations WHERE evaluated_at IS NULL),
          'outbox_pending', (SELECT count(*) FROM notification_outbox WHERE processed_at IS NULL),
          'outbox_oldest_ms', (SELECT coalesce(round(1000*extract(epoch FROM now()-min(created_at))),0)
                               FROM notification_outbox WHERE processed_at IS NULL))::text;
        """)
    return json.loads(raw)


def completions(env, start, end):
    raw = sql(env, f"""
        WITH completed AS (
          SELECT 'fraud' AS kind, extract(epoch FROM evaluated_at-queued_at)*1000 AS ms
            FROM fraud_evaluations WHERE evaluated_at>queued_at
              AND queued_at >= '{start.isoformat()}' AND queued_at < '{end.isoformat()}'
          UNION ALL
          SELECT 'outbox', extract(epoch FROM processed_at-created_at)*1000
            FROM notification_outbox WHERE processed_at IS NOT NULL
              AND created_at >= '{start.isoformat()}' AND created_at < '{end.isoformat()}'
        )
        SELECT coalesce(json_object_agg(kind,json_build_object('count',n,'ms',quantiles)), json_build_object())
        FROM (SELECT kind,count(*) n,percentile_disc(ARRAY[0.5,0.95,0.99])
              WITHIN GROUP (ORDER BY round(ms,3)) quantiles FROM completed GROUP BY kind) summary;
        """)
    return json.loads(raw)


def streams(env, keys):
    connect, delivery = [], []
    for owner in range(1, 11):
        key = keys[owner]
        client = HTTPConnection("127.0.0.1", PORT, timeout=8)
        try:
            head_status, head_data = request(client, key, "GET", "/notifications")
            assert head_status == 200
            cursor = json.loads(head_data)["lastEventId"]
        finally:
            client.close()
        source = str(uuid4())
        stream = HTTPConnection("127.0.0.1", PORT, timeout=8)
        try:
            started = time.monotonic()
            stream.request("GET", "/api/v1/notifications/stream", headers={
                "Authorization": "Bearer " + key, "Last-Event-ID": cursor, "Accept": "text/event-stream"})
            response = stream.getresponse()
            assert response.status == 200 and response.readline().startswith(b":connected")
            connect.append((time.monotonic() - started) * 1000)
            queued = time.monotonic()
            sql(env, f"""INSERT INTO notification_outbox(owner_id,kind,event_key,source_id,event_code)
                VALUES ('{fixture_id(1, owner)}','BUDGET','load-stream:{source}','{source}','THRESHOLD');""")
            for line in iter(response.readline, b""):
                if line.startswith(b"data:") and json.loads(line[5:]).get("sourceId") == source:
                    delivery.append((time.monotonic() - queued) * 1000)
                    break
            else:
                raise RuntimeError("Stream closed before notification delivery")
        finally:
            stream.close()
    return {"samples": len(delivery), "connect_ms": percentiles(connect),
            "fixture_enqueue_to_frame_ms": percentiles(delivery)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("network_override")
    parser.add_argument("output", type=Path)
    parser.add_argument("--warmup", type=int, default=120)
    parser.add_argument("--duration", type=int, default=600)
    args = parser.parse_args()
    assert args.warmup >= 0 and args.duration > 0
    with tempfile.TemporaryDirectory(prefix="finguard-phase15-key-") as temporary:
        key = Path(temporary) / "load.pem"
        run("openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048",
            "-out", str(key), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        der = run("openssl", "pkcs8", "-topk8", "-nocrypt", "-in", str(key), "-outform", "DER",
                  capture_output=True).stdout
        env = {**os.environ, "COMPOSE_PROJECT_NAME": PROJECT, "FINGUARD_PORT": str(PORT),
               "FINGUARD_BIND_ADDRESS": "127.0.0.1", "MAILPIT_PORT": "8125",
               "APP_PUBLIC_ORIGIN": f"http://127.0.0.1:{PORT}",
               "AUTH_SIGNING_KEY": b64encode(der).decode(), "AUTH_ACCESS_TTL": "PT15M",
               "COMPOSE_FILE": f"docker-compose.yml:{args.network_override}", "ASSISTANT_OLLAMA_ENABLED": "false"}
        compose(env, "up", "--build", "-d", "--wait")
        seed(env)
        keys = tokens(key)
        client = HTTPConnection("127.0.0.1", PORT, timeout=8)
        try:
            assert request(client, keys[1], "GET", "/users/me")[0] == 200
        finally:
            client.close()
        print(f"Starting {args.warmup}s warm-up and {args.duration}s measurement", flush=True)
        origin = time.monotonic()
        measurement_start = datetime.now(timezone.utc) + timedelta(seconds=args.warmup)
        measurement_end = measurement_start + timedelta(seconds=args.duration)
        samples = []
        stopped = threading.Event()

        def monitor():
            while not stopped.is_set():
                elapsed = time.monotonic() - origin
                sample = {"elapsed_seconds": round(elapsed, 3), **queues(env)}
                samples.append(sample)
                if (len(samples) - 1) % 6 == 0:
                    print(json.dumps(sample), flush=True)
                stopped.wait(10)

        with ThreadPoolExecutor(max_workers=1) as executor:
            future = executor.submit(monitor)
            try:
                report = measure(keys, args.warmup, args.duration)
            finally:
                stopped.set()
                future.result()
        report.update({"timestamp_utc": datetime.now(timezone.utc).isoformat(),
                       "queue_samples": samples, "queue_at_end": queues(env),
                       "async_completions_at_end": completions(env, measurement_start, measurement_end),
                       "persisted_transactions": int(sql(env, "SELECT count(*) FROM transactions;"))})
        args.output.write_text(json.dumps(report, indent=2) + "\n")
        print(json.dumps({k: v for k, v in report.items() if k != "queue_samples"}), flush=True)
        report["stream"] = streams(env, keys)
        args.output.write_text(json.dumps(report, indent=2) + "\n")
        print(json.dumps(report["stream"]), flush=True)


if __name__ == "__main__":
    main()
