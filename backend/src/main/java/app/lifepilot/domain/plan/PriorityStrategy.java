package app.lifepilot.domain.plan;

import java.time.*;
import java.util.*;

/** A replaceable urgency threshold. Only dependency-ready items enter this comparison. */
public record PriorityStrategy(Duration urgency) {
    public PriorityStrategy {
        if (urgency.isNegative()) throw new IllegalArgumentException("Negative urgency");
    }

    Comparator<ScheduleEngine.Work> order(Instant firstAvailable) {
        Instant cutoff = firstAvailable.plus(urgency);
        return Comparator.comparingInt((ScheduleEngine.Work w) -> rank(w, cutoff))
                .thenComparing(w -> w.time().deadline(), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(
                        Comparator.comparingInt(PriorityStrategy::priority).reversed())
                .thenComparingInt(ScheduleEngine.Work::sequence);
    }

    private static int priority(ScheduleEngine.Work w) {
        return Objects.requireNonNullElse(w.candidate().priority(), 2);
    }

    private static int rank(ScheduleEngine.Work work, Instant cutoff) {
        if (work.time().fixed()) return 0;
        if (work.candidate().optional()) return 5;
        if (work.time().deadline() != null && !work.time().deadline().isAfter(cutoff)) return 1;
        if (priority(work) == 3) return 2;
        if (work.candidate().constraint().window() != null) return 3;
        return 4;
    }
}
