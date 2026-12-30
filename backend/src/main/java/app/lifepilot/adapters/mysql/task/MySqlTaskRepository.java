package app.lifepilot.adapters.mysql.task;

import app.lifepilot.domain.task.Task;
import app.lifepilot.domain.task.TaskTransition;
import app.lifepilot.ports.task.TaskRepository;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** Persists a task together with its lifecycle effects. No independent commits in this adapter. */
@Repository
class MySqlTaskRepository implements TaskRepository {
    private final TaskMapper mapper;

    MySqlTaskRepository(TaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Task> list(Long before, int limit) {
        return mapper.list(before, limit).stream().map(TaskRow::task).toList();
    }

    @Override
    public Optional<Task> byKey(UUID key) {
        return Optional.ofNullable(mapper.byKey(key.toString())).map(TaskRow::task);
    }

    @Override
    public Optional<Task> lock(long id) {
        return Optional.ofNullable(mapper.lock(id)).map(TaskRow::task);
    }

    @Override
    public void insert(UUID key, Task.Fields fields, int suggested, Instant at) {
        requireOne(mapper.insert(
                key.toString(), fields.title(), fields.priority(), utc(fields.dueAt()), suggested, utc(at)));
    }

    @Override
    public void attach(long id, long parent) {
        requireOne(mapper.attach(id, parent));
    }

    @Override
    public Long parent(long id) {
        return mapper.parent(id);
    }

    @Override
    public void edit(long id, Task.Fields fields, int suggested) {
        requireOne(mapper.edit(id, fields.title(), fields.priority(), utc(fields.dueAt()), suggested));
    }

    @Override
    public void transition(TaskTransition change, Instant at) {
        var time = utc(at);
        long id = change.before().id();
        requireOne(mapper.changeState(
                id, change.before().state().value(), change.after().state().value()));
        if (change.startsSession()) requireOne(mapper.startSession(id, time));
        if (change.endsSession()) requireOne(mapper.closeSession(id, time));
        if (change.decision() != null) requireOne(mapper.recordOutcome(id, change.decision(), change.note(), time));
        if (change.withdrawsReminders() || change.startsSession()) mapper.withdraw(id);
    }

    private static LocalDateTime utc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static void requireOne(int count) {
        if (count != 1) throw new IllegalStateException("Unexpected task write count");
    }
}
