"""Composition root for the optional, internal FastAPI process."""

from typing import Literal, TypedDict

from fastapi import FastAPI

from app.http_errors import install_error_handlers


class Health(TypedDict):
    status: Literal["UP"]


def health() -> Health:
    """Process liveness only. This check never loads or calls a model."""
    return {"status": "UP"}


def create_app() -> FastAPI:
    service = FastAPI(
        debug=False,
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
        redirect_slashes=False,
    )
    install_error_handlers(service)
    service.add_api_route("/health", health, methods=["GET"])
    return service


app = create_app()
