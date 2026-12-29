import asyncio
import json

import httpx2
import pytest
from pydantic import ValidationError

from app.inference import ModelFailure, invoke
from app.qwen import LocalQwen, ToolChoice, ToolRequest


@pytest.mark.parametrize("bad", ["C:/app.exe", "../file.exe", "x.txt", "https://remote/x.exe"])
def test_only_executable_names(bad: str) -> None:
    with pytest.raises(ValidationError):
        ToolRequest(task="Draft", apps=[bad])


@pytest.mark.parametrize(
    "content",
    [
        '{"choice":2}',
        '{"choice":"1"}',
        '{"choice":1,"run":1}',
        "no",
        '{"choice":1}',
        '{"choice":0}',
    ],
)
def test_local_structured_choice(content: str) -> None:
    def check(request: httpx2.Request) -> httpx2.Response:
        assert str(request.url) == "http://ollama:11434/api/chat"
        body = json.loads(request.content)
        assert body["model"] == "qwen3.5:4b" and not body["think"]
        return httpx2.Response(
            200, json={"done": True, "done_reason": "stop", "message": {"content": content}}
        )

    adapter = LocalQwen(httpx2.MockTransport(check))
    data = ToolRequest(task="写报告", apps=["word.exe"])
    answer = asyncio.run(invoke(adapter, data, ToolChoice, timeout_seconds=2))
    if content in ('{"choice":1}', '{"choice":0}'):
        assert answer == ToolChoice.model_validate_json(content)
    else:
        assert answer is ModelFailure.INVALID_OUTPUT


def test_no_remote_redirect_and_timeout_is_distinct() -> None:
    request = ToolRequest(task="Draft", apps=["word.exe"])

    def fail(_: httpx2.Request) -> httpx2.Response:
        raise httpx2.ReadTimeout("unavailable")

    def redirect(_: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(302, headers={"Location": "https://invalid.example"})

    for send, expected in ((fail, ModelFailure.TIMEOUT), (redirect, ModelFailure.UNAVAILABLE)):
        model = LocalQwen(httpx2.MockTransport(send))
        assert asyncio.run(invoke(model, request, ToolChoice, timeout_seconds=2)) is expected
