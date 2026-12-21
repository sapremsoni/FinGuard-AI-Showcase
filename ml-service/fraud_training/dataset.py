"""Generate an isolated synthetic ledger and derive features in event order."""

import csv
from collections import defaultdict, deque
from dataclasses import asdict, dataclass, fields
from datetime import datetime, timedelta, timezone
from pathlib import Path
from random import Random

GENERATOR_VERSION = "1.0.0"
SEED = 271828
SPLITS = ("train", "validation", "test")
TYPES = ("UPI", "CARD", "CREDIT", "DEBIT", "TRANSFER")
PATTERNS = ("takeover", "duplicate", "amount", "rapid", "unfamiliar")
FEATURES = (
    "amount_inr", "amount_vs_prior_mean", "hour_sin", "hour_cos", "prior_hour_count",
    "prior_day_count", "history_count", "new_device", "new_location", "new_merchant",
    "recent_duplicate", *(f"type_{kind.lower()}" for kind in TYPES),
)


@dataclass(frozen=True)
class Transaction:
    transaction_id: str
    account_id: str
    timestamp: datetime
    kind: str
    amount_paise: int
    merchant: str
    device: str
    location: str
    fraud: int
    scenario: str


def generate(accounts: int = 500, seed: int = SEED) -> dict[str, list[Transaction]]:
    """Assign each account to one non-overlapping 120-day window."""
    if accounts < 5 or accounts % 5:
        raise ValueError("Account count must be a positive multiple of five")
    rng = Random(seed)
    origin = datetime(2024, 1, 1, tzinfo=timezone.utc)
    result = {split: [] for split in SPLITS}
    for index in range(accounts):
        cohort = int(index >= accounts * 3 // 5) + int(index >= accounts * 4 // 5)
        start = origin + timedelta(days=120 * cohort)
        account = f"synthetic-{index:05d}"
        income = rng.randint(2_000_000, 15_000_000)
        home = f"city-{rng.randrange(20)}"
        device = rng.choice(("android", "ios", "web"))
        merchants = rng.sample(range(120), 12)
        # Four monthly paydays plus ordinary, unevenly spaced activity.
        schedule = [day * 86400 + 10 * 3600 for day in (0, 30, 60, 90)]
        schedule.extend(
            rng.randrange(120) * 86400
            + rng.choices([rng.randrange(7, 23), rng.randrange(24)], [9, 1])[0] * 3600
            + rng.randrange(3600)
            for _ in range(96)
        )
        prior = None
        for offset, second in enumerate(sorted(schedule)):
            when = start + timedelta(seconds=second)
            payday = second in (36000, 30 * 86400 + 36000, 60 * 86400 + 36000, 90 * 86400 + 36000)
            kind = "CREDIT" if payday else rng.choices(TYPES, [45, 27, 5, 12, 11])[0]
            amount = income if payday else max(500, round(rng.lognormvariate(10.4, 1.15) * income / 5_000_000))
            merchant = "payroll" if payday else f"merchant-{rng.choice(merchants) if rng.random() < .84 else rng.randrange(120)}"
            current_device = device if rng.random() < .94 else rng.choice(("android", "ios", "web", "tablet"))
            location = home if rng.random() < .93 else f"city-{rng.randrange(20)}"
            fraud = int(prior is not None and not payday and rng.random() < .012)
            scenario = rng.choice(PATTERNS) if fraud else "normal"
            if prior is not None and not payday:
                # Ordinary retries, bursts, new devices, travel and larger purchases overlap fraud.
                variant = scenario if fraud else rng.choices(
                    ["normal", "duplicate", "rapid", "amount", "unfamiliar"], [96, .7, 1.3, 1.2, .8]
                )[0]
                if variant in ("duplicate", "rapid"):
                    when = min(when, prior.timestamp + timedelta(seconds=rng.randint(1, 180)))
                if variant == "duplicate":
                    kind, amount, merchant = prior.kind, prior.amount_paise, prior.merchant
                if variant in ("amount", "takeover"):
                    amount *= rng.randint(3, 12)
                if variant in ("unfamiliar", "takeover"):
                    current_device = rng.choice(("android", "ios", "web", "tablet"))
                    location = f"city-{rng.randrange(20)}"
            prior = Transaction(
                f"{account}-{offset:03d}", account, when, kind, amount, merchant,
                current_device, location, fraud, scenario,
            )
            result[SPLITS[cohort]].append(prior)
    for rows in result.values():
        rows.sort(key=lambda row: (row.timestamp, row.transaction_id))
    return result


def write_csv(path: Path, rows: list[Transaction]) -> None:
    with path.open("w", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fieldnames=[field.name for field in fields(Transaction)])
        writer.writeheader()
        writer.writerows(asdict(row) for row in rows)


def features(rows: list[Transaction]) -> list[dict[str, float]]:
    """Aggregate only earlier observations. Equal timestamps share the same history."""
    import math
    from itertools import groupby

    histories = defaultdict(AccountHistory)
    output = []
    for _, group in groupby(rows, key=lambda row: row.timestamp):
        simultaneous = list(group)
        for row in simultaneous:
            history = histories[row.account_id]
            history.expire(row.timestamp)
            output.append(history.snapshot(row, math.tau * row.timestamp.hour / 24))
        for row in simultaneous:
            histories[row.account_id].observe(row)
    return output


class AccountHistory:
    def __init__(self):
        self.recent = deque()
        self.last_hour = deque()
        self.devices = set()
        self.locations = set()
        self.merchants = set()
        self.total = 0
        self.count = 0

    def expire(self, timestamp: datetime) -> None:
        while self.recent and self.recent[0].timestamp < timestamp - timedelta(days=1):
            self.recent.popleft()
        while self.last_hour and self.last_hour[0] < timestamp - timedelta(hours=1):
            self.last_hour.popleft()

    def snapshot(self, row: Transaction, hour_angle: float) -> dict[str, float]:
        from math import cos, sin

        mean = self.total / self.count if self.count else None
        duplicate = any(
            prior.kind == row.kind and prior.amount_paise == row.amount_paise
            and prior.merchant == row.merchant
            for prior in self.recent
        )
        values = (
            row.amount_paise / 100, row.amount_paise / mean if mean else 0,
            sin(hour_angle), cos(hour_angle), len(self.last_hour), len(self.recent),
            self.count, bool(self.count and row.device not in self.devices),
            bool(self.count and row.location not in self.locations),
            bool(self.count and row.merchant not in self.merchants), duplicate,
            *(int(row.kind == kind) for kind in TYPES),
        )
        return dict(zip(FEATURES, map(float, values), strict=True))

    def observe(self, row: Transaction) -> None:
        self.recent.append(row)
        self.last_hour.append(row.timestamp)
        self.devices.add(row.device)
        self.locations.add(row.location)
        self.merchants.add(row.merchant)
        self.total += row.amount_paise
        self.count += 1
