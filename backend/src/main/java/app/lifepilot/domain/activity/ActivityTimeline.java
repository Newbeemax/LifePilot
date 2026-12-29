package app.lifepilot.domain.activity;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** Only neighbouring observations of the same executable are evidence of an interval. */
public final class ActivityTimeline {
    public record Interval(LocalDate day, String app, Instant start, Instant end) {}

    private Instant previous;
    private String name;

    public static Optional<String> executable(String value) {
        if (value == null) return Optional.empty();
        String app = value.strip().toLowerCase(Locale.ROOT);
        if (!app.endsWith(".exe")
                || app.length() <= 4
                || app.getBytes(StandardCharsets.UTF_8).length > 255
                || app.matches("(?s).*[\\\\/:*?\"<>|\\p{C}].*")) return Optional.empty();
        return Optional.of(app);
    }

    public void reset() {
        previous = null;
        name = null;
    }

    public List<Interval> observe(Instant now, ZoneId zone, Optional<String> sample, Set<String> excluded) {
        var current = sample.flatMap(ActivityTimeline::executable).filter(s -> !excluded.contains(s));
        if (current.isEmpty()) {
            reset();
            return List.of();
        }
        if (previous != null && !now.isAfter(previous)) return List.of();
        var start = previous;
        boolean continuous = current.get().equals(name) && !now.isAfter(previous.plusSeconds(10));
        previous = now;
        name = current.get();
        return continuous ? split(name, start, now, zone) : List.of();
    }

    /** Local midnight follows the profile time zone, including daylight saving changes. */
    public static List<Interval> split(String app, Instant start, Instant end, ZoneId zone) {
        List<Interval> parts = new ArrayList<>();
        while (start.isBefore(end)) {
            LocalDate day = start.atZone(zone).toLocalDate();
            Instant next = day.plusDays(1).atStartOfDay(zone).toInstant();
            Instant stop = next.isBefore(end) ? next : end;
            parts.add(new Interval(day, app, start, stop));
            start = stop;
        }
        return parts;
    }
}
