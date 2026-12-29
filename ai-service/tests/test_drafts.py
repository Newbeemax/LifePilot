from fastapi.testclient import TestClient

from app.draft_api import create_app
from app.drafts import DraftInput


class Sample:
    result: object = {"titles": ["Main", "First step"]}

    async def infer(self, request: DraftInput, /) -> object:
        return self.result


def test_private_drafts() -> None:
    sample = Sample()
    token = "a" * 64
    url = "/internal/v1/drafts"
    body = {"text": "private fixture", "mode": "split"}
    with TestClient(create_app(token, sample)) as client:
        assert client.post(url, json=body).status_code == 401
        client.headers["Authorization"] = "Bearer " + token
        assert client.post(url, json=body).json() == sample.result
        assert client.post(url, json={**body, "activity": []}).status_code == 422
        for bad in (
            {"titles": ["x"]},
            {"titles": ["x", "X"]},
            {"titles": ["x", "y"], "command": "run"},
            {"titles": ["x", " "]},
        ):
            sample.result = bad
            reply = client.post(url, json=body)
            assert reply.status_code == 503
            assert "private fixture" not in reply.text
        sample.result = {"titles": ["牛奶"]}
        assert client.post(url, json={**body, "mode": "extract"}).json() == sample.result
