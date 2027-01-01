package app.lifepilot.domain.plan;

import java.time.*;
import java.time.temporal.ChronoUnit;

/** Half-open instants. Touching boundaries share no occupied minutes. */
public record TimeSlot(Instant start, Instant end) {
    public TimeSlot {
        if (!end.isAfter(start)
                || !start.equals(start.truncatedTo(ChronoUnit.MINUTES))
                || !end.equals(end.truncatedTo(ChronoUnit.MINUTES)))
            throw new IllegalArgumentException("Invalid minute slot");
    }

    public int minutes() {
        return Math.toIntExact(Duration.between(start, end).toMinutes());
    }

    boolean contains(TimeSlot slot) {
        return !slot.start.isBefore(start) && !slot.end.isAfter(end);
    }

    TimeSlot intersect(Instant from, Instant until) {
        var a = start.isAfter(from) ? start : from;
        var b = end.isBefore(until) ? end : until;
        return a.isBefore(b) ? new TimeSlot(a, b) : null;
    }
}
