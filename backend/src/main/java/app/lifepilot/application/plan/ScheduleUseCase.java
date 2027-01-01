package app.lifepilot.application.plan;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.plan.*;
import app.lifepilot.domain.plan.ScheduleRequest.*;
import app.lifepilot.ports.plan.PlanRepository;
import app.lifepilot.ports.task.TaskRepository;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Read an owned plan snapshot only after AI work has finished. This path cannot confirm or append a plan. */
@Service
public class ScheduleUseCase {
    private final PlanRepository plans;
    private final TaskRepository tasks;
    private final WorkspaceRepository workspaces;
    private final Clock clock;
    private final ScheduleEngine engine = new ScheduleEngine(new PriorityStrategy(Duration.ofHours(2)));

    public ScheduleUseCase(PlanRepository plans, TaskRepository tasks, WorkspaceRepository workspaces, Clock clock) {
        this.plans = plans;
        this.tasks = tasks;
        this.workspaces = workspaces;
        this.clock = clock;
    }

    SchedulePreview arrange(ScheduleRequest request) {
        return engine.preview(request);
    }

    /** The caller supplies only the selected tasks in confirmed order. No implicit parent or sibling insertion. */
    public record Selection(long taskId, DurationEstimate duration, boolean optional, boolean deferred) {}

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public SchedulePreview preview(
            TaskUseCase.Actor actor,
            PlanningContext reference,
            LocalDate day,
            Availability availability,
            List<Selection> selected,
            TimeNormalizer.Preview interpreted) {
        var workspace = workspaces.lockOwned(actor.account()).orElseThrow(WorkspaceUseCase.AccessDenied::new);
        var now = clock.instant();
        if (reference.needsRefresh(now, workspace.zone())) throw new PlanUseCase.StalePlan();
        if (selected.size() > 100 || !reference.includes(day)) throw new PlanUseCase.InvalidPlan();
        var plan = plans.current(day);
        var candidates = new ArrayList<Candidate>();
        Set<Long> ids = new HashSet<>();
        for (var selection : selected) {
            if (selection.taskId() <= 0 || !ids.add(selection.taskId())) throw new PlanUseCase.InvalidPlan();
            var task = tasks.lock(selection.taskId()).orElseThrow(TaskUseCase.MissingTask::new);
            Instant due = task.fields().dueAt();
            var time = new TimeConstraint(
                    day,
                    null,
                    null,
                    null,
                    due == null ? null : LocalDateTime.ofInstant(due, workspace.zone()),
                    selection.duration(),
                    false);
            candidates.add(Candidate.existing(task, time, selection.deferred(), selection.optional()));
        }
        for (var item : interpreted.items()) candidates.add(Candidate.interpreted(item));
        // Keep the original relative anchors, but do not offer minutes elapsed during inference.
        return arrange(new ScheduleRequest(
                new PlanningContext(now, workspace.zone()),
                plan,
                availability,
                candidates,
                interpreted.unassignedText()));
    }
}
