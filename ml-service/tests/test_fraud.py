from fastapi.testclient import TestClient

from app.main import create_app


TOKEN = "test-only internal service credential"
URL = "/internal/v1/fraud/score"
AUTH = {"Authorization": "Bearer " + TOKEN}
FEATURES = {"amount_inr": 100.0, "amount_vs_prior_mean": 1.0, "history_count": 3}


def test_requires_service_authentication_and_available_model():
    client = TestClient(create_app(TOKEN))
    assert client.post(URL, json=FEATURES).status_code == 401
    assert client.post(URL, json=FEATURES, headers={"Authorization": "Bearer wrong"}).status_code == 401
    assert client.post(URL, json=FEATURES, headers=AUTH).status_code == 503


def test_rejects_missing_extra_and_non_numeric_inputs():
    client = TestClient(create_app(TOKEN))
    for payload in ({}, {**FEATURES, "device": "unknown"}, {**FEATURES, "amount_inr": "100"},
                    {**FEATURES, "history_count": 2}, {**FEATURES, "history_count": True},
                    {**FEATURES, "amount_vs_prior_mean": -1}):
        assert client.post(URL, json=payload, headers=AUTH).status_code == 422


def test_explanation_endpoint_requires_service_token_and_valid_features():
    client = TestClient(create_app(TOKEN))
    endpoint = "/internal/v1/fraud/explain"
    assert client.post(endpoint, json=FEATURES).status_code == 401
    assert client.post(endpoint, json={**FEATURES, "history_count": 1}, headers=AUTH).status_code == 422
    assert client.post(endpoint, json=FEATURES, headers=AUTH).status_code == 503
