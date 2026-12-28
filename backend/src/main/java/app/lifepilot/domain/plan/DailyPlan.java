package app.lifepilot.domain.plan;

import java.time.*;
import java.util.*;

/** An ordered day in workspace time. Untimed entries never consume a time slot. */
public record DailyPlan(LocalDate day, long revision, List<Entry> items) {
    public DailyPlan {
        items = List.copyOf(items);
        if (day.getYear() < 1001 || day.getYear() > 9998 || revision < 0 || items.size() > 100)
            throw new IllegalArgumentException();
        var occupied = new TreeMap<Instant, Instant>();
        for (var item : items) {
            if (item.start() == null) continue;
            var previous = occupied.lowerEntry(item.end());
            if (previous != null && previous.getValue().isAfter(item.start())) throw new IllegalArgumentException();
            occupied.put(item.start(), item.end());
        }
    }

    public record Entry(long taskId, Instant start, Instant end, boolean estimated) {
        public Entry {
            if (taskId <= 0
                    || (start == null) != (end == null)
                    || (start == null && estimated)
                    || (start != null && !end.isAfter(start))) throw new IllegalArgumentException();
        }
        /** Reject skipped or ambiguous wall times instead of silently moving a user's appointment. */
        public static Entry at(long id, LocalDate day, String start, String end, boolean estimated, ZoneId zone) {
            return new Entry(id, resolve(day, start, zone), resolve(day, end, zone), estimated);
        }

        private static Instant resolve(LocalDate day, String time, ZoneId zone) {
            if (time == null) return null;
            if (!time.matches("[0-2][0-9]:[0-5][0-9]")) throw new IllegalArgumentException();
            var local = day.atTime(LocalTime.parse(time));
            var offsets = zone.getRules().getValidOffsets(local);
            if (offsets.size() != 1) throw new IllegalArgumentException();
            return local.toInstant(offsets.getFirst());
        }
    }
}
