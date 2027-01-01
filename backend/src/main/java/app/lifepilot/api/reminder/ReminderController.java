package app.lifepilot.api.reminder;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.application.reminder.ReminderUseCase;
import app.lifepilot.diagnostics.Diagnostics;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class ReminderController {
    private final ReminderUseCase reminders;

    public ReminderController(ReminderUseCase reminders) {
        this.reminders = reminders;
    }

    public record ReminderRequest(
            @NotNull
                    @Pattern(
                            regexp =
                                    "poll|tray_en|tray_zh|mute|unmute|enable|disable|reject|dismiss|later|smaller|edit")
                    String action,
            @Pattern(regexp = "[1-9][0-9]{0,18}") String id) {
        @com.fasterxml.jackson.annotation.JsonIgnore
        @AssertTrue
        public boolean isValidPair() {
            return action != null && (action.matches("reject|dismiss|later|smaller|edit") == (id != null));
        }
    }

    public record ReminderResult(boolean muted, boolean suggestions, ReminderUseCase.ReminderCard card) {}

    @PostMapping("/api/v1/reminders")
    public ReminderResult reminder(
            HttpServletRequest request,
            jakarta.servlet.http.HttpServletResponse response,
            @Valid @RequestBody ReminderRequest command) {
        Diagnostics.action(command.action());
        var actor = SessionAccess.actor(request);
        var result = reminders.handle(actor, command.action(), command.id());
        if (result.delivery() != null) response.setHeader("X-LifePilot-Notice", result.delivery());
        return new ReminderResult(result.muted(), result.suggestions(), result.card());
    }
}
