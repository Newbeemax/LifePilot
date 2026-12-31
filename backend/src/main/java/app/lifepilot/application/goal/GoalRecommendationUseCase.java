package app.lifepilot.application.goal;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.ports.goal.GoalGateway;
import java.time.Clock;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Keep login verification in a short transaction before starting asynchronous inference. */
@Service
@Profile("desktop")
public class GoalRecommendationUseCase {
    private final TaskUseCase tasks;
    private final GoalGateway gateway;
    private final GoalCommitService store;
    private final Clock clock;

    public GoalRecommendationUseCase(TaskUseCase tasks, GoalGateway gateway, GoalCommitService store, Clock clock) {
        this.tasks = tasks;
        this.gateway = gateway;
        this.store = store;
        this.clock = clock;
    }

    public void check(TaskUseCase.Actor actor) {
        tasks.checkAccess(actor);
    }

    public GoalPreviewSession open(TaskUseCase.Actor actor) {
        return new GoalPreviewSession(actor, store, gateway, clock);
    }
}
