"""Local-only routing and constraints. This module never allocates time slots."""

import re
from dataclasses import dataclass
from typing import Literal

from app.planning.duration import lengths
from app.planning.signals import detect
from app.recommendation.target import Target, target

Domain = Literal["learning", "career", "project", "habit", "general"]
Intent = Literal["event", "task", "goal", "explore"]
Level = Literal["unspecified", "beginner", "experienced"]

# Don't let a duration (or the name of a weekday) turn a goal into an appointment.
_OPEN = (
    r"没想好|不确定|没决定|不知道|未决定|还没选|"
    r"unsure|not sure|don't know|no idea|"
    r"haven't decided|undecided"
)
_TOPIC = (
    r"(?:我)?(?:想|想要|准备)?(?:学|学习|"
    r"了解|入门)\s*[\w+#. ]{1,18}|(?:i (?:want to|"
    r"would like to) )?(?:learn|study|"
    r"try) [\w+#. ]{1,30}"
)
_PURPOSE = (
    r"作品集|求职|找工作|做一个|计划做|想用|养成|能力|"
    r"水平|技能|练习|提高|提升|改善|入门后|面试|习惯|"
    r"开发|做个|制作|项目|掌握|搭建|优化|恢复|整理|"
    r"应聘|练|想做|improve|refresh|practi[cs]e|habit|build|"
    r"interview|portfolio|apply|organise|organize|"
    r"resume|create|develop|start a|work on|"
    r"i want (?:a|an|to) |i would like to|i'd like to"
)
_PRACTICE = (
    r"口语|只练口语|只说不写|只口述|不写字|只练说|"
    r"speaking only|oral only|no writing|spoken only|"
    r"only speak|only speaking"
)

_EXPERIENCE = (
    r"有经验|有基础|熟悉|跳过(?:基础|语法)|写过|工作经验|"
    r"experienced|skip .*syntax|skip .*basics|i know |"
    r"worked with|years? (?:of |using )"
)
_BEGINNER = (
    r"零基础|新手|从没|没有经验|没基础|没学过|没接触|"
    r"入门者|beginner|new to|no experience|never used|"
    r"from scratch"
)


def budget(text: str) -> tuple[int | None, bool]:
    """A single trial must fit one slot. Don't add slots or infer an absent budget."""
    clean = re.sub(r"(?<=\w)-(?=minutes?\b|hours?\b)", " ", text.lower())
    # In "9:30 am", the generic duration parser could otherwise read "a m".
    clean = re.sub(r"\b[ap]\.?m\b\.?", " ", clean)
    tens = {"twenty": 20, "thirty": 30, "forty": 40, "fifty": 50, "sixty": 60}
    clean = re.sub(
        r"\b(twenty|thirty|forty|fifty|sixty)(?=\s+min)",
        lambda m: str(tens[m[1]]),
        clean,
    )
    spans = lengths(clean)
    if len(spans) > 1 or (spans and spans[0][2] is None):
        return None, True
    return (spans[0][2] if spans else None), False


@dataclass(frozen=True)
class Context:
    text: str
    chinese: bool
    domain: Domain
    intent: Intent | None
    level: Level
    cap: int | None
    flags: frozenset[str]
    review: str | None
    outcome: Target

    @classmethod
    def parse(cls, note: str) -> "Context":
        note = note.strip()
        if not note or len(note.encode("utf-16-le")) > 2000:
            raise ValueError("Invalid goal length")
        text = note.lower().replace("’", "'")

        def has(pattern: str) -> bool:
            return re.search(pattern, text) is not None

        domain: Domain = "general"
        outcome = target(text)
        if outcome == "build":
            domain = "project"
        elif outcome in ("use", "space"):
            domain = "general"
        elif outcome == "portfolio":
            domain = "career"
        elif outcome == "resume" or has(r"习惯|每天坚持|养成|habit|routine"):
            domain = "habit"
        elif has(
            r"职业|简历|工作机会|找工作|求职|应聘|转行|换工作|"
            r"作品集|面试|career|job\b|roles?\b|portfolio|résumé|"
            r"\bcv\b|\binterviews?\b|my resume"
        ):
            domain = "career"
        elif has(
            r"想练|练习|学习|复习|提升|提高|"
            r"\b(?:learn|practi[cs]e|improve|refresh)\b"
        ) and has(
            r"接口设计|后端|数据库|表格|backend|"
            r"api design|sql\b|tabular|spreadsheet"
        ):
            # A missing project or dataset in the note is not a request to create software.
            domain = "learning"
        elif has(
            r"项目|做个|工具|开发|脚本|软件|应用|"
            r"project|build|app\b|tool\b|script\b|organis(?:er|"
            r"ing)|organiz(?:er|ing)"
        ):
            domain = "project"
        elif has(
            r"学|复习|练|英语|技能|水平|能力|learn|study|improve|refresh|practi[cs]e|skill"
        ):
            domain = "learning"
        level: Level = (
            "beginner"
            if has(_BEGINNER)
            else "experienced"
            if has(_EXPERIENCE)
            else "unspecified"
        )
        flags = frozenset(
            name
            for name, pattern in (
                ("oral", _PRACTICE),
                (
                    "offline",
                    r"离线|本地|不联网|不接云|offline|no internet|local[ -]only|"
                    r"no cloud|no external services|不想用外部服务|不用外部服务",
                ),
                (
                    "no-purchase",
                    r"不买|不购买|零预算|不花钱|"
                    r"without buying|no purchases?|no budget",
                ),
                ("no-video", r"不看视频|不用视频|no videos?|without videos?|avoid videos?"),
                (
                    "read-only",
                    r"原文件|原图|原始照片|只读|只能读取|"
                    r"read[ -]only|original (?:file|photo)|originals",
                ),
                ("low-energy", r"累|没精力|tired|exhausted|low energy"),
                ("no-basics", r"跳过(?:基础|语法)|skip .*syntax|skip .*basics"),
            )
            if has(pattern)
        )
        cap, ambiguous = budget(text)
        kinds = {span.kind for span in detect(note)}
        intent: Intent | None = None
        review = None
        if "FIXED" in kinds:
            if kinds.intersection({"TENTATIVE", "DEADLINE"}) or has(
                r"不在|不要安排|not at|can't|unavailable|不能安排"
            ):
                review = "check-time"
            else:
                intent = "event"
        elif "DEADLINE" in kinds:
            if has(r"想学|习惯|i want to learn|habit"):
                review = "check-time"
            else:
                intent = "task"
        elif ambiguous:
            review = "check-duration"
        elif has(r"^(?:请)?(?:写完|提交|发送|finish |submit |send )"):
            intent = "task"
        elif outcome == "conflict":
            review = "check-purpose"
        elif has(_OPEN):
            intent = "explore"
        elif outcome in ("use", "space", "resume", "portfolio"):
            intent = "goal"
        elif outcome == "build":
            intent = "goal"
        elif re.fullmatch(
            _TOPIC, re.split(r"[,，。!?！？;；]", text)[0].split(". ")[0].rstrip(".")
        ):
            intent = "goal" if has(r"面试|水平|能力|improve|for |practi[cs]e") else "explore"
        elif has(_PURPOSE):
            intent = "goal"
        return cls(
            note, has(r"[\u4e00-\u9fff]"), domain, intent, level, cap, flags, review, outcome
        )
