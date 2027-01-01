"""Offline acceptance checks for the probe. No model or user data is needed."""

import asyncio
import json
from unittest.mock import AsyncMock

import pytest

from tests.goal_cases import CASES, Case
from tests.goal_probe import Action, Analysis, Direction, GoalProbe, Route
from tests.goal_review import ConstraintCheck, Review, replay
from tests.goal_templates import minutes


def test_cases_cover_both_languages_and_ids() -> None:
    assert len({c.key for c in CASES}) == len(CASES) == 30
    for ch, en in zip(CASES[::2], CASES[1::2], strict=True):
        assert ch.key.removesuffix("-CH") == en.key.removesuffix("-EN")
        assert ch.expected == en.expected
        if ch.per_action:
            assert minutes(ch.text) == minutes(en.text) == ch.per_action


def test_budget_unknown_or_ambiguous() -> None:
    assert minutes("Pick a subject") is None
    assert minutes("20 minutes today, 10 minutes tomorrow") is None
    assert minutes("I can try for half an hour") == 30
    assert minutes("Book an event in 30 minutes") is None


def test_multiple_actions_can_break_total_limit() -> None:
    case = Case("mock", "English", "One trial", "explore", 5, 5)
    d = Direction(name="Choice", reason="Practice")
    analysis = Analysis(intent="explore", options=[d, d])
    route = Route(
        stages=["A", "B"],
        actions=[
            Action(task="Write", minutes=4, evidence="Draft"),
            Action(task="Review", minutes=4, evidence="Notes"),
        ],
    )
    assert Review(case, analysis, route).issues() == ["duplicate-options", "total-budget"]


def test_replay_keeps_errors_and_does_not_accept_partial_batches() -> None:
    lines = [json.dumps({"id": c.key, "elapsed": 1, "error": "TimeoutError"}) for c in CASES]
    assert replay(lines)["mechanical_passes"] == 0
    with pytest.raises(ValueError, match="Repeated"):
        replay(lines + [lines[0]])
    with pytest.raises(ValueError, match="Incomplete"):
        replay(lines[1:])


def test_routing_never_expands_events_or_forwards_gold_fields() -> None:
    case = Case("synthetic", "English", "Meet tomorrow at noon", "event")
    probe = GoalProbe()
    chat = AsyncMock(
        return_value={"intent": "event", "options": [{"name": "Extra", "reason": "Ignore"}]}
    )
    probe.model.chat = chat  # type: ignore[method-assign]
    row = asyncio.run(probe.evaluate(case))
    assert "route" not in row
    chat.assert_awaited_once()
    request = chat.call_args.args[0]
    assert json.loads(request["messages"][1]["content"]) == {
        "note": case.text,
        "language": case.language,
    }


def test_failed_expansion_is_never_retried_or_substituted() -> None:
    probe = GoalProbe()
    chat = AsyncMock(
        side_effect=[
            {"intent": "goal", "options": [{"name": "A", "reason": "B"}]},
            TimeoutError(),
        ]
    )
    probe.model.chat = chat  # type: ignore[method-assign]
    row = asyncio.run(probe.evaluate(CASES[-1]))
    assert row["error"] == "TimeoutError" and "route" not in row
    assert chat.await_count == 2


def test_constraints_do_not_need_case_labels() -> None:
    analysis = Analysis(intent="goal", options=[Direction(name="Skill", reason="Practice")])
    route = Route(
        stages=["Start", "Review"],
        actions=[Action(task="Write notes", minutes=10, evidence="A text file")],
    )
    check = ConstraintCheck.flags
    assert check("Study tomorrow at 7 pm", analysis, route) == ["check-fixed-time"]
    assert check("明晚七点复习", analysis, route) == ["check-fixed-time"]
    assert check("Speaking only. Five minutes.", analysis, route) == [
        "over-budget",
        "written-work",
    ]
    assert check("只练口语，今天有二十分钟", analysis, route) == ["written-work"]
    assert check("Review code by 5 pm", analysis, route) == []


def test_review_keeps_fixed_meetings_out_of_task_drafts() -> None:
    flags = ConstraintCheck.flags
    task = Analysis(intent="task", options=[])
    event = Analysis(intent="event", options=[])
    note = "Project meeting tomorrow from 3 to 4 pm."
    assert flags(note, task, None) == ["check-fixed-time"]
    assert flags(note, event, None) == []
