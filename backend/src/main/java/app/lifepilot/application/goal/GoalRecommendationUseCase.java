package app.lifepilot.application.goal;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.ports.goal.GoalCloud;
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
    private final GoalCloud cloud;
    private final GoalCommitService store;
    private final Clock clock;

    public GoalRecommendationUseCase(
            TaskUseCase tasks, GoalGateway gateway, GoalCommitService store, Clock clock, GoalCloud cloud) {
        this.cloud = cloud;
        this.tasks = tasks;
        this.gateway = gateway;
        this.store = store;
        this.clock = clock;
    }

    public void check(TaskUseCase.Actor actor) {
        tasks.checkAccess(actor);
    }

    public Object preference(String value) {
        return java.util.Map.of("status", "preference", "value", cloud.preference(value));
    }

    public Object connection(String action) {
        return cloud.manage(action);
    }

    public GoalPreviewSession open(TaskUseCase.Actor actor) {
        return new GoalPreviewSession(actor, store, gateway, clock, cloud);
    }
}
