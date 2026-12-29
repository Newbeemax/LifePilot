package app.lifepilot.domain.task;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Optional;

/** Immutable snapshot. Only the domain decides which changes are legal for the current state. */
public record Task(long id, Fields fields, State state, Long parentId) {
    public Task(long id, Fields fields, State state) {
        this(id, fields, state, null);
    }

    public boolean editable() {
        return !state.closed();
    }

    /** The note belongs to a result or reopening, never a timer operation. */
    public Optional<TaskTransition> transitionTo(State next, String note) {
        String normalized = note == null || note.isBlank() ? null : note.strip();
        if (!state.allows(next) || (normalized != null && next.decision() == null)) {
            return Optional.empty();
        }
        return Optional.of(new TaskTransition(this, next, normalized));
    }

    public record Fields(String title, Integer priority, Instant dueAt) {
        public Fields {
            title = title.strip();
            if (title.isEmpty() || title.length() > 255 || (priority != null && (priority < 1 || priority > 3))) {
                throw new IllegalArgumentException("Invalid task fields");
            }
        }

        // Recompute on read: a deadline can become urgent without any change to the stored task.
        public int suggested(LocalDate today, ZoneId zone) {
            return dueAt != null && !dueAt.atZone(zone).toLocalDate().isAfter(today) ? 3 : 2;
        }
    }

    public enum State {
        PENDING,
        ACTIVE,
        PAUSED,
        PARTIAL,
        COMPLETED,
        CANCELLED;

        public static State from(String value) {
            return valueOf(value.toUpperCase(Locale.ROOT));
        }

        public String value() {
            return name().toLowerCase(Locale.ROOT);
        }

        public boolean closed() {
            return this == COMPLETED || this == CANCELLED;
        }

        public boolean allows(State next) {
            if (this == next) return false;
            if (closed()) return next == PENDING;
            return switch (next) {
                case PENDING -> false;
                case ACTIVE -> this == PENDING || this == PAUSED || this == PARTIAL;
                case PAUSED -> this == ACTIVE;
                case PARTIAL, COMPLETED, CANCELLED -> true;
            };
        }

        public String decision() {
            return switch (this) {
                case PARTIAL, COMPLETED, CANCELLED -> value();
                case PENDING -> "reopened";
                case ACTIVE, PAUSED -> null;
            };
        }
    }
}
