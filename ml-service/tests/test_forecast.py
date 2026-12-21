from datetime import date

import pytest
from fastapi.testclient import TestClient

from app.forecast import ForecastRequest, forecast
from app.main import create_app

TOKEN = "forecast-test-only-service-credential"
START = date(2023, 1, 1)


def compute(values, horizon=3, scale=2):
    return forecast(ForecastRequest(start=START, amounts=list(map(str, values)), horizon=horizon, scale=scale))


@pytest.mark.parametrize("values", [[], [100] * 11, [0] * 10 + [100, 100]])
def test_insufficient_history(values):
    assert compute(values) == {
        "status": "insufficient_data", "modelVersion": "rolling-v1", "points": [], "evaluation": [],
    }


def test_constant_spending_and_horizon_specific_support():
    result = compute([100] * 12)
    assert [row["month"] for row in result["points"]] == ["2024-01-01", "2024-02-01", "2024-03-01"]
    assert all(row["lower"] == row["estimate"] == row["upper"] == "100.00" for row in result["points"])
    assert [row["samples"] for row in result["evaluation"]] == [5, 3, 1]
    for row in result["evaluation"]:
        assert row["samples"] == row["covered"]
        assert set(row["mae"].values()) == {"0.00"}
        assert row["lastMonth"] == "2023-12-01"


def test_trend_comparison_and_cutoff_leakage():
    values = [100 + 7 * index + (12 if index % 4 == 0 else 0) for index in range(24)]
    result = compute(values)
    row = result["evaluation"][0]
    assert float(row["mae"]["selected"]) <= float(row["mae"]["last_month"])
    assert float(row["mae"]["selected"]) <= float(row["mae"]["mean_3"])
    assert result["points"][0]["model"] == "damped_trend"
    # The final target is the first evaluated outcome for this horizon. It may
    # change its own residual, but cannot change the prediction used to score it.
    prefix = [100] * 11
    low = compute(prefix + [99])["evaluation"][2]
    high = compute(prefix + [112])["evaluation"][2]
    assert low["mae"]["selected"] == "1.00" and high["mae"]["selected"] == "12.00"
    assert low["covered"] == high["covered"] == 0


def test_nonnegative_estimates_and_currency_precision():
    result = compute([100, 95, 90, 85, 80, 75, 70, 65, 60, 50, 25, 0], scale=0)
    for point in result["points"]:
        assert 0 <= int(point["lower"]) <= int(point["estimate"]) <= int(point["upper"])


def test_private_route_authentication_and_validation():
    with TestClient(create_app(TOKEN)) as client:
        path = "/internal/v1/forecasts"
        payload = {"start": START.isoformat(), "amounts": ["10.00"] * 12, "horizon": 1, "scale": 2}
        assert client.post(path, json=payload).status_code == 401
        headers = {"Authorization": "Bearer " + TOKEN}
        for patch in ({"amounts": [10]}, {"amounts": ["1e9"]}, {"amounts": ["-0.01"]},
                      {"amounts": ["1"] * 37}, {"start": "2023-01-02"}, {"horizon": 4},
                      {"unexpected": True}):
            assert client.post(path, json={**payload, **patch}, headers=headers).status_code == 422
        response = client.post(path, json=payload, headers=headers)
        assert response.status_code == 200
        assert response.json()["status"] == "complete"
