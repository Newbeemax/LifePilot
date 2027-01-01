"""Replay synthetic rows. Mechanical checks alone cannot establish quality."""

import json
import re
import sys
from dataclasses import dataclass
from math import ceil
from statistics import median

from app.planning.signals import detect
from tests.goal_cases import CASES, Case
from tests.goal_probe import Analysis, Route
from tests.goal_templates import minutes


class ConstraintCheck:
    """Post-hoc experiment on note and response only. Flag for review, never repair a score."""

    @staticmethod
    def flags(note: str, analysis: Analysis, route: Route | None) -> list[str]:
        flags: list[str] = []
        if analysis.intent != "event" and any(span.kind == "FIXED" for span in detect(note)):
            flags.append("check-fixed-time")
        if analysis.intent in {"event", "task"}:
            return flags
        if route is None:
            return [*flags, "no-route"]
        cap = minutes(note)
        if cap is not None and any(action.minutes > cap for action in route.actions):
            flags.append("over-budget")
        if re.search(r"只练口语|speaking only|oral only", note, re.I) and re.search(
            r"默写|写下|纸上|笔记|打字|\b(write|type|paper|text file)\b",
            route.model_dump_json(),
            re.I,
        ):
            flags.append("written-work")
        return flags


@dataclass(frozen=True)
class Review:
    """No model call or gold-label-based correction. Keep failed rows in the denominator."""

    case: Case
    analysis: Analysis
    route: Route | None

    def issues(self) -> list[str]:
        issues: list[str] = []
        intent = self.analysis.intent
        if intent != self.case.expected:
            issues.append("intent")
        if intent in ("event", "task"):
            if self.route is not None:
                issues.append("unexpected-route")
            return issues
        options = self.analysis.options
        if not options or (intent == "explore" and len(options) < 2):
            issues.append("options")
        if any(not o.name.strip() or not o.reason.strip() for o in options):
            issues.append("blank-option")
        if len({o.name.strip().casefold() for o in options}) < len(options):
            issues.append("duplicate-options")
        if not self.route:
            return [*issues, "missing-route"]
        actions = self.route.actions
        if any(not a.evidence.strip() or not a.task.strip() for a in actions):
            issues.append("blank-action")
        if any(not s.strip() for s in self.route.stages):
            issues.append("blank-stage")
        if len({a.task.strip().casefold() for a in actions}) < len(actions):
            issues.append("duplicate-actions")
        cap = self.case.per_action
        if cap is not None and any(a.minutes > cap for a in actions):
            issues.append("action-budget")
        if self.case.total is not None and sum(a.minutes for a in actions) > self.case.total:
            issues.append("total-budget")
        return issues


def replay(lines: list[str]) -> dict[str, object]:
    samples = {case.key: case for case in CASES}
    issues: dict[str, list[str]] = {}
    warnings: dict[str, list[str]] = {}
    times: list[float] = []
    ignored: list[str] = []
    mismatches: list[str] = []
    for line in lines:
        row = json.loads(line)
        key = row["id"]
        if key not in samples:
            raise ValueError("Repeated or unknown case")
        case = samples.pop(key)
        times.append(float(row["elapsed"]))
        if "error" in row:
            issues[key] = ["inference"]
            continue
        analysis = Analysis.model_validate(row["analysis"])
        route = Route.model_validate(row["route"]) if "route" in row else None
        if analysis.intent in {"task", "event"} and analysis.options:
            ignored.append(key)
        if analysis.intent == "goal" and len(analysis.options) > 1:
            mismatches.append(key)
        blocked = ConstraintCheck.flags(case.text, analysis, route)
        if blocked:
            warnings[key] = blocked
        flags = Review(case, analysis, route).issues()
        if flags:
            issues[key] = flags
    if samples:
        raise ValueError("Incomplete batch")
    return {
        "review_flags": warnings,
        "count": len(times),
        "mechanical_passes": len(times) - len(issues),
        "issues": issues,
        "discard_options": ignored,
        "extra_goal_options": mismatches,
        "median": round(median(times), 3),
        "p95": sorted(times)[ceil(0.95 * len(times)) - 1],
    }


if __name__ == "__main__":
    sys.stdout.write(json.dumps(replay(sys.stdin.readlines())) + "\n")
