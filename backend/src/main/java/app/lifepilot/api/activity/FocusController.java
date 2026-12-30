package app.lifepilot.api.activity;

import app.lifepilot.application.activity.FocusUseCase;
import app.lifepilot.application.task.TaskUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/** Configuration and acknowledgement only. No client-provided observations or task transitions. */
@RestController
@Profile("desktop")
public class FocusController {
    private final FocusUseCase focus;

    public FocusController(FocusUseCase focus) {
        this.focus = focus;
    }

    public record Request(
            @NotNull @Pattern(regexp = "get|link|unlink|watch|off|poll|correct|dismiss") String action,
            @Pattern(regexp = "[1-9][0-9]{0,18}") String id,
            @Size(max = 255) String app) {
        @com.fasterxml.jackson.annotation.JsonIgnore
        @AssertTrue
        public boolean isValidPair() {
            return action != null
                    && action.equals("poll") == (id == null)
                    && action.matches("link|unlink|watch") == (app != null);
        }
    }

    @PostMapping("/api/v1/focus")
    public FocusUseCase.View focus(HttpServletRequest http, @Valid @RequestBody Request cmd) {
        var session = http.getSession(false);
        var actor = TaskUseCase.Actor.require(session == null ? null : session.getAttribute("verifiedAccount"));
        return focus.handle(actor, cmd.action(), cmd.id(), cmd.app());
    }
}
