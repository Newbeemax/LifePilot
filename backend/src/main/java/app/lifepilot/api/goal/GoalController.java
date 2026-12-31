package app.lifepilot.api.goal;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.application.goal.GoalPreviewSession;
import app.lifepilot.application.goal.GoalRecommendationUseCase;
import app.lifepilot.diagnostics.Diagnostics;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/** The desktop login owns the preview. The client cannot supply account or task IDs. */
@RestController
@Profile("desktop")
public class GoalController {
    private final GoalRecommendationUseCase goals;

    public GoalController(GoalRecommendationUseCase goals) {
        this.goals = goals;
    }

    @PostMapping("/api/v1/goal-previews")
    public GoalPreviewSession.View preview(
            HttpServletRequest request, @RequestBody GoalPreviewSession.Command command) {
        var session = request.getSession(false);
        Diagnostics.action(command.action());
        var actor = SessionAccess.actor(session);
        goals.check(actor);
        return SessionAccess.preview(session, "goalPreview", GoalPreviewSession.class, () -> goals.open(actor))
                .handle(actor, command);
    }
}
