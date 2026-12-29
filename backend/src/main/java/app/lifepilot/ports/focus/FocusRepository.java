package app.lifepilot.ports.focus;

import java.time.Instant;
import java.util.*;

public interface FocusRepository {
    record Running(long task, long session, String title, Instant start) {}

    Optional<Running> singleRunning();

    Optional<String> state(long task);

    List<String> links(long task);

    void link(long task, String app, boolean add);

    String trigger(long task);

    void watch(long task, String app);

    void forget(String app);

    long linkedMs(long task);

    boolean eligible(long session, Instant now);

    boolean current(long id);
}
