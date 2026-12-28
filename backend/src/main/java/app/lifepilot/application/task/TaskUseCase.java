package app.lifepilot.application.task;

import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.task.Task;
import app.lifepilot.domain.workspace.VerifiedAccount;
import app.lifepilot.ports.task.TaskRepository;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Serialises operations per workspace. Ownership checks and all writes share the same transaction. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class TaskUseCase {
    private static final int PAGE_SIZE = 50;
    private final WorkspaceRepository workspaces;
    private final TaskRepository tasks;
    private final Clock clock;

    public TaskUseCase(WorkspaceRepository workspaces, TaskRepository tasks, Clock clock) {
        this.workspaces = workspaces;
        this.tasks = tasks;
        this.clock = clock;
    }

    public record Actor(VerifiedAccount account) {
        public static Actor require(Object sessionValue) {
            if (sessionValue instanceof VerifiedAccount account) return new Actor(account);
            throw new SignInRequired();
        }
    }

    public record Result(String id, String title, String state, Integer priority, int suggested, Instant dueAt) {}

    public record Page(List<Result> items, String nextCursor) {}

    public record Creation(Result task, boolean created) {}

    public static final class SignInRequired extends RuntimeException {}

    public static final class MissingTask extends RuntimeException {}

    public static final class Conflict extends RuntimeException {}

    private record Context(ZoneId zone, Instant now) {
        int suggestion(Task.Fields fields) {
            return fields.suggested(LocalDate.ofInstant(now, zone), zone);
        }

        Result result(Task task) {
            var fields = task.fields();
            return new Result(
                    Long.toString(task.id()),
                    fields.title(),
                    task.state().value(),
                    fields.priority(),
                    suggestion(fields),
                    fields.dueAt());
        }
    }

    // All reads and writes recheck the active schema. Never open or bind a profile from a task request.
    private Context authorize(Actor actor) {
        var workspace = workspaces.lockOwned(actor.account()).orElseThrow(WorkspaceUseCase.AccessDenied::new);
        return new Context(workspace.zone(), clock.instant().truncatedTo(ChronoUnit.MILLIS));
    }

    /** Fetch one extra row to detect the next page without counting the table. */
    public Page list(Actor actor, Long before) {
        var context = authorize(actor);
        var rows = tasks.list(before, PAGE_SIZE + 1);
        var items = rows.stream().limit(PAGE_SIZE).map(context::result).toList();
        return new Page(items, rows.size() > PAGE_SIZE ? items.getLast().id() : null);
    }

    /** A retried draft cannot replace the current fields of a previously saved task. */
    public Creation create(Actor actor, UUID key, String title, Integer priority, Instant dueAt) {
        var context = authorize(actor);
        var fields = new Task.Fields(title, priority, dueAt);
        var existing = tasks.byKey(key);
        if (existing.isPresent()) {
            // V001 has no original payload snapshot. An incompatible later edit must never be overwritten on retry.
            if (!existing.get().fields().equals(fields)) throw new Conflict();
            return new Creation(context.result(existing.get()), false);
        }
        tasks.insert(key, fields, context.suggestion(fields), context.now());
        return new Creation(context.result(tasks.byKey(key).orElseThrow()), true);
    }

    private Task lock(long id, String expectedState) {
        var task = tasks.lock(id).orElseThrow(MissingTask::new);
        if (!task.state().value().equals(expectedState)) throw new Conflict();
        return task;
    }

    /** Preserve execution history when editing metadata. */
    public Result edit(Actor actor, long id, String expectedState, String title, Integer priority, Instant dueAt) {
        var context = authorize(actor);
        var task = lock(id, expectedState);
        if (!task.editable()) throw new Conflict();
        var fields = new Task.Fields(title, priority, dueAt);
        if (!task.fields().equals(fields)) tasks.edit(id, fields, context.suggestion(fields));
        return context.result(new Task(id, fields, task.state()));
    }

    /** A stale request must not start a new timer or record a second outcome. */
    public Result transition(Actor actor, long id, String expectedState, String state, String note) {
        var context = authorize(actor);
        var task = lock(id, expectedState);
        var transition = task.transitionTo(Task.State.from(state), note).orElseThrow(Conflict::new);
        tasks.transition(transition, context.now());
        return context.result(transition.after());
    }
}
