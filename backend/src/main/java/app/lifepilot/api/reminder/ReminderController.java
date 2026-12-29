package app.lifepilot.api.reminder;

import app.lifepilot.application.reminder.ReminderUseCase;
import app.lifepilot.application.task.TaskUseCase;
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

    @PostMapping("/api/v1/reminders")
    public ReminderUseCase.ReminderResult reminder(
            HttpServletRequest request, @Valid @RequestBody ReminderRequest command) {
        var session = request.getSession(false);
        var actor = TaskUseCase.Actor.require(session == null ? null : session.getAttribute("verifiedAccount"));
        return reminders.handle(actor, command.action(), command.id());
    }
}
