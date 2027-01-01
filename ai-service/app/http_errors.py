"""Keep request data and exception text out of public error responses."""

import logging

from fastapi import FastAPI, Request, Response
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException
from starlette.middleware.base import RequestResponseEndpoint

logger = logging.getLogger(__name__)


def install_error_handlers(app: FastAPI) -> None:
    @app.exception_handler(HTTPException)
    async def http_error(_: Request, exc: HTTPException) -> Response:
        code = {404: "NOT_FOUND", 405: "METHOD_NOT_ALLOWED"}.get(exc.status_code, "HTTP_ERROR")
        headers = {}
        if exc.status_code == 405 and exc.headers and "Allow" in exc.headers:
            headers["Allow"] = exc.headers["Allow"]
        return JSONResponse({"code": code}, status_code=exc.status_code, headers=headers)

    @app.exception_handler(RequestValidationError)
    async def invalid_request(_: Request, __: RequestValidationError) -> Response:
        return JSONResponse({"code": "INVALID_REQUEST"}, status_code=422)

    @app.middleware("http")
    async def handle_failure(request: Request, call_next: RequestResponseEndpoint) -> Response:
        try:
            response = await call_next(request)
        except Exception:
            # Do not log the exception object. Provider messages may include private input.
            response = JSONResponse({"code": "AI_INTERNAL_ERROR"}, status_code=500)
        if response.status_code >= 400:
            # Use the registered endpoint, never a URL, body, credential or provider message.
            operation = getattr(request.scope.get("endpoint"), "__name__", "guard")
            status = response.status_code
            code = {
                401: "AUTH_REQUIRED",
                413: "INPUT_LIMIT",
                422: "INVALID_REQUEST",
                429: "MODEL_BUSY",
                500: "AI_INTERNAL_ERROR",
                503: "MODEL_UNAVAILABLE",
            }.get(status, "HTTP_ERROR")
            logger.log(
                logging.ERROR if status >= 500 else logging.WARNING,
                "operation=%s status=%d code=%s",
                operation,
                status,
                code,
            )
        return response
