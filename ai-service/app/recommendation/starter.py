"""A bilingual suggestion with an optional worked example."""

from dataclasses import dataclass

from app.recommendation.templates import Pair, Trial


@dataclass(frozen=True)
class Starter:
    title: Pair
    benefit: Pair
    focus: Pair
    # Optional worked exercise for paths that have a known, checkable example.
    exercise: tuple[Pair, Pair, Pair] | None = None

    def exercise_trial(self, i: int, minutes: int) -> Trial:
        if not self.exercise:
            raise ValueError("No exercise for this path")
        action, check, next_step = self.exercise
        return Trial(action[i], check[i], minutes, (self.title[i], next_step[i]))
