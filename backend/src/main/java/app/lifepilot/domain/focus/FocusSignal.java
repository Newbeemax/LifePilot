package app.lifepilot.domain.focus;

import java.time.*;
import java.util.*;

/** An ordinary app switch is not evidence. Require a linked tool followed by an explicitly selected app. */
public final class FocusSignal {
    private long session;
    private Instant previous;
    private Instant since;
    private boolean armed;

    public void reset() {
        previous = null;
        since = null;
        armed = false;
    }

    public boolean observe(long active, Instant now, boolean linked, boolean watched) {
        if (previous != null && session == active && !now.isAfter(previous)) return false;
        if (session != active || previous == null || previous.plusSeconds(10).isBefore(now)) reset();
        session = active;
        previous = now;
        if (linked) {
            armed = true;
            since = null;
            return false;
        }
        if (!watched) {
            reset();
            return false;
        }
        if (!armed) return false;
        if (since == null) since = now;
        if (since.plusSeconds(300).isAfter(now)) return false;
        reset();
        return true;
    }
}
