from pathlib import Path
import json
import os
import secrets
import subprocess
import sys
import threading
from typing import Annotated, Literal

from fastapi import Depends, FastAPI, Header, HTTPException, Request
from pydantic import BaseModel, ConfigDict, Field
from starlette.concurrency import run_in_threadpool

from app.assistant import Interpretation, SpendingAggregates, explain
from app.forecast import ForecastRequest, forecast

MAX_BYTES = 2 * 1024 * 1024
AVAILABLE_WORKERS = threading.BoundedSemaphore(2)


class Health(BaseModel):
    status: str


class RiskFeatures(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    amount_inr: float = Field(gt=0, le=1e12)
    amount_vs_prior_mean: float = Field(gt=0, le=1e12)
    history_count: int = Field(ge=3, le=10**12)


def parse_one(data, operation, file_type, profile):
    try:
        result = subprocess.run(
            [sys.executable, "-m", "app.parse_worker", operation, file_type, profile],
            input=data,
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            timeout=5,
            check=True,
            env={"LANG": "C.UTF-8", "PYTHONDONTWRITEBYTECODE": "1"},
        )
        return json.loads(result.stdout)
    except (subprocess.TimeoutExpired, subprocess.CalledProcessError, json.JSONDecodeError):
        return {"error": "PARSE_LIMIT"}


async def parse_request(request, operation, file_type, profile):
    if request.headers.get("content-type") != "application/octet-stream":
        raise HTTPException(415, "BINARY_UPLOAD_REQUIRED")
    if not AVAILABLE_WORKERS.acquire(blocking=False):
        raise HTTPException(503, "PARSER_BUSY")
    try:
        data = bytearray()
        async for chunk in request.stream():
            if len(data) + len(chunk) > MAX_BYTES:
                raise HTTPException(413, "FILE_SIZE")
            data.extend(chunk)
        if not data:
            raise HTTPException(400, "FILE_SIZE")
        return await run_in_threadpool(parse_one, data, operation, file_type, profile)
    finally:
        AVAILABLE_WORKERS.release()


def create_app(token: str, fraud_bundle=None) -> FastAPI:
    if len(token) < 32:
        raise ValueError("ML_INTERNAL_TOKEN must contain at least 32 characters")

    app = FastAPI(title="FinGuard internal", docs_url=None, redoc_url=None, openapi_url=None)
    authorization = f"Bearer {token}".encode()

    def require_service(credential: Annotated[str | None, Header(alias="Authorization")] = None):
        if credential is None or not secrets.compare_digest(credential.encode(), authorization):
            raise HTTPException(401, "Unauthorized", headers={"WWW-Authenticate": "Bearer"})

    @app.get("/internal/v1/health", dependencies=[Depends(require_service)])
    def health() -> Health:
        return Health(status="ready")

    @app.post("/internal/v1/assistant/explain", dependencies=[Depends(require_service)])
    def assistant(values: SpendingAggregates) -> Interpretation:
        return explain(values)

    @app.post("/internal/v1/statements/parse", dependencies=[Depends(require_service)])
    async def statement(
        request: Request,
        format: Literal["CSV", "PDF"],
        profile: Literal["AUTO", "SIGNED_AMOUNT", "DEBIT_CREDIT", "HDFC"] = "AUTO",
    ):
        return await parse_request(request, "statement", format, profile)

    @app.post("/internal/v1/documents/extract", dependencies=[Depends(require_service)])
    async def document(request: Request):
        return await parse_request(request, "document", "PDF", "AUTO")

    @app.post("/internal/v1/forecasts", dependencies=[Depends(require_service)])
    def spending_forecast(payload: ForecastRequest):
        if payload.start.day != 1 or not 1900 <= payload.start.year <= 9995:
            raise HTTPException(422, "INVALID_START_MONTH")
        return forecast(payload)

    @app.post("/internal/v1/fraud/score", dependencies=[Depends(require_service)])
    def fraud(features: RiskFeatures):
        if fraud_bundle is None:
            raise HTTPException(503, "FRAUD_MODEL_UNAVAILABLE")
        from fraud_training.live import score

        return score(fraud_bundle, features.model_dump())

    @app.post("/internal/v1/fraud/explain", dependencies=[Depends(require_service)])
    def explanation(features: RiskFeatures):
        if fraud_bundle is None or len(fraud_bundle) != 5:
            raise HTTPException(503, "FRAUD_EXPLANATION_UNAVAILABLE")
        from fraud_training.attribution import explain

        try:
            return explain(fraud_bundle, features.model_dump())
        except (TypeError, ValueError, ArithmeticError):
            raise HTTPException(503, "FRAUD_EXPLANATION_UNAVAILABLE") from None

    return app


def app_factory() -> FastAPI:
    bundle = None
    if path := os.getenv("FINGUARD_FRAUD_BUNDLE"):
        import logging

        import joblib

        try:
            bundle = joblib.load(path)
        except Exception:
            logging.getLogger(__name__).warning("Trusted fraud model bundle unavailable")
    token_path = os.getenv("ML_INTERNAL_TOKEN_FILE")
    token = Path(token_path).read_text(encoding="utf-8").strip() if token_path else os.environ["ML_INTERNAL_TOKEN"]
    return create_app(token, bundle)
