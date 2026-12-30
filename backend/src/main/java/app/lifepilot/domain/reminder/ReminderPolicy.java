package app.lifepilot.domain.reminder;

import java.time.*;
import java.util.List;

/** User-set times and requested follow-ups are independent of suggested time slots. */
public final class ReminderPolicy {
    private ReminderPolicy() {}

    public static final Duration WINDOW = Duration.ofMinutes(5);
    public static final Duration SNOOZE = Duration.ofMinutes(10);

    public static boolean reduce(List<String> newestFirst) {
        return newestFirst.stream().limit(5).filter("reject"::equals).count() >= 3;
    }

    public static boolean allowSuggestion(Instant now, Instant last, boolean enabled, List<String> today) {
        return enabled
                && (last == null || !last.plusSeconds(1800).isAfter(now))
                && !(today.size() >= 3 && today.stream().limit(3).allMatch("expired"::equals));
    }
}
