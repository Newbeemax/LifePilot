package app.lifepilot.ports.reminder;

import java.time.*;
import java.util.*;

public interface ReminderRepository {
    record Slot(long task, String title, String state, Instant start, Instant end, boolean estimated) {
        public String key() {
            return Long.toString(start.getEpochSecond());
        }
    }

    record Prompt(long id, long task, String kind, Instant due, Instant shown) {
        public boolean matches(Slot s) {
            return task == s.task() && kind.endsWith(":" + s.key());
        }
    }

    boolean muted();

    void mute(boolean value);

    void initiative(boolean enabled);

    List<Slot> slots(Instant from, Instant now);

    List<Prompt> pending();

    boolean sent(Slot slot);

    long add(long task, String kind, Instant due, Instant shown);

    void show(long id, Instant now);

    void finish(long id, String status);

    void respond(long id, String response, Instant now);

    Instant lastSuggested();

    List<String> recentReplies();

    List<String> recentToday(Instant midnight);
}
