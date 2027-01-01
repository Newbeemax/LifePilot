package app.lifepilot.api.activity;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.application.activity.ActivityUseCase;
import app.lifepilot.diagnostics.Diagnostics;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/** The desktop can request a sample, never supply its app, duration or timestamp. */
@RestController
@Profile("desktop")
public class ActivityController {
    private final ActivityUseCase activity;

    public ActivityController(ActivityUseCase activity) {
        this.activity = activity;
    }

    public record Request(
            @NotNull @Pattern(regexp = "view|start|pause|revoke|exclude|include|clear|tick|tick_zh") String action,
            @Size(max = 255) String app,
            LocalDate day,
            Boolean foreground,
            Boolean active,
            Boolean idle) {
        @com.fasterxml.jackson.annotation.JsonIgnore
        @AssertTrue
        public boolean isValidOptions() {
            if (action == null || (action.matches("exclude|include") != (app != null))) return false;
            if (action.equals("start"))
                return Boolean.TRUE.equals(foreground) && Boolean.TRUE.equals(active) && idle != null;
            return foreground == null && active == null && idle == null && (day == null || action.equals("view"));
        }
    }

    @PostMapping("/api/v1/activity")
    public ActivityUseCase.View handle(
            HttpServletRequest request,
            jakarta.servlet.http.HttpServletResponse response,
            @Valid @RequestBody Request body) {
        var session = request.getSession(false);
        Diagnostics.action(body.action());
        var actor = SessionAccess.actor(session);
        // The cookie ID may rotate on every request. The login lifetime stays fixed.
        var sample = activity.snapshot(
                actor,
                session.getCreationTime(),
                new ActivityUseCase.Command(body.action(), body.app(), body.day(), body.idle()));
        if (sample.prompt() != null) response.setHeader("X-LifePilot-Notice", "focus:" + sample.prompt());
        return sample.view();
    }
}
