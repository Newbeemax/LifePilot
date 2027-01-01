package app.lifepilot.application.plan;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.task.TaskUseCase.Actor;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.plan.*;
import app.lifepilot.domain.plan.SchedulePreview.*;
import app.lifepilot.domain.plan.ScheduleRequest.*;
import app.lifepilot.ports.plan.PlanRepository;
import app.lifepilot.ports.task.TaskRepository;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Short workspace transactions only. Inference happens between begin and review. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class AiPlanUseCase {
    private final WorkspaceRepository workspaces;
    private final PlanRepository plans;
    private final TaskRepository tasks;
    private final TaskUseCase create;
    private final ScheduleUseCase scheduling;
    private final Clock clock;

    public AiPlanUseCase(
            WorkspaceRepository workspaces,
            PlanRepository plans,
            TaskRepository tasks,
            TaskUseCase create,
            ScheduleUseCase scheduling,
            Clock clock) {
        this.workspaces = workspaces;
        this.plans = plans;
        this.tasks = tasks;
        this.create = create;
        this.scheduling = scheduling;
        this.clock = clock;
    }

    public record Snapshot(Actor actor, PlanningContext reference, DailyPlan day) {}

    public record Hours(String start, String end) {}

    public record Edit(String id, String title, String mode, int minutes, String start, String due) {}

    public record Line(UUID key, String title, Instant deadline, TimeSlot slot, boolean estimated) {}

    public record Offer(Snapshot snapshot, UUID goalKey, List<Line> additions, PlanReview view) {
        public Offer {
            additions = List.copyOf(additions);
        }
    }

    private PlanningContext context(Actor actor) {
        var zone = workspaces
                .lockOwned(actor.account())
                .orElseThrow(WorkspaceUseCase.AccessDenied::new)
                .zone();
        return new PlanningContext(clock.instant(), zone);
    }

    public Snapshot begin(Actor actor, LocalDate day, long revision) {
        var reference = context(actor);
        if (!reference.includes(day)) throw new PlanUseCase.InvalidPlan();
        var baseline = plans.current(day);
        if (baseline.revision() != revision) throw new PlanUseCase.StalePlan();
        return new Snapshot(actor, reference, baseline);
    }

    private PlanningContext recheck(Actor actor, Snapshot snapshot) {
        if (!actor.equals(snapshot.actor())) throw new WorkspaceUseCase.AccessDenied();
        var now = context(actor);
        if (snapshot.reference().needsRefresh(now.reference(), now.zone())
                || !snapshot.day().equals(plans.current(snapshot.day().day()))) throw new PlanUseCase.StalePlan();
        return now;
    }

    public Offer review(
            Actor actor,
            Snapshot snapshot,
            TimeNormalizer.Preview original,
            List<Hours> hours,
            String goal,
            List<Edit> edits) {
        var now = recheck(actor, snapshot);
        var day = snapshot.day().day();
        if (hours == null
                || hours.size() > 4
                || hours.stream().anyMatch(Objects::isNull)
                || original.items().isEmpty()
                || original.items().size() > 8
                || (edits != null && edits.size() != original.items().size())) throw new PlanUseCase.InvalidPlan();
        String group = goal == null || goal.isBlank() ? "" : title(goal);
        try {
            var ranges = hours.stream()
                    .map(h -> new TimeConstraint.Window(local(day, h.start()), local(day, h.end())))
                    .toList();
            var available = new Availability(!ranges.isEmpty(), ranges, List.of());
            List<Candidate> active = new ArrayList<>();
            List<Edit> choices = new ArrayList<>();
            for (var item : original.items()) {
                var source = item.original();
                Edit edit = edits == null
                        ? new Edit(source.id(), source.title(), "auto", 0, "", "")
                        : edits.get(choices.size());
                if (edit == null || !source.id().equals(edit.id()) || edit.mode() == null)
                    throw new PlanUseCase.InvalidPlan();
                var choice =
                        new Edit(edit.id(), title(edit.title()), edit.mode(), edit.minutes(), edit.start(), edit.due());
                choices.add(choice);
                if (choice.mode().equals("skip")) continue;
                var base = Candidate.interpreted(item);
                boolean manual = choice.mode().equals("manual");
                if (!manual && !choice.mode().equals("auto")) throw new PlanUseCase.InvalidPlan();
                var time = manual ? override(day, choice) : base.constraint();
                // A temporary group key enforces step order. Only confirmation creates the parent.
                active.add(new Candidate(
                        base.id(),
                        null,
                        group.isEmpty() ? null : 0L,
                        base.state(),
                        false,
                        null,
                        base.optional(),
                        time,
                        manual ? null : base.review()));
            }
            var result = scheduling.arrange(
                    new ScheduleRequest(now, snapshot.day(), available, active, original.unassignedText()));
            return PlanReview.offer(snapshot, original, choices, group, result);
        } catch (DateTimeException | IllegalArgumentException invalid) {
            throw new PlanUseCase.InvalidPlan();
        }
    }

    private static LocalDateTime local(LocalDate day, String value) {
        if (value == null || !value.matches("[0-2][0-9]:[0-5][0-9]")) throw new PlanUseCase.InvalidPlan();
        return day.atTime(LocalTime.parse(value));
    }

    private static String title(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 255
                || value.codePoints().anyMatch(Character::isISOControl)) throw new PlanUseCase.InvalidPlan();
        return value.strip();
    }

    /** Manual edits explicitly replace the inferred time constraints on the selected day. */
    private static TimeConstraint override(LocalDate day, Edit edit) {
        if (edit.start() == null || edit.due() == null) throw new PlanUseCase.InvalidPlan();
        return new TimeConstraint(
                day,
                edit.start().isEmpty() ? null : local(day, edit.start()),
                null,
                null,
                edit.due().isEmpty() ? null : local(day, edit.due()),
                DurationEstimate.choose(edit.minutes(), null),
                false);
    }

    /** The client presents only the offer token. No client-supplied slots, task IDs or states are written. */
    public void confirm(Actor actor, Offer offer) {
        var snapshot = offer.snapshot();
        var now = recheck(actor, snapshot);
        var old = snapshot.day();
        if (!offer.view().canSave()
                || offer.additions().isEmpty()
                || old.items().size() + offer.additions().size() > 100) throw new PlanUseCase.InvalidPlan();
        for (var row : offer.additions()) {
            if ((row.slot() != null && row.slot().start().isBefore(now.reference()))
                    || (row.deadline() != null && !row.deadline().isAfter(now.reference())))
                throw new PlanUseCase.StalePlan();
        }
        Long parent = offer.view().goal().isEmpty()
                ? null
                : insert(actor, offer.goalKey(), offer.view().goal(), null);
        var entries = new ArrayList<>(old.items());
        for (var row : offer.additions()) {
            long id = insert(actor, row.key(), row.title(), row.deadline());
            if (parent != null) tasks.attach(id, parent);
            var slot = row.slot();
            entries.add(new DailyPlan.Entry(
                    id, slot == null ? null : slot.start(), slot == null ? null : slot.end(), row.estimated()));
        }
        // DailyPlan validates all overlaps again. A failure rolls back parent, children and revision together.
        plans.append(new DailyPlan(old.day(), old.revision() + 1, entries));
    }

    private long insert(Actor actor, UUID key, String title, Instant due) {
        var result = create.create(actor, key, title, null, due);
        if (!result.created()) throw new PlanUseCase.StalePlan();
        return Long.parseLong(result.task().id());
    }
}
