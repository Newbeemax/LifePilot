import asyncio

import pytest
from pydantic import ValidationError

from app.inference import ModelFailure, Payload, invoke


class ExampleInput(Payload):
    sample: str


class ExampleOutput(Payload):
    count: int


class Stub:
    def __init__(self, result: object) -> None:
        self.result = result
        self.calls = 0

    async def infer(self, request: ExampleInput) -> object:
        self.calls += 1
        if isinstance(self.result, BaseException):
            raise self.result
        return self.result


SAMPLE = ExampleInput(sample="synthetic")


def test_disabled_is_explicit() -> None:
    result = asyncio.run(invoke(None, SAMPLE, ExampleOutput, timeout_seconds=1))
    assert result is ModelFailure.DISABLED


def test_validated_output() -> None:
    stub = Stub({"count": 3})
    result = asyncio.run(invoke(stub, SAMPLE, ExampleOutput, timeout_seconds=1))
    assert result == ExampleOutput(count=3)
    assert stub.calls == 1


@pytest.mark.parametrize("raw", [None, [], {}, {"count": "3"}, {"count": 1, "extra": True}])
def test_invalid_output_is_never_coerced(raw: object) -> None:
    result = asyncio.run(invoke(Stub(raw), SAMPLE, ExampleOutput, timeout_seconds=1))
    assert result is ModelFailure.INVALID_OUTPUT


def test_request_rejects_unapproved_fields() -> None:
    with pytest.raises(ValidationError):
        ExampleInput.model_validate({"sample": "synthetic", "unexpected": "field"})


def test_failure_is_redacted_and_not_retried(caplog: pytest.LogCaptureFixture) -> None:
    stub = Stub(RuntimeError("synthetic-private-value"))
    result = asyncio.run(invoke(stub, SAMPLE, ExampleOutput, timeout_seconds=1))
    assert result is ModelFailure.UNAVAILABLE
    assert stub.calls == 1
    assert "operation=ExampleOutput code=MODEL_UNAVAILABLE" in caplog.text
    assert "synthetic-private-value" not in caplog.text


def test_caller_cancellation_propagates() -> None:
    with pytest.raises(asyncio.CancelledError):
        asyncio.run(
            invoke(Stub(asyncio.CancelledError()), SAMPLE, ExampleOutput, timeout_seconds=1)
        )


def test_deadline_cancels_pending_work() -> None:
    class Pending:
        cancelled = False

        async def infer(self, request: ExampleInput) -> object:
            try:
                return await asyncio.Event().wait()
            finally:
                self.cancelled = True

    pending = Pending()
    result = asyncio.run(invoke(pending, SAMPLE, ExampleOutput, timeout_seconds=0.02))
    assert result is ModelFailure.TIMEOUT
    assert pending.cancelled


@pytest.mark.parametrize("budget", [0.0, -1.0, float("inf"), float("nan")])
def test_invalid_time_budget_never_calls_adapter(budget: float) -> None:
    stub = Stub({})
    with pytest.raises(ValueError):
        asyncio.run(invoke(stub, SAMPLE, ExampleOutput, timeout_seconds=budget))
    assert stub.calls == 0


def test_provider_timeout_is_not_retried() -> None:
    stub = Stub(TimeoutError())
    result = asyncio.run(invoke(stub, SAMPLE, ExampleOutput, timeout_seconds=1))
    assert result is ModelFailure.TIMEOUT
    assert stub.calls == 1


def test_late_result_is_discarded_after_deadline() -> None:
    class Late:
        async def infer(self, request: ExampleInput) -> object:
            try:
                return await asyncio.Event().wait()
            except asyncio.CancelledError:
                return {"count": 1}

    result = asyncio.run(invoke(Late(), SAMPLE, ExampleOutput, timeout_seconds=0.02))
    assert result is ModelFailure.TIMEOUT
