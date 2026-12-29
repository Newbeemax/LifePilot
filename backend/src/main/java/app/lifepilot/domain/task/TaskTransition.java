package app.lifepilot.domain.task;

/** Couples the state change with its timer, outcome and reminder effects in one transaction. */
public final class TaskTransition {
    private final Task before;
    private final Task after;
    private final String note;

    TaskTransition(Task before, Task.State next, String note) {
        this.before = before;
        this.after = new Task(before.id(), before.fields(), next, before.parentId());
        this.note = note;
    }

    public Task before() {
        return before;
    }

    public Task after() {
        return after;
    }

    public String note() {
        return note;
    }

    public String decision() {
        return after.state().decision();
    }

    public boolean startsSession() {
        return after.state() == Task.State.ACTIVE;
    }

    public boolean endsSession() {
        return before.state() == Task.State.ACTIVE;
    }

    public boolean withdrawsReminders() {
        return after.state().closed();
    }
}
