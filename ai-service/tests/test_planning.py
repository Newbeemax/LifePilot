"""Regression coverage for model output, quoted evidence and the private HTTP boundary."""

import json

import httpx2
import pytest
from fastapi.testclient import TestClient

from app.draft_api import create_app
from app.drafts import DraftGenerator
from app.planning.grounding import Grounding
from app.planning.interpreter import LocalInterpreter
from app.planning.schemas import (
    Candidate,
    InterpretationInput,
    Proposal,
    Proposals,
    Quote,
)
from app.qwen import LocalQwen


def proposal(text: str, estimate: int = 0, *signals: Quote) -> Proposal:
    return Proposal(source=text, title="Task", signals=list(signals), estimate=estimate)


def extract(text: str, estimate: int = 0, *signals: Quote) -> Candidate:
    batch = Proposals(items=[proposal(text, estimate, *signals)])
    return Grounding(text).interpret(batch).items[0]


def evidence(item: Candidate) -> list[tuple[str, str]]:
    return [(x.kind, x.phrase) for x in item.timeEvidence]


@pytest.mark.parametrize(
    ("task", "length", "deadline", "amount"),
    [
        ("明天下午五点前完成项目报告", "大概需要两个小时", "明天下午五点前", "两个小时"),
        (
            "Finish by 5 pm tomorrow",
            "It should take about two hours",
            "by 5 pm tomorrow",
            "two hours",
        ),
    ],
)
def test_rejoin_duration_only_clause(
    task: str, length: str, deadline: str, amount: str
) -> None:
    note = task + ". " + length + "."
    result = Grounding(note).interpret(Proposals(items=[proposal(task, 45), proposal(length)]))
    assert not result.unassignedText
    (item,) = result.items
    assert (item.durationMinutes, item.durationSource) == (120, "USER")
    assert evidence(item) == [("DEADLINE", deadline), ("DURATION", amount)]
    assert not item.needsClarification


@pytest.mark.parametrize(
    "length",
    [
        "一个半小时",
        "1.5小时",
        "一小时三十分钟",
        "九十分钟",
        "1h 30m",
        "an hour and a half",
        "one and a half hours",
        "1 hour and 30 minutes",
    ],
)
def test_user_length_beats_estimate(length: str) -> None:
    item = extract("Study " + length, 15)
    assert evidence(item) == [("DURATION", length)]
    assert (item.durationMinutes, item.durationSource) == (90, "USER")


@pytest.mark.parametrize("text", ["0分钟", "24 hours", "1440 minutes", "1.2 minutes"])
def test_invalid_length_never_becomes_a_guess(text: str) -> None:
    item = extract("Study " + text, 15)
    assert "INVALID_DURATION" in item.issues
    assert item.durationMinutes is None and item.durationSource is None


def test_distinguish_estimates_from_unknown_or_conflicting_lengths() -> None:
    assert extract("Buy milk", 12).durationSource == "MODEL"
    fallback = extract("Buy milk")
    assert (fallback.durationSource, fallback.durationMinutes) == ("DEFAULT", 30)
    assert "AMBIGUOUS_DURATION" in extract("Read for 30 minutes or 1 hour").issues
    assert "CHECK_DEADLINE" in extract("周五之前完成报告").issues
    assert "CHECK_TIME" in extract("明天或者后天整理").issues
    assert evidence(extract("2026-12-31 开会")) == [("DATE", "2026-12-31")]


@pytest.mark.parametrize("delay", ["两小时后", "半小时之后", "in 30 minutes", "in two hours"])
def test_relative_time_is_not_work_length(delay: str) -> None:
    item = extract(delay + " call Sam", 60, Quote(kind="DURATION", phrase=delay))
    assert evidence(item) == [("RELATIVE", delay)]
    assert item.durationMinutes is None
    later = extract(delay + " study for half an hour")
    assert later.durationMinutes == 30 and later.durationSource == "USER"


def test_mixed_intentions_are_item_local() -> None:
    parts = ["明天上午开会", "下午三点到四点开会", "晚上七点健身一个小时", "有空看 Java"]
    result = Grounding("，".join(parts)).interpret(
        Proposals(items=[proposal(p) for p in parts])
    )
    meeting, fixed, gym, reading = result.items
    assert evidence(meeting) == [("DATE", "明天"), ("WINDOW", "上午")]
    assert meeting.issues == ["MISSING_DURATION"]
    assert evidence(fixed) == [("FIXED", "下午三点到四点")]
    assert not fixed.needsClarification and fixed.durationMinutes is None
    assert evidence(gym) == [("FIXED", "晚上七点"), ("DURATION", "一个小时")]
    assert not gym.optional and reading.optional and not reading.tentative
    assert not result.unassignedText


def test_restore_skipped_length_without_absorbing_an_unrelated_task() -> None:
    first = "上午准备汇报两小时"
    second = "下午五点前整理完文档"
    third = "有空学半小时 Java"
    last = "下午可能出门"
    note = f"{first}，{second}，需一小时。{third}。{last}。"
    rows = [proposal(text) for text in (first, second, third, last)]
    result = Grounding(note).interpret(Proposals(items=rows))
    assert not result.unassignedText
    assert [x.durationMinutes for x in result.items] == [120, 60, 30, None]
    assert result.items[2].optional and result.items[3].tentative
    incomplete = Grounding(note).interpret(Proposals(items=[rows[0], rows[3]]))
    assert incomplete.unassignedText and incomplete.items[0].source == first
    assert not extract("Read chapters 3-5").timeEvidence


def test_english_time_boundaries() -> None:
    item = extract("I might go out tomorrow afternoon", 90)
    assert evidence(item) == [
        ("TENTATIVE", "might"),
        ("DATE", "tomorrow"),
        ("WINDOW", "afternoon"),
    ]
    assert item.tentative and item.durationMinutes is None
    assert evidence(extract("Meet from 3 to 4 pm")) == [("FIXED", "from 3 to 4 pm")]
    assert "MISSING_DURATION" in extract("Meeting at noon", 30).issues
    assert "CHECK_TIME" in extract("Call at 25:90").issues
    assert "CHECK_RANGE" in extract("Meeting 23:45–01:30").issues


def test_duplicate_titles_and_emoji_use_disjoint_utf16_positions() -> None:
    task = "📖 明天读书"
    note = task + "，" + task
    rows = [proposal(task), proposal(task)]
    first, second = Grounding(note).interpret(Proposals(items=rows)).items
    assert (first.id, second.id) == ("p1", "p2")
    assert first.sourceEnd < second.sourceStart
    for item in (first, second):
        encoded = note.encode("utf-16-le")
        assert encoded[2 * item.sourceStart : 2 * item.sourceEnd].decode("utf-16-le") == task
        (day,) = item.timeEvidence
        assert encoded[2 * day.start : 2 * day.end].decode("utf-16-le") == "明天"


def test_unverified_evidence_is_never_relocated() -> None:
    note = "Call Sam, write report, then meet at noon"
    rows = [
        proposal("Call Sam", 0, Quote(kind="FIXED", phrase="noon")),
        proposal("Not in the note"),
        proposal("meet at noon"),
    ]
    result = Grounding(note).interpret(Proposals(items=rows))
    first, last = result.items
    assert result.unassignedText and first.issues == ["UNVERIFIED_TIME"]
    assert not first.timeEvidence and evidence(last) == [("FIXED", "noon")]
    assert "CHECK_TIME" in extract("Run at dawn", 0, Quote(kind="WINDOW", phrase="dawn")).issues


_TOKEN = "a" * 64
_URL = "/internal/v1/interpret"
_AUTH = {"Authorization": "Bearer " + _TOKEN}


def test_local_interpreter_uses_only_note_and_structured_output() -> None:
    note = "明天读书"
    calls: list[str] = []

    def respond(request: httpx2.Request) -> httpx2.Response:
        calls.append(str(request.url))
        body = json.loads(request.content)
        assert body["model"] == "qwen3.5:4b" and not body["stream"]
        assert json.loads(body["messages"][1]["content"]) == {"note": note}
        assert body["format"] == Proposals.model_json_schema()
        payload = Proposals(items=[proposal(note)]).model_dump_json()
        return httpx2.Response(
            200,
            json={
                "done": True,
                "done_reason": "stop",
                "message": {"content": payload},
            },
        )

    qwen = LocalQwen(httpx2.MockTransport(respond))
    with TestClient(create_app(_TOKEN, DraftGenerator(qwen), LocalInterpreter(qwen))) as client:
        assert client.post(_URL, json={"text": note}).status_code == 401
        client.headers.update(_AUTH)
        for bad in ({"text": note, "history": []}, {"text": "📖" * 501}, {"text": " "}):
            assert client.post(_URL, json=bad).status_code == 422
        reply = client.post(_URL, json={"text": note})
        assert reply.status_code == 200
        assert reply.json()["items"][0]["timeEvidence"][0]["phrase"] == "明天"
    assert calls == ["http://ollama:11434/api/chat"]


class Broken:
    def __init__(self, result: object) -> None:
        self.result = result

    async def infer(self, request: InterpretationInput, /) -> object:
        if self.result is None:
            raise TimeoutError(request.text)
        return self.result


def test_invalid_or_unavailable_model_does_not_echo_private_text() -> None:
    note = "private fixture"
    valid = proposal(note).model_dump()
    output: object
    for output in (
        None,
        {"items": []},
        {"items": [valid] * 9},
        {"items": [{**valid, "estimate": True}]},
        {"items": [{**valid, "targetDate": "2030-01-01"}]},
        {"items": [proposal("unverified").model_dump()]},
    ):
        app = create_app(_TOKEN, DraftGenerator(LocalQwen()), Broken(output))
        with TestClient(app) as client:
            response = client.post(_URL, json={"text": note}, headers=_AUTH)
            assert response.status_code == 503
            assert note not in response.text
