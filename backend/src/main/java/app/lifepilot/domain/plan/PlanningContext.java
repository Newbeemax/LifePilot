package app.lifepilot.domain.plan;

import java.time.*;
import java.util.Objects;

/** One reference clock per preview. Calendar offsets and elapsed minutes have different DST semantics. */
public record PlanningContext(Instant reference, ZoneId zone, int horizon) {
    public PlanningContext(Instant reference, ZoneId zone) {
        this(reference, zone, 7);
    }

    public PlanningContext {
        Objects.requireNonNull(reference);
        Objects.requireNonNull(zone);
        if (horizon < 1 || horizon > 28) throw new IllegalArgumentException();
    }

    public LocalDate today() {
        return reference.atZone(zone).toLocalDate();
    }

    public boolean includes(LocalDate day) {
        return !day.isBefore(today()) && day.isBefore(today().plusDays(horizon));
    }

    public ZonedDateTime afterMinutes(int minutes) {
        if (minutes < 0) throw new IllegalArgumentException("Negative delay");
        return reference.plus(Duration.ofMinutes(minutes)).atZone(zone);
    }

    public boolean needsRefresh(Instant now, ZoneId currentZone) {
        return !zone.equals(currentZone)
                || !today().equals(now.atZone(currentZone).toLocalDate());
    }

    /** Neither an offset shift nor a choice between repeated times is implicit. */
    static Instant resolve(LocalDateTime value, ZoneId zone) {
        var offsets = zone.getRules().getValidOffsets(value);
        if (offsets.isEmpty()) throw new InvalidTime(TimeConstraint.Issue.MISSING_LOCAL_TIME);
        if (offsets.size() != 1) throw new InvalidTime(TimeConstraint.Issue.REPEATED_LOCAL_TIME);
        return value.toInstant(offsets.getFirst());
    }

    static final class InvalidTime extends IllegalArgumentException {
        final TimeConstraint.Issue issue;

        InvalidTime(TimeConstraint.Issue issue) {
            this.issue = issue;
        }
    }
}
