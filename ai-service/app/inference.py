"""Provider-neutral boundary. No provider, model or HTTP route is enabled."""

import asyncio
import logging
from enum import StrEnum
from math import isfinite
from typing import Protocol

from pydantic import BaseModel, ConfigDict, ValidationError

logger = logging.getLogger(__name__)


class Payload(BaseModel):
    """Future input and output types declare only approved, necessary fields."""

    model_config = ConfigDict(
        extra="forbid", strict=True, frozen=True, hide_input_in_errors=True
    )


class ModelAdapter[Input: Payload](Protocol):
    async def infer(self, request: Input, /) -> object:
        """Return untrusted, decoded data. Implementations must honour cancellation."""
        ...


class ModelFailure(StrEnum):
    DISABLED = "MODEL_DISABLED"
    TIMEOUT = "MODEL_TIMEOUT"
    UNAVAILABLE = "MODEL_UNAVAILABLE"
    INVALID_OUTPUT = "MODEL_INVALID_OUTPUT"


async def invoke[Input: Payload, Output: Payload](
    adapter: ModelAdapter[Input] | None,
    request: Input,
    output: type[Output],
    *,
    timeout_seconds: float,
) -> Output | ModelFailure:
    """Run one bounded attempt. Cancellation propagates to the caller."""
    if adapter is None:
        return ModelFailure.DISABLED
    if not isfinite(timeout_seconds) or timeout_seconds <= 0:
        raise ValueError("A finite positive timeout is required")

    def failed(reason: ModelFailure) -> ModelFailure:
        logger.warning("operation=%s code=%s", output.__name__, reason.value)
        return reason

    deadline = asyncio.timeout(timeout_seconds)
    try:
        async with deadline:
            raw = await adapter.infer(request)
    except TimeoutError:
        return failed(ModelFailure.TIMEOUT)
    except Exception:
        return failed(ModelFailure.UNAVAILABLE)

    if deadline.expired():
        return failed(ModelFailure.TIMEOUT)
    if not isinstance(raw, dict):
        return failed(ModelFailure.INVALID_OUTPUT)
    try:
        return output.model_validate(raw, strict=True, extra="forbid")
    except ValidationError:
        return failed(ModelFailure.INVALID_OUTPUT)
