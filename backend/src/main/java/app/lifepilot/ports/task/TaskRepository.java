package app.lifepilot.ports.task;

import app.lifepilot.domain.task.Task;
import app.lifepilot.domain.task.TaskTransition;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage contract for the workspace already locked by the application service. */
public interface TaskRepository {
    List<Task> list(Long before, int limit);

    Optional<Task> byKey(UUID key);

    Optional<Task> lock(long id);

    void insert(UUID key, Task.Fields fields, int suggested, Instant at);

    void attach(long id, long parent);

    Long parent(long id);

    void edit(long id, Task.Fields fields, int suggested);

    void transition(TaskTransition change, Instant at);
}
