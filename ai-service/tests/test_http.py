import json
import logging
from pathlib import Path

import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient

from app.inference import ModelFailure
from app.main import app, create_app

CONTRACT = Path(__file__).resolve().parents[2] / "contracts/v1/transport.json"
AI = json.loads(CONTRACT.read_text(encoding="utf-8"))["ai"]


def test_model_failures_stay_internal() -> None:
    assert AI["inferenceRoutes"] == []
    assert sorted(AI["modelFailures"]) == sorted(item.value for item in ModelFailure)


def test_only_health_is_registered() -> None:
    assert not app.debug
    assert not app.openapi_url
    assert len(app.routes) == 1
    with TestClient(app) as client:
        response = client.get(AI["health"]["path"])
    assert response.status_code == 200
    assert response.json() == AI["health"]["response"] == {"status": "UP"}


@pytest.mark.parametrize(
    "path", ["/", "/docs", "/redoc", "/openapi.json", "/health/", "/infer"]
)
def test_unregistered_routes_return_no_details(path: str) -> None:
    with TestClient(app) as client:
        response = client.get(path, follow_redirects=False)
    assert response.status_code == 404
    assert response.json() == {"code": AI["httpErrors"]["404"]}


def test_health_is_read_only() -> None:
    with TestClient(app) as client:
        response = client.post("/health", json={"example": "fixture"})
    assert response.status_code == 405
    assert response.headers["allow"] == "GET"
    assert response.json() == {"code": AI["httpErrors"]["405"]}


def test_errors_do_not_echo_private_values(caplog: pytest.LogCaptureFixture) -> None:
    service = create_app()
    marker = "synthetic-private-value"

    @service.get("/probe")
    def probe(value: int) -> None:
        if value == 1:
            raise HTTPException(status_code=400, detail=marker)
        raise RuntimeError(marker)

    caplog.set_level(logging.ERROR)
    with TestClient(service) as client:
        for value, status, code in [
            (marker, 422, "INVALID_REQUEST"),
            ("1", 400, "HTTP_ERROR"),
            ("2", 500, "AI_INTERNAL_ERROR"),
        ]:
            response = client.get("/probe", params={"value": value})
            assert response.status_code == status
            assert response.json() == {"code": code}
            assert code == AI["httpErrors"][str(status)]
    assert "operation=probe status=500 code=AI_INTERNAL_ERROR" in caplog.text
    assert marker not in caplog.text
    assert len(app.routes) == 1
