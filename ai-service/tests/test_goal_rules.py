"""Offline regressions for the preview gate. These tests never start Ollama."""

import asyncio
from unittest.mock import AsyncMock

import pytest

from app.qwen import LocalQwen
from app.recommendation.advisor import Advice, Advisor, LocalAdvisor, Query
from app.recommendation.policy import Context


def direction(name: str = "First path", focus: str = "An example") -> dict[str, str]:
    return {"name": name, "focus": focus, "why": "Try an observable result."}


def run(note: str, *choices: dict[str, str], intent: str = "goal") -> Advice:
    provider = AsyncMock()
    provider.infer.return_value = {"intent": intent, "directions": list(choices)}
    return asyncio.run(Advisor(provider).suggest(note))


@pytest.mark.parametrize(
    ("note", "expected"),
    [
        ("明天下午三点开会", "event"),
        ("Study at 7 pm tomorrow for an hour", "event"),
        ("快递单周五前提交", "task"),
        ("Send a draft by 4 pm", "task"),
        ("我想学 Java", "explore"),
        ("I want to learn drawing.", "explore"),
        ("我想练英文口语", "goal"),
        ("I want to improve public speaking", "goal"),
    ],
)
def test_rules(note: str, expected: str) -> None:
    assert Context.parse(note).intent == expected


@pytest.mark.parametrize(
    "note",
    [
        "Maybe meet at 8 pm",
        "明天三点可能开会",
        "今晚不在六点开会",
        "I want to learn in two sessions of 30 minutes and 15 minutes",
        "Try reading for 0 minutes",
    ],
)
def test_ambiguous_constraints_are_not_model_prompts(note: str) -> None:
    provider = AsyncMock()
    reply = asyncio.run(Advisor(provider).suggest(note))
    assert reply.status == "review" and reply.fallback and not reply.options
    provider.infer.assert_not_called()


def test_bypass_events_without_any_provider() -> None:
    result = asyncio.run(Advisor(None).suggest("Meet Sam from 3 to 4 pm"))
    assert result.status == "routed" and result.intent == "event"
    assert not result.options


@pytest.mark.parametrize(
    ("note", "bad"),
    [
        ("只练口语，今天 5 分钟", "默写单词"),
        ("Speaking only", "Write an essay"),
        ("Improve storage offline", "Upload the file"),
        ("Improve my fitness, no videos", "Watch a video"),
        ("Build a file analyser, protect originals", "Overwrite the file"),
        ("Improve backend, skip basics", "Basic syntax"),
        ("Build a prototype", "https://example.org"),
        ("Start learning", "pip install sample"),
    ],
)
def test_contradiction_blocks_whole_preview(note: str, bad: str) -> None:
    result = run(note, direction(focus=bad))
    assert result.status == "review" and result.fallback and not result.options


def test_local_provider_error_and_cancel() -> None:
    mock = AsyncMock()
    for error in [TimeoutError(), OSError()]:
        mock.infer.side_effect = error
        result = asyncio.run(Advisor(mock).suggest("I want to learn music"))
        assert result.status == "review" and result.reason.startswith("MODEL_")
    mock.infer.side_effect = asyncio.CancelledError()
    with pytest.raises(asyncio.CancelledError):
        asyncio.run(Advisor(mock).suggest("Learn music"))


def test_hallucinated_fields_and_duplicate_options() -> None:
    assert run("Learn music", direction(), direction(), intent="explore").reason == "duplicate"
    assert run("Learn music", direction(), intent="explore").reason == "count"
    result = run("Improve sight reading", dict(direction(), code="untrusted"))
    assert result.status == "review" and result.reason == "MODEL_INVALID_OUTPUT"


def test_oral_action_and_evidence_are_paired() -> None:
    result = run("只练口语，先试两分钟", direction(focus="周末的计划"))
    trial = result.options[0].trial
    assert trial.minutes == 2 and "口述" in trial.task and "听到" in trial.evidence
    assert "周末的计划" in trial.task


@pytest.mark.parametrize(
    ("note", "domain"),
    [
        ("I want to improve French", "learning"),
        ("I want to build a prototype", "project"),
        ("I want a new career", "career"),
        ("I want a daily habit", "habit"),
        ("整理思路", "general"),
    ],
)
def test_domain_templates(note: str, domain: str) -> None:
    assert Context.parse(note).domain == domain
    trial = run(note, direction()).options[0].trial
    assert trial.evidence and "An example" in trial.task and len(trial.stages) == 2


def test_model_sees_no_held_out_expectations() -> None:
    client = AsyncMock(spec=LocalQwen)
    asyncio.run(LocalAdvisor(client).infer(Query(note="I want to learn music.")))
    request = client.chat.call_args.args[0]
    assert request["format"]["properties"]["directions"]["maxItems"] == 2
    assert "expected" not in request["messages"][1]["content"]
    assert "schema" not in request["messages"][1]["content"]


def test_length_and_experience() -> None:
    with pytest.raises(ValueError):
        Context.parse("😀" * 501)
    assert Context.parse("零基础想学做饭").level == "beginner"
    assert Context.parse("I know C++").level == "experienced"
    assert Context.parse("I want a five-minute trial").cap == 5


def test_meridiem_is_not_one_minute() -> None:
    assert Context.parse("Meet at 9:30 am for forty minutes").cap == 40
    assert Context.parse("Meet at 9 am").cap is None


@pytest.mark.parametrize("why", ["跳过基础语法", "Practise async without syntax basics."])
def test_negation_only_in_reason(why: str) -> None:
    note = "Improve Java, skip basics"
    assert run(note, dict(direction(), why=why)).status == "preview"
    assert run(note, dict(direction(focus="Basic syntax"), why=why)).status == "review"


def test_display_duration_matches_focus() -> None:
    result = run("Start a habit, 12 minutes", direction(focus="Draw for 12 minutes."))
    trial = result.options[0].trial
    assert trial.minutes == 12 and ".." not in trial.task


@pytest.mark.parametrize(
    ("note", "name", "focus"),
    [
        ("Start a habit, 12 minutes", "Drawing", "Draw for 20 minutes"),
        ("练习画画", "画五分钟", "画十分钟"),
        ("Improve my routine, tired", "Read", "Read for 8 minutes"),
        ("Build a read-only tool", "Group", "ls -1"),
    ],
)
def test_inconsistent_or_unsupported_action(note: str, name: str, focus: str) -> None:
    assert run(note, direction(name, focus)).status == "review"


@pytest.mark.parametrize(
    ("note", "word"),
    [
        ("想开发离线应用", "本地"),
        ("I want to build a tool to sort files, originals read-only", "mock"),
        ("想练旅行英语，只练口语", "口述"),
        ("I want a piano habit", "play"),
        ("想练面试自我介绍，只说不写", "职责"),
        ("Improve my CV", "contribution"),
    ],
)
def test_specific_starter_without_inference(note: str, word: str) -> None:
    provider = AsyncMock()
    reply = asyncio.run(Advisor(provider).suggest(note))
    provider.infer.assert_not_called()
    assert reply.status == "preview" and reply.source == "template"
    assert word in reply.options[0].trial.task


def test_open_ended_project_still_needs_choices() -> None:
    advice = run(
        "I want an app but I'm unsure which",
        direction("One", "Track time"),
        direction("Two", "Search notes"),
        intent="explore",
    )
    assert advice.source == "model" and len(advice.options) == 2


def test_local_template_obeys_low_energy_and_budget() -> None:
    advice = asyncio.run(Advisor(None).suggest("想养成阅读习惯，很累，只有两分钟"))
    assert advice.options[0].trial.minutes == 2


@pytest.mark.parametrize(
    "note", ["想学 Java，今天只有三分钟。", "Learn Kotlin. Only 3 minutes."]
)
def test_alternative_exercises_are_not_a_combined_plan(note: str) -> None:
    reply = asyncio.run(Advisor(None).suggest(note))
    assert reply.source == "template" and reply.intent == "explore"
    first, second = reply.options
    assert first.trial.minutes == second.trial.minutes == 3
    assert "red" in first.trial.evidence and first.trial.evidence != second.trial.evidence
    assert first.trial.stages != second.trial.stages


@pytest.mark.parametrize(
    "note", ["Learn Java for interviews", "想学 Java，我想开发网站", "Learn Rust. No videos."]
)
def test_specific_learning_goals_do_not_use_generic_exercises(note: str) -> None:
    assert asyncio.run(Advisor(None).suggest(note)).source is None
