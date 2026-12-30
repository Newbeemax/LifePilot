package app.lifepilot.domain.plan;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** A sorted union of disjoint intervals. Subtracting the same occupied minutes twice is harmless. */
final class FreeTime {
    private final List<TimeSlot> slots;

    private FreeTime(List<TimeSlot> slots) {
        this.slots = List.copyOf(slots);
    }

    static FreeTime from(ScheduleRequest request) {
        var context = request.context();
        var day = request.baseline().day();
        var available = request.availability();
        if (!available.confirmed()) return new FreeTime(List.of());
        Instant now = context.reference();
        Instant first = now.truncatedTo(ChronoUnit.MINUTES);
        if (first.isBefore(now)) first = first.plusSeconds(60);
        var ranges = new ArrayList<TimeSlot>();
        for (var window : available.available()) {
            var slot = resolve(window, day, context.zone());
            if (slot.end().isAfter(first)) ranges.add(slot.intersect(first, slot.end()));
        }
        ranges.sort(Comparator.comparing(TimeSlot::start));
        var union = new ArrayList<TimeSlot>();
        for (var slot : ranges) {
            if (union.isEmpty() || union.getLast().end().isBefore(slot.start())) union.add(slot);
            else if (slot.end().isAfter(union.getLast().end())) {
                var previous = union.removeLast();
                union.add(new TimeSlot(previous.start(), slot.end()));
            }
        }
        FreeTime result = new FreeTime(union);
        for (var exclusion : available.blocked()) result = result.minus(resolve(exclusion, day, context.zone()));
        for (var entry : request.baseline().items()) {
            if (entry.start() != null) result = result.minus(new TimeSlot(entry.start(), entry.end()));
        }
        return result;
    }

    private static TimeSlot resolve(TimeConstraint.Window input, LocalDate day, ZoneId zone) {
        if (!input.start().toLocalDate().equals(day)
                || !input.end().toLocalDate().equals(day))
            throw new IllegalArgumentException("Availability must be on the selected date");
        return new TimeSlot(PlanningContext.resolve(input.start(), zone), PlanningContext.resolve(input.end(), zone));
    }

    FreeTime minus(TimeSlot busy) {
        var next = new ArrayList<TimeSlot>();
        for (var slot : slots) {
            var overlap = slot.intersect(busy.start(), busy.end());
            if (overlap == null) next.add(slot);
            else {
                if (slot.start().isBefore(overlap.start())) next.add(new TimeSlot(slot.start(), overlap.start()));
                if (slot.end().isAfter(overlap.end())) next.add(new TimeSlot(overlap.end(), slot.end()));
            }
        }
        return new FreeTime(next);
    }

    List<TimeSlot> slots() {
        return slots;
    }

    int minutes() {
        return slots.stream().mapToInt(TimeSlot::minutes).sum();
    }

    boolean contains(TimeSlot slot) {
        return slots.stream().anyMatch(s -> s.contains(slot));
    }

    FreeTime between(Instant start, Instant end) {
        return new FreeTime(slots.stream()
                .map(s -> s.intersect(start, end))
                .filter(Objects::nonNull)
                .toList());
    }

    /** Derived endpoints must round-trip through DailyPlan's local HH:mm representation even on DST days. */
    TimeSlot firstFit(int minutes, ZoneId zone) {
        for (var gap : slots) {
            var latest = gap.end().minusSeconds(minutes * 60L);
            for (var start = gap.start(); !start.isAfter(latest); start = start.plusSeconds(60)) {
                var end = start.plusSeconds(minutes * 60L);
                if (unique(start, zone) && unique(end, zone)) return new TimeSlot(start, end);
            }
        }
        return null;
    }

    static boolean unique(Instant time, ZoneId zone) {
        return zone.getRules()
                        .getValidOffsets(time.atZone(zone).toLocalDateTime())
                        .size()
                == 1;
    }
}
