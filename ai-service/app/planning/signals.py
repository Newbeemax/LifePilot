"""Classify common Chinese and English time spans without evaluating calendar dates."""

import re
from dataclasses import dataclass

from app.planning.duration import LENGTH
from app.planning.schemas import Kind

_DAY = (
    r"(?:大后天|后天|明天|今天|明日|今日|今晚|明早|明晚|今早|"
    r"(?:下下|下|本|这)?(?:周|星期|礼拜)[一二三四五六日天]|"
    r"\d{4}-\d{1,2}-\d{1,2}|(?:\d{4}年)?\d{1,2}月\d{1,2}[日号]?|"
    r"\b(?:the day after tomorrow|tomorrow|today|tonight|"
    r"(?:(?:next|this)\s+)?(?:mon|tues|wednes|thurs|fri|satur|sun)day)\b)"
)
_PERIOD = r"(?:凌晨|早上|上午|中午|下午|傍晚|晚上|夜里|\b(?:morning|afternoon|evening|night)\b)"
_CLOCK = (
    r"(?:(?:凌晨|早上|上午|中午|下午|傍晚|晚上)?"
    r"(?:[零〇一二两三四五六七八九十\d]{1,3}[点時时](?:半|一刻|三刻|[零〇一二三四五六七八九十\d]{1,3}分?)?"
    r"|(?<!\d)\d{1,2}[:：]\d{2}(?:\s*[ap]\.?m\.?)?)"
    r"|\b\d{1,2}\s*[ap]\.?m\b|\b(?:noon|midnight)\b)"
)
_RANGE = (
    rf"(?:\bfrom\s+)?(?:{_CLOCK}|(?<![\d-])\b\d{{1,2}})\s*(?:到|至|[-–—~]|\bto\b|\buntil\b)\s*"
    rf"(?:{_CLOCK}|\d{{1,2}}\b(?!-))"
)
_DEADLINE = (
    rf"(?:(?:{_DAY}\s*)?(?:{_CLOCK}|{_PERIOD}|{_DAY})(?:下班|结束)?(?:之|以)?前|"
    rf"(?:最晚|截至|截止到?|不晚于)\s*(?:{_DAY}\s*)?(?:{_CLOCK}|{_PERIOD}|{_DAY})|"
    rf"\b(?:due(?:\s+by)?|by|before|no later than)\s+"
    rf"(?:(?:{_DAY}\s+)?{_CLOCK}(?:\s+{_DAY})?|(?:end of\s+)?{_DAY}(?:\s+{_PERIOD})?))"
)


@dataclass(frozen=True)
class Span:
    start: int
    end: int
    kind: Kind

    def overlaps(self, other: "Span") -> bool:
        return self.start < other.end and other.start < self.end


def _pattern(value: str) -> re.Pattern[str]:
    return re.compile(value, re.I)


RANGE = _pattern(_RANGE)
CLOCK = _pattern(_CLOCK)
APPOINTMENT = _pattern(r"开会|会议|预约|面试|约诊|\b(?:meeting|appointment|interview)\b")
# More specific spans take precedence. For example 5 pm in "by 5 pm" is not a booking.
_RULES: tuple[tuple[Kind, re.Pattern[str]], ...] = (
    (
        "TENTATIVE",
        _pattern(r"可能|也许|不一定|待定|说不定|\b(?:maybe|might|possibly|tentative)\b"),
    ),
    (
        "FLEXIBLE",
        _pattern(
            r"有空|空闲时|有时间|如果方便|\b(?:if (?:I have time|time (?:allows|permits))|"
            r"optional|when free)\b"
        ),
    ),
    ("RELATIVE", _pattern(rf"(?:{LENGTH.pattern})\s*(?:[之以]?后|later\b|from now\b)")),
    ("RELATIVE", _pattern(rf"\b(?:in|after)\s+(?:{LENGTH.pattern})")),
    ("DEADLINE", _pattern(rf"(?:{LENGTH.pattern})\s*[之以]?内")),
    ("DEADLINE", _pattern(rf"\bwithin\s+(?:{LENGTH.pattern})")),
    ("DEADLINE", _pattern(_DEADLINE)),
    ("FIXED", RANGE),
    ("FIXED", CLOCK),
    ("DATE", _pattern(_DAY)),
    ("WINDOW", _pattern(_PERIOD)),
)


_NUMERIC_TIME = _pattern(r"(?<!\d)(\d{1,2})(?:[:：](\d{2})\s*([ap]\.?m\b)?|\s*([ap]\.?m\b))")


def suspect_clock(phrase: str) -> bool:
    """Flag impossible numeric times and reversed 24-hour ranges for review.
    Calendar, locale and daylight-saving checks belong to the Java normaliser.
    """
    readings: list[int] = []
    for match in _NUMERIC_TIME.finditer(phrase):
        hour = int(match[1])
        minute = int(match[2] or 0)
        if minute > 59:
            return True
        if match[3] or match[4]:
            if not 1 <= hour <= 12:
                return True
        elif hour > 23:
            return True
        else:
            readings.append(hour * 60 + minute)
    return len(readings) == 2 and readings[1] <= readings[0]


def detect(text: str) -> list[Span]:
    spans: list[Span] = []
    for kind, pattern in _RULES:
        for match in pattern.finditer(text):
            # Bare quantities such as "read chapters 3-5" are not clock ranges.
            if pattern is RANGE and not CLOCK.search(match[0]):
                continue
            candidate = Span(*match.span(), kind)
            if not any(candidate.overlaps(s) for s in spans):
                spans.append(candidate)
    return spans
