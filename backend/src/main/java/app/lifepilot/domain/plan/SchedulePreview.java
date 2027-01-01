package app.lifepilot.domain.plan;

import app.lifepilot.domain.plan.ScheduleRequest.Candidate;
import java.time.Instant;
import java.util.*;

/** Only additions are proposed. The original plan, its revision and the reference clock remain intact. */
public record SchedulePreview(
        PlanningContext context,
        DailyPlan baseline,
        List<Decision> decisions,
        Optional<Capacity> capacity,
        List<TimeSlot> remaining,
        boolean unassignedText) {
    public SchedulePreview {
        decisions = List.copyOf(decisions);
        remaining = List.copyOf(remaining);
    }

    public enum Status {
        SCHEDULED,
        ORDERED,
        CLOSED,
        DEFERRED,
        ALREADY_PLANNED,
        OTHER_DAY,
        REVIEW,
        FIXED_OVERLAP,
        OUTSIDE_AVAILABILITY,
        PREDECESSOR,
        DAY_LIMIT,
        WINDOW_TOO_SHORT,
        DEADLINE,
        FRAGMENTED,
        OVER_CAPACITY
    }

    public enum Action {
        CONFIRM_AVAILABILITY,
        CHECK_TIME,
        CHANGE_TIME,
        REVIEW_PREDECESSOR,
        REDUCE_SCOPE,
        DEFER,
        LEAVE_UNSCHEDULED
    }

    public record Overlap(String otherId, TimeSlot intersection) {}

    public record Decision(
            Candidate candidate, Status status, TimeSlot slot, TimeConstraint.Issue issue, List<Overlap> conflicts) {
        public Decision {
            conflicts = List.copyOf(conflicts);
            if ((status == Status.SCHEDULED) != (slot != null))
                throw new IllegalArgumentException("Invalid allocation");
        }

        public List<Action> actions() {
            return switch (status) {
                case SCHEDULED, CLOSED, DEFERRED, ALREADY_PLANNED -> List.of();
                case ORDERED -> List.of(Action.CONFIRM_AVAILABILITY);
                case REVIEW -> List.of(Action.CHECK_TIME, Action.LEAVE_UNSCHEDULED);
                case FIXED_OVERLAP, OUTSIDE_AVAILABILITY, OTHER_DAY ->
                    List.of(Action.CHANGE_TIME, Action.LEAVE_UNSCHEDULED);
                case PREDECESSOR -> List.of(Action.REVIEW_PREDECESSOR, Action.LEAVE_UNSCHEDULED);
                case DAY_LIMIT -> List.of(Action.DEFER, Action.LEAVE_UNSCHEDULED);
                default -> List.of(Action.DEFER, Action.REDUCE_SCOPE, Action.LEAVE_UNSCHEDULED);
            };
        }
    }

    /** An alternative, never an edit. Only offer it if a shorter adjacent task would actually free enough time. */
    public record ScopeOption(String taskId, int originalMinutes, int proposedMinutes, String waitingId) {}

    public List<ScopeOption> scopeOptions() {
        var options = new ArrayList<ScopeOption>();
        for (var waiting : decisions) {
            if (waiting.status() != Status.OVER_CAPACITY) continue;
            var time = (TimeConstraint.Ready) waiting.candidate().constraint().resolve(context);
            for (var placed : decisions.reversed()) {
                if (placed.slot() == null
                        || placed.candidate().constraint().fixedStart() != null
                        || placed.candidate().parentId() != null
                        || waiting.candidate().parentId() != null) continue;
                var slot = placed.slot();
                Instant until = slot.end();
                for (var gap : remaining) if (gap.start().equals(until)) until = gap.end();
                if (until.isAfter(time.latestFinish()))
                    until = time.latestFinish().truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
                var split = until.minusSeconds(time.duration().minutes() * 60L);
                if (split.isAfter(slot.start())
                        && split.isBefore(slot.end())
                        && !split.isBefore(time.earliestStart())
                        && FreeTime.unique(split, context.zone())
                        && FreeTime.unique(until, context.zone())) {
                    options.add(new ScopeOption(
                            placed.candidate().id(),
                            slot.minutes(),
                            new TimeSlot(slot.start(), split).minutes(),
                            waiting.candidate().id()));
                    break;
                }
            }
        }
        return List.copyOf(options);
    }

    /** Fixed reservations have already been subtracted from usableMinutes. Optional demand cannot cause a deficit. */
    public record Capacity(int usableMinutes, int requiredMinutes, int optionalMinutes, int remainingMinutes) {
        public int shortfallMinutes() {
            return Math.max(0, requiredMinutes - usableMinutes);
        }
    }
}
