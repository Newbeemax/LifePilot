package app.lifepilot.domain.plan;

import app.lifepilot.domain.task.Task;
import java.util.*;

/** Immutable single-day snapshot. Input order is the confirmed step order within each parent. */
public record ScheduleRequest(
        PlanningContext context,
        DailyPlan baseline,
        Availability availability,
        List<Candidate> candidates,
        boolean unassignedText) {
    public ScheduleRequest {
        Objects.requireNonNull(context);
        Objects.requireNonNull(availability);
        if (!context.includes(baseline.day())) throw new IllegalArgumentException("Day outside planning horizon");
        candidates = List.copyOf(candidates);
        Set<String> ids = new HashSet<>();
        for (var item : candidates) {
            if (!ids.add(item.id())) throw new IllegalArgumentException("Duplicate planning candidate");
        }
    }

    /** An empty confirmed day has zero capacity. Unknown availability permits only an ordered list. */
    public record Availability(
            boolean confirmed, List<TimeConstraint.Window> available, List<TimeConstraint.Window> blocked) {
        public Availability {
            available = List.copyOf(available);
            blocked = List.copyOf(blocked);
        }

        public static Availability unknown() {
            return new Availability(false, List.of(), List.of());
        }
    }

    /** Persistent tasks use task:<id>. AI candidates keep their temporary ID and their review status. */
    public record Candidate(
            String id,
            Long taskId,
            Long parentId,
            Task.State state,
            boolean deferred,
            Integer priority,
            boolean optional,
            TimeConstraint constraint,
            TimeConstraint.Issue review) {
        public Candidate {
            Objects.requireNonNull(state);
            Objects.requireNonNull(constraint);
            if (id == null
                    || id.isBlank()
                    || (priority != null && (priority < 1 || priority > 3))
                    || (taskId == null ? id.startsWith("task:") : taskId <= 0 || !id.equals(key(taskId))))
                throw new IllegalArgumentException("Invalid planning candidate");
        }

        static String key(long id) {
            return "task:" + id;
        }

        public static Candidate existing(Task task, TimeConstraint constraint, boolean deferred, boolean optional) {
            return new Candidate(
                    key(task.id()),
                    task.id(),
                    task.parentId(),
                    task.state(),
                    deferred,
                    task.fields().priority(),
                    optional,
                    constraint,
                    null);
        }

        public static Candidate interpreted(TimeNormalizer.Item item) {
            var problem = item.resolution() instanceof TimeConstraint.NeedsReview review ? review.reason() : null;
            return new Candidate(
                    item.original().id(),
                    null,
                    null,
                    Task.State.PENDING,
                    false,
                    null,
                    item.original().optional(),
                    item.constraint(),
                    problem);
        }
    }
}
