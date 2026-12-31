"""Synthetic probe on the private inference network. Never use personal notes here."""

import argparse
import asyncio
import json
import sys
from dataclasses import asdict
from time import perf_counter

from app.qwen import LocalQwen
from app.recommendation.advisor import Advisor, LocalAdvisor, Query
from app.recommendation.policy import Context
from tests.goal_cases import CASES
from tests.goal_final import FINAL
from tests.goal_fit_cases import FIT
from tests.goal_holdout import HOLDOUT
from tests.goal_transfer import TRANSFER


class Capture:
    """Keep untrusted replies separate from the checked preview for offline review."""

    def __init__(self) -> None:
        self.service = LocalAdvisor(LocalQwen())
        self.raw: object = None
        self.called = False

    async def infer(self, request: Query, /) -> object:
        self.called = True
        self.raw = await self.service.infer(request)
        return self.raw


async def main() -> None:
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--holdout", action="store_true")
    group.add_argument("--final", action="store_true")
    group.add_argument("--transfer", action="store_true")
    group.add_argument("--fit", action="store_true")
    args = parser.parse_args()
    cases = FINAL if args.final else HOLDOUT if args.holdout else CASES
    if args.transfer:
        cases = TRANSFER
    if args.fit:
        cases = FIT
    for case in cases:
        probe = Capture()
        ctx = Context.parse(case.text)
        start = perf_counter()
        result = await Advisor(probe).suggest(case.text)
        row = {
            "id": case.key,
            "elapsed": round(perf_counter() - start, 3),
            "domain": ctx.domain,
            "outcome": ctx.outcome,
            "level": ctx.level,
            "cap": ctx.cap,
            "flags": sorted(ctx.flags),
            "rule": ctx.intent,
            "called": probe.called,
            "raw": probe.raw,
            "result": asdict(result),
        }
        sys.stdout.write(
            json.dumps(row, ensure_ascii=False, default=lambda item: item.model_dump()) + "\n"
        )
        sys.stdout.flush()


if __name__ == "__main__":
    asyncio.run(main())
