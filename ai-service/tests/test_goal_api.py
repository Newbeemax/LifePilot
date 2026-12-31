import asyncio
from unittest.mock import AsyncMock

from fastapi.testclient import TestClient

from app.draft_api import create_app
from app.qwen import LocalQwen
from app.recommendation.service import Note, RecommendationService, Selection


def test_companion_has_no_commit_or_calendar_access() -> None:
    token = "a" * 64
    url = "/internal/v1/goals"
    body = {"text": "我想学 Java"}
    with TestClient(create_app(token, AsyncMock())) as client:
        assert client.post(url, json=body).status_code == 401
        client.headers["Authorization"] = "Bearer " + token
        assert client.post(url, json={**body, "calendar": []}).status_code == 422
        data = client.post(url, json=body).json()
        assert data["intent"] == "explore" and len(data["choices"]) == 2
        chosen = data["choices"][1]
        result = client.post(url + "/route", json={**body, "choice": chosen}).json()
        assert result["stages"][0] == chosen["name"]
        assert result["steps"][0]["title"] == chosen["trial"]
        assert client.post(url, json={"text": "   "}).status_code == 422


def test_expansion_fails_closed() -> None:
    client = AsyncMock(spec=LocalQwen)
    service = RecommendationService(client)
    note = Note(text="Learn Java")
    chosen = asyncio.run(service.suggest(note)).choices[0]
    selection = Selection(text=note.text, choice=chosen)
    for bad in ["https://bad.test", "Use production logs", "Try for 90 minutes", chosen.trial]:
        client.chat.return_value = {"task": bad, "check": "Compare counts"}
        assert len(asyncio.run(service.route(selection)).steps) == 1
    client.chat.return_value = {"task": "Add one more word", "check": "Count increases by one"}
    assert len(asyncio.run(service.route(selection)).steps) == 2
