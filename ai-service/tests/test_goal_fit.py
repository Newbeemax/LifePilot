"""End-to-end offline checks for user purpose, scope and unsupported assumptions."""

import asyncio
from unittest.mock import AsyncMock

import pytest

from app.recommendation.advisor import Advisor
from app.recommendation.policy import Context
from tests.test_goal_rules import direction, run


@pytest.mark.parametrize(
    ("note", "target", "domain"),
    [
        ("想开发一款阅读习惯应用", "build", "project"),
        ("I want to develop a habit tracker", "build", "project"),
        ("用现有工具整理账目，不需要开发软件", "use", "general"),
        ("Use my tracking app, don't build a tool", "use", "general"),
        ("想用 Python 做一个小工具", "build", "project"),
        ("I want to use Python to create an app", "build", "project"),
        ("I want to build a habit of reading", "unspecified", "habit"),
        ("整理书桌上的物品", "space", "general"),
        ("Organize a digital folder on my desktop", "unspecified", "general"),
        ("想恢复写作", "resume", "habit"),
        ("Build a portfolio website", "build", "project"),
        ("想做一个数据分析作品集", "portfolio", "career"),
        ("I want to improve my resume writing skills", "unspecified", "career"),
    ],
)
def test_focus_precedence(note: str, target: str, domain: str) -> None:
    ctx = Context.parse(note)
    assert (ctx.outcome, ctx.domain) == (target, domain)


@pytest.mark.parametrize(
    ("note", "word"),
    [
        ("I want to practise backend API design", "404"),
        ("想整理房间，只有三分钟", "物品"),
        ("想准备数据分析作品集", "模拟"),
        ("I want to improve SQL query skills", "9"),
        ("I want to use my expense tracker", "expense"),
        ("想开发习惯记录工具", "打卡"),
        ("I want to create a book lending app", "loan"),
        ("想提高索引优化能力", "用户"),
    ],
)
def test_specific_actions_are_verifiable_without_a_model(note: str, word: str) -> None:
    provider = AsyncMock()
    result = asyncio.run(Advisor(provider).suggest(note))
    provider.infer.assert_not_called()
    assert result.source == "template" and result.status == "preview"
    trial = result.options[0].trial
    assert word in (trial.task + trial.evidence)
    assert trial.minutes <= (Context.parse(note).cap or 10)


@pytest.mark.parametrize(
    ("note", "bad", "cause"),
    [
        ("Build a reminder tool", "Install a timer", "goal-drift"),
        ("Use the existing app", "Develop a dashboard", "goal-drift"),
        ("Improve my listening", "Buy a course", "unverified-resource"),
        ("Improve my code", "Open your legacy project", "unverified-resource"),
        ("Improve concurrency", "Process live traffic", "unverified-resource"),
        ("提高并发编程能力", "使用生产流量", "unverified-resource"),
        ("想练习排错", "查看生产日志", "unverified-resource"),
        ("Improve my French", "Speak fluently instantly", "unsupported-claim"),
        ("想练发音，不买课程", "付费课程", "constraint-no-purchase"),
        ("Improve analysis offline", "Query a public API", "constraint-offline"),
    ],
)
def test_mismatch_does_not_reach_preview(note: str, bad: str, cause: str) -> None:
    reply = run(note, direction(focus=bad))
    assert reply.reason == cause and reply.status == "review" and not reply.options


def test_conflicting_product_objectives_request_review() -> None:
    result = asyncio.run(Advisor(None).suggest("Build a new app, but don't build an app"))
    assert result.reason == "check-purpose" and not result.options


def test_duplicate_exercises_are_not_two_choices() -> None:
    result = run(
        "Learn music", direction("A", "Sing"), direction("B", "sing."), intent="explore"
    )
    assert result.reason == "duplicate-focus"


def test_temporal_signals_precede_goal_inference() -> None:
    result = asyncio.run(Advisor(None).suggest("Review my portfolio at 8 pm tomorrow"))
    assert result.status == "routed" and result.intent == "event"


def test_specialist_request_not_replaced_by_generic_exercise() -> None:
    note = "I want to improve backend security"
    assert run(note, direction(focus="Input validation")).source == "model"


@pytest.mark.parametrize("note", ["提交作品集", "Send my portfolio"])
def test_single_deliverable_beats_portfolio_topic(note: str) -> None:
    assert Context.parse(note).intent == "task"


def test_missing_project_does_not_change_learning_outcome() -> None:
    note = "I want to practise API design. No project available."
    assert Context.parse(note).domain == "learning"
    assert "404" in asyncio.run(Advisor(None).suggest(note)).options[0].trial.evidence


def test_habit_building_is_not_app_development() -> None:
    assert Context.parse("Build a habit of walking using an app").outcome == "use"


def test_specific_sql_request_not_diluted_by_general_template() -> None:
    assert (
        run("Improve my SQL joins", direction(focus="Join two mock tables")).source == "model"
    )


@pytest.mark.parametrize(
    "note", ["想做按标签筛选资料的应用", "Build a tool to filter photos by tag"]
)
def test_tag_filter_has_a_negative_example(note: str) -> None:
    result = asyncio.run(Advisor(None).suggest(note))
    assert result.source == "template"
    trial = result.options[0].trial
    assert "A" in trial.evidence and "B" in trial.evidence


def test_practice_precedes_reflection_for_a_beginner() -> None:
    reply = run("I am a beginner. Improve my lettering", direction(focus="Trace a line"))
    trial = reply.options[0].trial
    assert "Trace a line" in trial.task and "attempt" in trial.evidence


def test_tool_use_translates_into_an_operation() -> None:
    reply = run("Use my app to practise sorting", direction(focus="Sort the example list"))
    assert "existing tool" in reply.options[0].trial.task


@pytest.mark.parametrize(
    ("note", "expected"),
    [
        ("想用 Python 做图片整理工具", "build"),
        ("用现有应用写报告", "use"),
        ("Use Python to make a file sorter app", "build"),
        ("Use my existing app to create a report", "use"),
    ],
)
def test_which_object_is_being_created(note: str, expected: str) -> None:
    assert Context.parse(note).outcome == expected


def test_career_exploration_samples_job_duties() -> None:
    result = run(
        "I am unsure which career to choose",
        direction("Front-end developer", "Master JavaScript"),
        direction("Data analyst", "Learn spreadsheets"),
        intent="explore",
    )
    ui, data = result.options
    assert "search box" in ui.trial.task and "20%" in data.trial.evidence
    assert ui.trial.stages[0] == ui.direction.name
    assert result.source == "model"
