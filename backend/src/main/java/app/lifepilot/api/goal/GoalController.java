package app.lifepilot.api.goal;

import app.lifepilot.application.goal.GoalPreviewSession;
import app.lifepilot.application.goal.GoalRecommendationUseCase;
import app.lifepilot.application.task.TaskUseCase;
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
        var actor = TaskUseCase.Actor.require(session == null ? null : session.getAttribute("verifiedAccount"));
        goals.check(actor);
        return state(session, actor).handle(actor, command);
    }

    private synchronized GoalPreviewSession state(HttpSession session, TaskUseCase.Actor actor) {
        if (session.getAttribute("goalPreview") instanceof GoalPreviewSession current) return current;
        var state = goals.open(actor);
        session.setAttribute("goalPreview", state);
        return state;
    }
}
