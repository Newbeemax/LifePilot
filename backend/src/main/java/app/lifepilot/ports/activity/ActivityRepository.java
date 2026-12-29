package app.lifepilot.ports.activity;

import app.lifepilot.domain.activity.ActivityTimeline.Interval;
import java.time.*;
import java.util.*;

public interface ActivityRepository {
    record Permissions(boolean foreground, boolean active, boolean idle, boolean paused) {
        public boolean running() {
            return foreground && active && !paused;
        }
    }

    record Total(String app, long ms) {}

    Permissions permissions();

    void save(Permissions value, Instant now);

    void pause();

    Set<String> exclusions();

    void exclude(String app, boolean add);

    void record(Interval interval);

    List<Total> totals(LocalDate day);

    void purge(LocalDate today);

    void clear();
}
