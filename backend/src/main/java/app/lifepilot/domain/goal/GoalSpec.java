package app.lifepilot.domain.goal;

import java.util.*;

/** Only the title and selected, checkable action titles cross the persistence boundary. */
public final class GoalSpec {
    private GoalSpec() {}

    public record Choice(String name, String why, String trial, String evidence, int minutes, String next) {}

    public record Advice(String intent, String source, List<Choice> choices) {}

    public record Step(String title, String evidence, int minutes) {
        public String label() {
            return evidence.isEmpty() ? title : title + " · " + evidence;
        }
    }

    public record Route(List<String> stages, List<Step> steps) {}

    public record Hours(String day, String start, String end) {}

    public record Slot(int index, String day, String start, String end) {}

    public record Draft(String mode, String title, String stage, List<Step> steps, List<Hours> hours) {}

    public record Saved(String goalId, String stageId, List<String> ids) {}

    public record Summary(String id, String title, String stageId, String stage, int actions) {}

    public static String text(String input, int limit) {
        if (input == null
                || input.isBlank()
                || input.length() > limit
                || input.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
        return input.strip();
    }

    public static final class RecommendationValidator {
        private RecommendationValidator() {}

        private static void safe(String value) {
            if (text(value, 255)
                    .matches("(?is).*(?:https?://|www\\.|\\x60\\x60\\x60|<script|pip install|npm install).*"))
                throw new IllegalArgumentException();
        }

        public static Advice checked(Advice advice) {
            var names = new HashSet<String>();
            int count =
                    switch (advice.intent()) {
                        case "explore" -> 2;
                        case "goal" -> 1;
                        case "event", "task", "review" -> 0;
                        default -> throw new IllegalArgumentException();
                    };
            if (advice.choices().size() != count
                    || !Set.of("model", "template", "rule", "gpt", "gpt_week").contains(advice.source()))
                throw new IllegalArgumentException();
            for (var c : advice.choices()) {
                safe(c.name());
                safe(c.why());
                safe(c.trial());
                safe(c.evidence());
                safe(c.next());
                if (!names.add(c.name().strip().toLowerCase(Locale.ROOT)) || c.minutes() < 1 || c.minutes() > 30)
                    throw new IllegalArgumentException();
            }
            return new Advice(advice.intent(), advice.source(), List.copyOf(advice.choices()));
        }

        public static Route checked(Route route, Choice selected) {
            if (route.steps().size() > 8) throw new IllegalArgumentException();
            return checked(route, selected, selected.minutes());
        }
        // A trial time limits local starter exercises, not the length of a full cloud study session.
        public static Route checkedPlan(Route route, Choice selected, int days) {
            if (days > 0
                    ? route.steps().size() != days
                    : route.steps().size() < 2 || route.steps().size() > 8) throw new IllegalArgumentException();
            return checked(route, selected, 1439);
        }

        private static Route checked(Route route, Choice selected, int maxMinutes) {
            if (route.stages().size() < 2
                    || route.stages().size() > 4
                    || !route.stages().getFirst().equals(selected.name())) throw new IllegalArgumentException();
            var seen = new HashSet<String>();
            for (var stage : route.stages()) {
                safe(stage);
                if (!seen.add(stage.strip().toLowerCase(Locale.ROOT))) throw new IllegalArgumentException();
            }
            if (route.steps().isEmpty() || route.steps().size() > 14) throw new IllegalArgumentException();
            seen.clear();
            for (var step : route.steps()) {
                safe(step.title());
                safe(step.evidence());
                if (!seen.add(step.title().strip().toLowerCase(Locale.ROOT))
                        || step.minutes() < 1
                        || step.minutes() > maxMinutes
                        || step.label().length() > 255) throw new IllegalArgumentException();
            }
            return new Route(List.copyOf(route.stages()), List.copyOf(route.steps()));
        }

        public static Draft checked(Draft draft) {
            var mode = draft.mode();
            if (!Set.of("goal", "actions", "trial").contains(mode)
                    || draft.steps().size() > 14
                    || draft.hours().size() > 28
                    || mode.equals("goal") != draft.steps().isEmpty()
                    || (mode.equals("trial") && draft.steps().size() != 1)
                    || (mode.equals("goal") && !draft.hours().isEmpty())) throw new IllegalArgumentException();
            var steps = new ArrayList<Step>();
            var names = new HashSet<String>();
            for (var s : draft.steps()) {
                var step = new Step(
                        text(s.title(), 255), s.evidence().isBlank() ? "" : text(s.evidence(), 255), s.minutes());
                if (step.minutes() < 1
                        || step.minutes() > 1439
                        || step.label().length() > 255
                        || !names.add(step.title().toLowerCase(Locale.ROOT))) throw new IllegalArgumentException();
                steps.add(step);
            }
            return new Draft(
                    mode,
                    mode.equals("trial") ? "" : text(draft.title(), 255),
                    mode.equals("actions") ? text(draft.stage(), 255) : "",
                    List.copyOf(steps),
                    List.copyOf(draft.hours()));
        }
    }
}
