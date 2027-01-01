package app.lifepilot.api.plan;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.application.plan.*;
import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.diagnostics.Diagnostics;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/** A desktop-only session holds the original interpretation and the single currently reviewable offer. */
@RestController
@Profile("desktop")
public class AiPlanController {
    private static final String KEY = "aiPlanPreview";
    private final AiPlanUseCase plans;
    private final InterpretTimeUseCase interpreter;
    private final TaskUseCase tasks;

    public AiPlanController(AiPlanUseCase plans, InterpretTimeUseCase interpreter, TaskUseCase tasks) {
        this.plans = plans;
        this.interpreter = interpreter;
        this.tasks = tasks;
    }

    @PostMapping("/api/v1/plan-previews")
    public PlanReview preview(HttpServletRequest http, @RequestBody AiPlanSession.Command cmd) {
        var session = http.getSession(false);
        Diagnostics.action(cmd.action());
        var actor = SessionAccess.actor(session);
        tasks.checkAccess(actor);
        return SessionAccess.preview(
                        session, KEY, AiPlanSession.class, () -> new AiPlanSession(plans, interpreter, actor))
                .handle(actor, cmd);
    }
}
