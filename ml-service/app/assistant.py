import json
import os
import subprocess
import sys
import threading
from decimal import Decimal
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

_SLOTS = threading.BoundedSemaphore(2)


class SpendingAggregates(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    current: str = Field(pattern=r"^[0-9]{1,30}(\.[0-9]{1,4})?$")
    previous: str = Field(pattern=r"^[0-9]{1,30}(\.[0-9]{1,4})?$")


class Interpretation(BaseModel):
    trend: Literal["higher", "lower", "unchanged"] | None = None


def explain(values: SpendingAggregates) -> Interpretation:
    if os.getenv("ASSISTANT_OLLAMA_ENABLED") != "true" or not _SLOTS.acquire(blocking=False):
        return Interpretation()
    try:
        response = subprocess.run(
            [sys.executable, "-m", "app.assistant_ollama"],
            input=values.model_dump_json(), text=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
            timeout=1.25, check=True,
            env={key: os.environ[key] for key in ("ASSISTANT_OLLAMA_URL", "ASSISTANT_OLLAMA_MODEL") if key in os.environ},
        )
        output = json.loads(response.stdout)
        current, previous = Decimal(values.current), Decimal(values.previous)
        expected = "higher" if current > previous else "lower" if current < previous else "unchanged"
        if output == {"trend": expected}:
            return Interpretation(trend=expected)
    except (OSError, ValueError, subprocess.SubprocessError):
        pass
    finally:
        _SLOTS.release()
    return Interpretation()
