package app.lifepilot.ports.activity;

import java.util.Optional;

/** The caller checks permission before sampling. Unknown or idle periods are gaps. */
public interface Foreground {
    Optional<String> read(boolean detectIdle);
}
