package app.lifepilot.application.plan;

import app.lifepilot.application.plan.AiPlanUseCase.*;
import app.lifepilot.domain.plan.*;
import app.lifepilot.domain.plan.SchedulePreview.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Review projection keeps evidence visible and only exposes a random token for the exact server-side offer. */
public record PlanReview(
        String status,
        String token,
        String goal,
        List<Row> rows,
        int remaining,
        int shortfall,
        boolean unassigned,
        boolean canSave,
        List<Suggestion> suggestions) {
    public record Row(
            String id,
            String title,
            String mode,
            String evidence,
            String day,
            String status,
            String reason,
            String start,
            String end,
            String due,
            int minutes,
            String source,
            boolean optional,
            String conflict,
            int order) {}

    public record Suggestion(String id, int minutes, String waiting) {}

    public static PlanReview state(String status) {
        return new PlanReview(status, "", "", List.of(), -1, -1, false, false, List.of());
    }

    static Offer offer(
            Snapshot snapshot, TimeNormalizer.Preview original, List<Edit> choices, String goal, SchedulePreview plan) {
        var zone = plan.context().zone();
        var time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withZone(zone);
        var rows = new ArrayList<Row>();
        var lines = new ArrayList<Line>();
        var decisions = new LinkedHashMap<String, Decision>();
        Map<String, Integer> order = new HashMap<>();
        boolean valid = true;
        for (var decision : plan.decisions()) {
            var candidate = decision.candidate();
            decisions.put(candidate.id(), decision);
            if (decision.status() != Status.SCHEDULED && decision.status() != Status.ORDERED) {
                valid = false;
                continue;
            }
            var edit = choices.stream()
                    .filter(e -> e.id().equals(candidate.id()))
                    .findFirst()
                    .orElseThrow();
            var timeRule = candidate.constraint();
            var due = timeRule.deadline() == null
                    ? null
                    : timeRule.deadline().atZone(zone).toInstant();
            lines.add(new Line(
                    UUID.randomUUID(),
                    edit.title(),
                    due,
                    decision.slot(),
                    decision.slot() != null && timeRule.fixedStart() == null));
            order.put(edit.id(), lines.size());
        }
        for (var edit : choices) {
            var item = original.items().get(rows.size());
            var decision = decisions.get(edit.id());
            var rule =
                    decision == null ? item.constraint() : decision.candidate().constraint();
            var slot = decision == null ? null : decision.slot();
            var duration = rule.duration();
            if (duration == null && rule.resolve(plan.context()) instanceof TimeConstraint.Ready ready)
                duration = ready.duration();
            String conflict = decision == null
                    ? ""
                    : String.join(
                            ", ",
                            decision.conflicts().stream()
                                    .map(c -> c.otherId() + " "
                                            + time.format(c.intersection().start()) + "–"
                                            + time.format(c.intersection().end()))
                                    .toList());
            rows.add(new Row(
                    edit.id(),
                    edit.title(),
                    edit.mode(),
                    item.original().source(),
                    rule.day().toString(),
                    decision == null ? "SKIPPED" : decision.status().name(),
                    decision == null || decision.issue() == null
                            ? ""
                            : decision.issue().name(),
                    slot == null ? "" : time.format(slot.start()),
                    slot == null ? "" : time.format(slot.end()),
                    rule.deadline() == null ? "" : rule.deadline().toString(),
                    duration == null ? 0 : duration.minutes(),
                    duration == null ? "" : duration.source().name(),
                    item.original().optional(),
                    conflict,
                    order.getOrDefault(edit.id(), 0)));
        }
        var view = new PlanReview(
                "ready",
                UUID.randomUUID().toString(),
                goal,
                List.copyOf(rows),
                plan.capacity().map(Capacity::remainingMinutes).orElse(-1),
                plan.capacity().map(Capacity::shortfallMinutes).orElse(-1),
                plan.unassignedText(),
                valid
                        && !lines.isEmpty()
                        && lines.size() + snapshot.day().items().size() <= 100,
                plan.scopeOptions().stream()
                        .map(o -> new Suggestion(o.taskId(), o.proposedMinutes(), o.waitingId()))
                        .toList());
        return new Offer(snapshot, UUID.randomUUID(), lines, view);
    }
}
