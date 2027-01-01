package app.lifepilot.domain.plan;

import java.time.*;
import java.util.Objects;

/**
 * Composable local constraints for one preview item. A deadline limits completion, never start time.
 * No title, model prompt, database identity or scheduled task is stored in this value.
 */
public record TimeConstraint(
        LocalDate day,
        LocalDateTime fixedStart,
        LocalDateTime fixedEnd,
        Window window,
        LocalDateTime deadline,
        DurationEstimate duration,
        boolean tentative) {
    public TimeConstraint {
        Objects.requireNonNull(day);
    }

    public record Window(LocalDateTime start, LocalDateTime end) {
        public Window {
            Objects.requireNonNull(start);
            Objects.requireNonNull(end);
        }
    }

    public enum Issue {
        UNVERIFIED_EVIDENCE,
        AMBIGUOUS_TIME,
        AMBIGUOUS_DEADLINE,
        INVALID_DATE,
        INVALID_TIME,
        INVALID_DURATION,
        TENTATIVE,
        OUTSIDE_HORIZON,
        DIFFERENT_DAY,
        OVERNIGHT,
        MISSING_START,
        MISSING_DURATION,
        MISSING_LOCAL_TIME,
        REPEATED_LOCAL_TIME,
        INVALID_INTERVAL,
        DURATION_MISMATCH,
        OUTSIDE_WINDOW,
        DEADLINE_CONFLICT,
        PAST_START,
        INSUFFICIENT_TIME,
        SUBMINUTE_TIME
    }

    public sealed interface Resolution permits Ready, NeedsReview {}

    /** A blocked item retains the original constraints and cannot supply a reservable interval. */
    public record NeedsReview(TimeConstraint input, Issue reason) implements Resolution {}

    /** Bounds are inclusive for the start and exclusive for occupied time. No capacity has been claimed. */
    public record Ready(
            LocalDate day,
            Instant earliestStart,
            Instant latestFinish,
            Instant deadline,
            DurationEstimate duration,
            boolean fixed)
            implements Resolution {}

    private NeedsReview review(Issue problem) {
        return new NeedsReview(this, problem);
    }

    public Resolution resolve(PlanningContext context) {
        if (tentative) return review(Issue.TENTATIVE);
        if (!context.includes(day) || (deadline != null && !context.includes(deadline.toLocalDate()))) {
            return review(Issue.OUTSIDE_HORIZON);
        }
        if (fixedStart == null && fixedEnd != null) return review(Issue.MISSING_START);
        if ((fixedStart != null && !day.equals(fixedStart.toLocalDate()))
                || (window != null && !day.equals(window.start().toLocalDate()))) return review(Issue.DIFFERENT_DAY);
        if ((fixedEnd != null && !day.equals(fixedEnd.toLocalDate()))
                || (window != null && !day.equals(window.end().toLocalDate()))) return review(Issue.OVERNIGHT);
        try {
            return bounds(context);
        } catch (PlanningContext.InvalidTime error) {
            return review(error.issue);
        }
    }

    private Resolution bounds(PlanningContext context) {
        ZoneId zone = context.zone();
        Instant due = deadline == null ? null : PlanningContext.resolve(deadline, zone);
        Instant from = window == null ? day.atStartOfDay(zone).toInstant() : atMinute(window.start(), zone);
        // The current daily plan contract cannot represent next-day midnight as an end time.
        Instant until = window == null ? atMinute(day.atTime(23, 59), zone) : atMinute(window.end(), zone);
        if (!from.isBefore(until)) return review(Issue.INVALID_INTERVAL);
        if (due != null && due.isBefore(until)) until = due;

        if (fixedStart != null) {
            Instant start = atMinute(fixedStart, zone);
            if (start.isBefore(context.reference())) return review(Issue.PAST_START);
            // An estimate cannot silently turn a start-only appointment into a fixed booking.
            if (fixedEnd == null && (duration == null || duration.estimated())) return review(Issue.MISSING_DURATION);
            Instant end = fixedEnd == null ? start.plusSeconds(duration.minutes() * 60L) : atMinute(fixedEnd, zone);
            if (!day.equals(end.atZone(zone).toLocalDate())) return review(Issue.OVERNIGHT);
            // A derived end must round-trip through the same unambiguous wall-clock contract.
            if (fixedEnd == null) atMinute(end.atZone(zone).toLocalDateTime(), zone);
            long minutes = Duration.between(start, end).toMinutes();
            if (minutes < 1 || minutes > 1439) return review(Issue.INVALID_INTERVAL);
            if (duration != null && !duration.estimated() && duration.minutes() != minutes)
                return review(Issue.DURATION_MISMATCH);
            if (due != null && end.isAfter(due)) return review(Issue.DEADLINE_CONFLICT);
            if (start.isBefore(from) || end.isAfter(until)) return review(Issue.OUTSIDE_WINDOW);
            return new Ready(day, start, end, due, DurationEstimate.choose((int) minutes, null), true);
        }

        // Flexible tasks may only start at the next available whole minute.
        Instant now = context.reference();
        Instant minute = now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        if (minute.isBefore(now)) minute = minute.plusSeconds(60);
        if (minute.isAfter(from)) from = minute;
        if (due != null && !due.isAfter(from)) return review(Issue.DEADLINE_CONFLICT);
        var length = duration == null ? DurationEstimate.choose(null, null) : duration;
        if (from.plusSeconds(length.minutes() * 60L).isAfter(until)) return review(Issue.INSUFFICIENT_TIME);
        return new Ready(day, from, until, due, length, false);
    }

    private static Instant atMinute(LocalDateTime time, ZoneId zone) {
        if (time.getSecond() != 0 || time.getNano() != 0) throw new PlanningContext.InvalidTime(Issue.SUBMINUTE_TIME);
        return PlanningContext.resolve(time, zone);
    }
}
