"""Optional desktop-only companion. The default AI service stays health-only."""

import asyncio
import re
import secrets
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, HTTPException, Request
from starlette.middleware.base import RequestResponseEndpoint
from starlette.responses import Response

from app.drafts import DraftGenerator, DraftInput, DraftOutput
from app.http_errors import install_error_handlers
from app.inference import ModelAdapter, invoke
from app.planning.grounding import Grounding
from app.planning.interpreter import LocalInterpreter
from app.planning.schemas import Interpretation, InterpretationInput, Proposals
from app.qwen import LocalQwen
from app.recommendation.service import Note, Options, RecommendationService, Route, Selection


def create_app(
    token: str,
    model: ModelAdapter[DraftInput],
    interpreter: ModelAdapter[InterpretationInput] | None = None,
    goals: RecommendationService | None = None,
) -> FastAPI:
    api = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)
    lock = asyncio.Lock()

    @api.middleware("http")
    async def guard(request: Request, call_next: RequestResponseEndpoint) -> Response:
        if request.url.path != "/health":
            auth = request.headers.get("authorization", "").encode()
            if not re.fullmatch("[a-fA-F0-9]{64}", token) or not secrets.compare_digest(
                auth, ("Bearer " + token).encode()
            ):
                return Response(status_code=401)
            length = request.headers.get("content-length", "")
            if not length.isdigit() or len(length) > 5 or int(length) > 8192:
                return Response(status_code=413)
        return await call_next(request)

    # Install last so rejected credentials and oversized requests also get safe diagnostics.
    install_error_handlers(api)

    @asynccontextmanager
    async def inference_slot() -> AsyncIterator[None]:
        # A single local model serves all operations. Reject concurrent calls without queuing.
        if lock.locked():
            raise HTTPException(429)
        async with lock:
            try:
                yield
            except TimeoutError:
                raise HTTPException(503) from None

    @api.get("/health")
    async def health() -> dict[str, bool]:
        return {"ready": bool(token)}

    @api.post("/internal/v1/drafts")
    async def generate(body: DraftInput) -> DraftOutput:
        async with inference_slot():
            result = await invoke(model, body, DraftOutput, timeout_seconds=28)
        if not isinstance(result, DraftOutput) or (
            body.mode == "split" and len(result.titles) < 2
        ):
            raise HTTPException(503)
        return result

    @api.post("/internal/v1/interpret")
    async def interpret(body: InterpretationInput) -> Interpretation:
        async with inference_slot():
            result = await invoke(interpreter, body, Proposals, timeout_seconds=28)
        if not isinstance(result, Proposals):
            raise HTTPException(503)
        try:
            return Grounding(body.text).interpret(result)
        except ValueError:
            raise HTTPException(503) from None

    service = goals or RecommendationService(None)

    @api.post("/internal/v1/goals")
    async def recommend(body: Note) -> Options:
        async with inference_slot():
            try:
                async with asyncio.timeout(29):
                    return await service.suggest(body)
            except ValueError:
                raise HTTPException(422) from None

    @api.post("/internal/v1/goals/route")
    async def expand(body: Selection) -> Route:
        async with inference_slot():
            try:
                return await service.route(body)
            except ValueError:
                raise HTTPException(422) from None

    return api


def production() -> FastAPI:
    token = Path("/run/secrets/draft_token").read_text(encoding="ascii").strip()
    if not re.fullmatch("[a-fA-F0-9]{64}", token):
        raise RuntimeError("Missing task AI configuration")
    client = LocalQwen()
    return create_app(
        token, DraftGenerator(client), LocalInterpreter(client), RecommendationService(client)
    )
