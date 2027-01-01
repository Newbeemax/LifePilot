package app.lifepilot.api.goal;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.application.goal.GoalPreviewSession;
import app.lifepilot.application.goal.GoalRecommendationUseCase;
import app.lifepilot.diagnostics.Diagnostics;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/** The desktop login owns the preview. Existing step references are checked under the workspace lock. */
@RestController
@Profile("desktop")
public class GoalController {
    private final GoalRecommendationUseCase goals;

    public GoalController(GoalRecommendationUseCase goals) {
        this.goals = goals;
    }

    @PostMapping("/api/v1/goal-previews")
    public Object preview(HttpServletRequest request, @RequestBody GoalPreviewSession.Command command) {
        var session = request.getSession(false);
        Diagnostics.action(command.action());
        var actor = SessionAccess.actor(session);
        goals.check(actor);
        if ("gptPreference".equals(command.action())) return goals.preference(command.model());
        if (command.action() != null
                && java.util.Set.of("gptStatus", "gptLogin", "gptRefresh", "gptDisconnect", "gptAbort")
                        .contains(command.action())) return goals.connection(command.action());
        return SessionAccess.preview(session, "goalPreview", GoalPreviewSession.class, () -> goals.open(actor))
                .handle(actor, command);
    }
}
