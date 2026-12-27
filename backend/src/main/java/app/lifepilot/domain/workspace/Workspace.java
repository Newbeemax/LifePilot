package app.lifepilot.domain.workspace;

import java.time.ZoneId;

public record Workspace(ZoneId zone, boolean sensingPaused, boolean dailyPromptEnabled) {
    public Workspace {
        if (zone == null
                || !ZoneId.getAvailableZoneIds().contains(zone.getId())
                || zone.getId().length() > 64) {
            throw new IllegalArgumentException("A named time zone is required");
        }
    }
}
