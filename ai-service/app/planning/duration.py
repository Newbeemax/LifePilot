"""Read explicit lengths. A model estimate can never override a quoted length."""

import re
from decimal import Decimal

_WORDS = {
    s: i
    for i, s in enumerate(
        "zero one two three four five six seven eight nine ten eleven twelve".split()
    )
}
_CN = {s: i for i, s in enumerate("零一二三四五六七八九")}
_CN.update({"两": 2, "〇": 0})
_NUMBER = (
    r"(?:\d+(?:\.\d+)?|[零〇一二两三四五六七八九十百]+|"
    r"one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|an?|half)"
)
_HOUR = r"(?:个?小时|hrs?\b|hours?\b|h\b)"
_MINUTE = r"(?:分钟|mins?\b|minutes?\b|m\b)"
# Explicit whole durations only. Do not interpret an offset such as "in 30 minutes"
# as work to schedule for 30 minutes.
LENGTH = re.compile(
    rf"(?<![a-zA-Z\d.])(?P<n>{_NUMBER}|半)\s*"
    rf"(?:(?P<extra>and\s+a\s+half|个?半)?\s*(?:an?\s+)?(?P<h>{_HOUR})"
    rf"(?:(?P<tail>半|\s+and\s+a\s+half\b)|\s*(?:and\s+)?"
    rf"(?P<m>{_NUMBER})\s*{_MINUTE})?"
    rf"|(?P<min>{_MINUTE}))",
    re.I,
)
_DELAY_PREFIX = re.compile(r"\b(?:in|after|within)\s*$", re.I)
_DELAY_SUFFIX = re.compile(r"^\s*(?:[以之]?后|[以之]?内|later\b|from now\b)", re.I)


def _number(value: str) -> Decimal:
    value = value.lower()
    if value in {"半", "half"}:
        return Decimal("0.5")
    if value in {"a", "an"}:
        return Decimal(1)
    if value in _WORDS:
        return Decimal(_WORDS[value])
    if value in _CN:
        return Decimal(_CN[value])
    if value[0].isdecimal():
        return Decimal(value)
    if len(value) > 6:
        raise ValueError("Unsupported number")
    for unit, scale in (("百", 100), ("十", 10)):
        if unit in value:
            left, right = value.split(unit, 1)
            if unit in right or len(left) > 1:
                raise ValueError("Ambiguous number")
            right = right.lstrip("零〇")
            return (_number(left) if left else Decimal(1)) * scale + (
                _number(right) if right else 0
            )
    raise ValueError("Unsupported number")


def lengths(text: str) -> list[tuple[int, int, int | None]]:
    """Return local spans and verified whole minutes. None marks invalid lengths."""
    found: list[tuple[int, int, int | None]] = []
    for match in LENGTH.finditer(text):
        start, end = match.span()
        if _DELAY_PREFIX.search(text[:start]) or _DELAY_SUFFIX.match(text[end:]):
            continue
        try:
            value = _number(match["n"])
            if match["h"]:
                value *= 60
                if match["extra"] or match["tail"]:
                    value += 30
                if match["m"]:
                    value += _number(match["m"])
            valid = 1 <= value <= 1439 and value == int(value)
            found.append((start, end, int(value) if valid else None))
        except ValueError:
            found.append((start, end, None))
    return found
