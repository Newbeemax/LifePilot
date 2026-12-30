"""Keep untrusted model proposals separate from the evidence returned to Java."""

from typing import Literal

from pydantic import Field, field_validator

from app.inference import Payload

Kind = Literal[
    "DATE", "FIXED", "DEADLINE", "WINDOW", "DURATION", "RELATIVE", "FLEXIBLE", "TENTATIVE"
]
Issue = Literal[
    "UNVERIFIED_TIME",
    "CHECK_TIME",
    "MISSING_DURATION",
    "AMBIGUOUS_DURATION",
    "INVALID_DURATION",
    "CHECK_DEADLINE",
    "TENTATIVE",
    "CHECK_RANGE",
    "CHECK_SOURCE",
]


class InterpretationInput(Payload):
    text: str = Field(min_length=1, max_length=1000, pattern=r"\S")

    @field_validator("text")
    @classmethod
    def limit_units(cls, text: str) -> str:
        if len(text.encode("utf-16-le")) > 2000:
            raise ValueError("Note exceeds the desktop limit")
        return text


class Quote(Payload):
    kind: Kind
    phrase: str = Field(min_length=1, max_length=128, pattern=r"\S")


class Proposal(Payload):
    source: str = Field(min_length=1, max_length=1000, pattern=r"\S")
    title: str = Field(max_length=255)
    signals: list[Quote] = Field(max_length=12)
    estimate: int = Field(ge=0, le=1439)

    @field_validator("title")
    @classmethod
    def plain_title(cls, value: str) -> str:
        if not value.isprintable() or len(value.encode("utf-16-le")) > 510:
            raise ValueError("Invalid title")
        return value.strip()


class Proposals(Payload):
    items: list[Proposal] = Field(min_length=1, max_length=8)


class Evidence(Quote):
    # Half-open UTF-16 positions permit direct Java substring and JS slice verification.
    start: int
    end: int


class Candidate(Payload):
    id: str
    title: str
    source: str
    sourceStart: int
    sourceEnd: int
    timeEvidence: list[Evidence]
    durationMinutes: int | None
    durationSource: Literal["USER", "MODEL", "DEFAULT"] | None
    tentative: bool
    optional: bool
    needsClarification: bool
    issues: list[Issue]


class Interpretation(Payload):
    items: list[Candidate]
    unassignedText: bool
