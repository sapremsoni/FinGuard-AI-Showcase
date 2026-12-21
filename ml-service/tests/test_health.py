import pytest
from fastapi.testclient import TestClient

from app.main import create_app


def test_valid_internal_credential():
    token = "a" * 32
    with TestClient(create_app(token)) as client:
        response = client.get(
            "/internal/v1/health", headers={"Authorization": f"Bearer {token}"}
        )
    assert response.status_code == 200
    assert response.json() == {"status": "ready"}


@pytest.mark.parametrize("credential", [None, "Bearer wrong", "Basic " + "a" * 32])
def test_invalid_internal_credential(credential):
    headers = {} if credential is None else {"Authorization": credential}
    with TestClient(create_app("a" * 32)) as client:
        assert client.get("/internal/v1/health", headers=headers).status_code == 401


def test_weak_internal_credential_refused():
    with pytest.raises(ValueError):
        create_app("short")
