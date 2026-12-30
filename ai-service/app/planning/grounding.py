"""Map suggestions to disjoint source passages. Never accept generated timestamps."""

import re
from typing import Literal

from app.planning.duration import lengths
from app.planning.schemas import (
    Candidate,
    Evidence,
    Interpretation,
    Issue,
    Proposal,
    Proposals,
)
from app.planning.signals import APPOINTMENT, CLOCK, RANGE, Span, detect, suspect_clock

_FILLER = re.compile(r"(?:\W|\b(?:and|then|also)\b|以及|然后|还有|另外|并且|再)+", re.I)
_DURATION_ONLY = re.compile(
    r"(?:大概|约|预计|大约|需要|需|耗时|用时|时长|左右|共|"
    r"\b(?:it|this|should|will|take|takes|about|around|roughly|for|approximately)\b|\W)+",
    re.I,
)


def _units(text: str) -> int:
    return len(text.encode("utf-16-le")) // 2


def _supplement(text: str) -> bool:
    """A separate duration-only clause modifies the preceding task."""
    spans = lengths(text)
    if len(spans) != 1:
        return False
    start, end, _ = spans[0]
    rest = text[:start] + text[end:]
    return not rest or _DURATION_ONLY.fullmatch(rest) is not None


def _omitted(text: str) -> bool:
    return bool(text) and _FILLER.fullmatch(text) is None


class Grounding:
    def __init__(self, note: str) -> None:
        self.note = note

    def interpret(self, batch: Proposals) -> Interpretation:
        cursor = 0
        missing = False
        passages: list[tuple[int, Proposal]] = []

        def check_gap(end: int) -> bool:
            # A model may omit a duration-only sentence instead of returning it as a row.
            gap = self.note[cursor:end]
            if passages and _supplement(gap):
                pos, prev = passages[-1]
                source = self.note[pos:end].rstrip()
                passages[-1] = (pos, prev.model_copy(update={"source": source}))
                return False
            return _omitted(gap)

        for row in batch.items:
            quote = row.source.strip()
            start = self.note.find(quote, cursor)
            if start < 0:
                # A fabricated, duplicated or reordered clause cannot own any signal.
                missing = True
                continue
            gap = check_gap(start)
            missing |= gap
            cursor = start + len(quote)
            if passages and not gap and _supplement(quote):
                pos, prev = passages[-1]
                passages[-1] = (pos, prev.model_copy(update={"source": self.note[pos:cursor]}))
            else:
                passages.append((start, row.model_copy(update={"source": quote})))
        missing |= check_gap(len(self.note))
        if not passages:
            raise ValueError("No verified task source")
        return Interpretation(
            items=[self._candidate(i, pos, row) for i, (pos, row) in enumerate(passages, 1)],
            unassignedText=missing,
        )

    def _candidate(self, index: int, pos: int, row: Proposal) -> Candidate:
        text = row.source
        found = detect(text)
        issues: list[Issue] = []
        if not row.title or _supplement(text):
            issues.append("CHECK_SOURCE")
        explicit = lengths(text)
        for a, b, _ in explicit:
            span = Span(a, b, "DURATION")
            if not any(span.overlaps(other) for other in found):
                found.append(span)

        # A novel expression remains visible for review. Local matches override
        # conflicting model labels such as treating "in 30 minutes" as a duration.
        for hint in row.signals:
            phrase = hint.phrase.strip()
            start = text.find(phrase)
            if start < 0:
                issues.append("UNVERIFIED_TIME")
                continue
            candidate = Span(start, start + len(phrase), hint.kind)
            if any(candidate.overlaps(s) for s in found):
                continue
            found.append(candidate)
            issues.append("CHECK_TIME")

        found.sort(key=lambda s: s.start)

        def evidence(s: Span) -> Evidence:
            value = text[s.start : s.end]
            offset = _units(self.note[: pos + s.start])
            return Evidence(kind=s.kind, phrase=value, start=offset, end=offset + _units(value))

        kinds = [s.kind for s in found]
        for span in found:
            phrase = text[span.start : span.end]
            if span.kind in ("FIXED", "DEADLINE") and suspect_clock(phrase):
                issues.append("CHECK_RANGE" if RANGE.search(phrase) else "CHECK_TIME")
        tentative = "TENTATIVE" in kinds
        if tentative:
            issues.append("TENTATIVE")
        if any(kinds.count(k) > 1 for k in ("FIXED", "DEADLINE", "DATE", "WINDOW", "RELATIVE")):
            issues.append("CHECK_TIME")
        if "DEADLINE" in kinds and not any(
            CLOCK.search(text[s.start : s.end]) for s in found if s.kind == "DEADLINE"
        ):
            issues.append("CHECK_DEADLINE")

        minutes: int | None = None
        source: Literal["USER", "MODEL", "DEFAULT"] | None = None
        interval = any(
            span.kind == "FIXED" and RANGE.fullmatch(text[span.start : span.end])
            for span in found
        )
        if len(explicit) > 1:
            issues.append("AMBIGUOUS_DURATION")
        elif explicit:
            minutes = explicit[0][2]
            if minutes is None:
                issues.append("INVALID_DURATION")
            else:
                source = "USER"
        elif "DURATION" in kinds:
            issues.append("INVALID_DURATION")
        elif not interval and ("FIXED" in kinds or APPOINTMENT.search(text)):
            issues.append("MISSING_DURATION")
        elif not interval and "RELATIVE" not in kinds and not tentative and not issues:
            minutes = row.estimate or 30
            source = "MODEL" if row.estimate else "DEFAULT"

        return Candidate(
            id=f"p{index}",
            title=row.title or " ".join(text.split())[:120],
            source=text,
            sourceStart=_units(self.note[:pos]),
            sourceEnd=_units(self.note[: pos + len(text)]),
            timeEvidence=[evidence(s) for s in found],
            durationMinutes=minutes,
            durationSource=source,
            tentative=tentative,
            optional="FLEXIBLE" in kinds,
            needsClarification=bool(issues),
            issues=list(dict.fromkeys(issues)),
        )
