package app.lifepilot.adapters.mysql.task;

import app.lifepilot.domain.task.Task;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** MySQL DATETIME columns hold UTC wall times. Never apply the host timezone. */
record TaskRow(long id, String title, String state, Integer manual, LocalDateTime dueAt, Long parentId) {
    Task task() {
        var fields = new Task.Fields(title, manual, dueAt == null ? null : dueAt.toInstant(ZoneOffset.UTC));
        return new Task(id, fields, Task.State.from(state), parentId);
    }
}
