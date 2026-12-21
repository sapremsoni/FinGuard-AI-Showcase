"""Rolling-origin spending forecasts over bounded, contiguous monthly aggregates."""
from datetime import date
from decimal import Decimal, ROUND_HALF_UP
from typing import Annotated

from pydantic import BaseModel, ConfigDict, Field

MODELS = ("last_month", "mean_3", "damped_trend")
MIN_MONTHS = 12
MIN_TRAIN = 3
MIN_CALIBRATION = 4
Amount = Annotated[str, Field(pattern=r"^(0|[1-9][0-9]{0,21})(\.[0-9]{1,4})?$")]


class ForecastRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    start: date
    amounts: list[Amount] = Field(max_length=36)
    horizon: int = Field(strict=True, ge=1, le=3)
    scale: int = Field(strict=True, ge=0, le=4)


def month_after(start, offset):
    year, month = divmod(start.month - 1 + offset, 12)
    return date(start.year + year, month + 1, 1).isoformat()


def predictions(history, horizon):
    recent = history[-6:]
    center = Decimal(len(recent) - 1) / 2
    slope = sum((i - center) * value for i, value in enumerate(recent)) / sum(
        (i - center) ** 2 for i in range(len(recent))
    )
    return (history[-1], sum(history[-3:]) / 3,
            max(Decimal(0), history[-1] + slope * sum(Decimal(".8") ** step
                                                       for step in range(1, horizon + 1))))


def winner(errors):
    return min(range(len(MODELS)), key=lambda index: sum(errors[index]))


def radius(errors):
    """Empirical 80% absolute-residual quantile, rounded up to an observed rank."""
    return sorted(errors)[(4 * len(errors) + 4) // 5 - 1]


def forecast(request):
    values = tuple(map(Decimal, request.amounts))
    result = {"status": "insufficient_data", "modelVersion": "rolling-v1",
              "points": [], "evaluation": []}
    if len(values) < MIN_MONTHS or sum(value > 0 for value in values) < 3:
        return result

    unit = Decimal(1).scaleb(-request.scale)

    def money(value):
        return format(value.quantize(unit, rounding=ROUND_HALF_UP), "f")

    result["status"] = "complete"
    for horizon in range(1, request.horizon + 1):
        errors = [[] for _ in MODELS]
        assessed = [[] for _ in (*MODELS, "selected")]
        covered = 0
        first_month = None
        for origin in range(MIN_TRAIN, len(values) - horizon + 1):
            target = origin + horizon - 1
            estimates = predictions(values[:origin], horizon)
            residuals = [abs(values[target] - Decimal(money(estimate))) for estimate in estimates]
            # Only outcomes available at this cutoff may select or calibrate a model.
            known = max(0, len(errors[0]) - horizon + 1)
            if known >= MIN_CALIBRATION:
                past = [series[:known] for series in errors]
                selected = winner(past)
                estimate = estimates[selected]
                width = radius(past[selected])
                lower = Decimal(money(max(Decimal(0), estimate - width)))
                upper = Decimal(money(estimate + width))
                covered += lower <= values[target] <= upper
                first_month = first_month or month_after(request.start, target)
                for series, residual in zip(assessed, (*residuals, residuals[selected]), strict=True):
                    series.append(residual)
            for series, residual in zip(errors, residuals, strict=True):
                series.append(residual)

        selected = winner(errors)
        estimate = predictions(values, horizon)[selected]
        width = radius(errors[selected])
        result["points"].append({
            "month": month_after(request.start, len(values) + horizon - 1),
            "estimate": money(estimate), "lower": money(max(Decimal(0), estimate - width)),
            "upper": money(estimate + width), "model": MODELS[selected],
        })
        samples = len(assessed[-1])
        result["evaluation"].append({
            "horizon": horizon, "samples": samples, "firstMonth": first_month,
            "lastMonth": month_after(request.start, len(values) - 1) if samples else None,
            "mae": {name: money(sum(series) / samples) if samples else None
                    for name, series in zip((*MODELS, "selected"), assessed, strict=True)},
            "covered": covered,
        })
    return result
