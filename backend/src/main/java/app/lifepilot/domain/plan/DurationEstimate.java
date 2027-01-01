package app.lifepilot.domain.plan;

import java.util.Objects;

/** Preserve the source of a duration through preview edits. A default is never a user commitment. */
public record DurationEstimate(int minutes, Source source) {
    public enum Source {
        USER,
        MODEL,
        DEFAULT
    }

    public DurationEstimate {
        Objects.requireNonNull(source);
        if (minutes < 1 || minutes > 1439) throw new IllegalArgumentException("Duration outside a single day");
    }

    public static DurationEstimate choose(Integer userMinutes, Integer modelMinutes) {
        if (userMinutes != null) return new DurationEstimate(userMinutes, Source.USER);
        if (modelMinutes != null) return new DurationEstimate(modelMinutes, Source.MODEL);
        return new DurationEstimate(30, Source.DEFAULT);
    }

    public boolean estimated() {
        return source != Source.USER;
    }
}
