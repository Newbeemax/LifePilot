package app.lifepilot.domain.plan;

import java.time.*;
import java.util.Map;

/** Editable preferences for vague periods. Availability is applied later by the scheduler. */
public record DayParts(Map<Part, Bounds> periods) {
    public enum Part {
        DAWN,
        MORNING,
        NOON,
        AFTERNOON,
        EVENING,
        NIGHT
    }

    public record Bounds(LocalTime start, LocalTime end) {
        public Bounds {
            if (!start.isBefore(end)) throw new IllegalArgumentException("Invalid local window");
        }
    }

    public DayParts {
        periods = Map.copyOf(periods);
    }

    public static DayParts defaults() {
        return new DayParts(Map.of(
                Part.DAWN,
                hours(0, 6),
                Part.MORNING,
                hours(6, 12),
                Part.NOON,
                hours(12, 13),
                Part.AFTERNOON,
                hours(12, 18),
                Part.EVENING,
                hours(18, 22),
                Part.NIGHT,
                new Bounds(LocalTime.of(21, 0), LocalTime.of(23, 59))));
    }

    private static Bounds hours(int from, int until) {
        return new Bounds(LocalTime.of(from, 0), LocalTime.of(until, 0));
    }

    TimeConstraint.Window on(LocalDate date, String word) {
        Part part =
                switch (word) {
                    case "凌晨" -> Part.DAWN;
                    case "早上", "上午", "morning", "明早", "今早" -> Part.MORNING;
                    case "中午" -> Part.NOON;
                    case "下午", "afternoon" -> Part.AFTERNOON;
                    case "傍晚", "晚上", "evening", "今晚", "明晚", "tonight" -> Part.EVENING;
                    case "夜里", "night" -> Part.NIGHT;
                    default -> throw new PlanningContext.InvalidTime(TimeConstraint.Issue.AMBIGUOUS_TIME);
                };
        Bounds bounds = periods.get(part);
        if (bounds == null) throw new PlanningContext.InvalidTime(TimeConstraint.Issue.AMBIGUOUS_TIME);
        return new TimeConstraint.Window(date.atTime(bounds.start), date.atTime(bounds.end));
    }
}
