package app.lifepilot.application.goal;

import app.lifepilot.application.plan.PlanUseCase;
import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.task.TaskUseCase.Actor;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.goal.GoalSpec.*;
import app.lifepilot.domain.plan.*;
import app.lifepilot.domain.task.Task;
import app.lifepilot.ports.goal.GoalRepository;
import app.lifepilot.ports.plan.PlanRepository;
import app.lifepilot.ports.task.TaskRepository;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** V001 goal, stage and selected steps share a transaction. Day confirmation is always separate. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class GoalCommitService {
    private final WorkspaceRepository workspaces;
    private final GoalRepository goals;
    private final TaskRepository tasks;
    private final TaskUseCase create;
    private final PlanRepository plans;
    private final PlanUseCase calendar;
    private final Clock clock;
    private final ScheduleEngine engine = new ScheduleEngine(new PriorityStrategy(Duration.ofHours(2)));

    public GoalCommitService(
            WorkspaceRepository workspaces,
            GoalRepository goals,
            TaskRepository tasks,
            TaskUseCase create,
            PlanRepository plans,
            PlanUseCase calendar,
            Clock clock) {
        this.workspaces = workspaces;
        this.goals = goals;
        this.tasks = tasks;
        this.create = create;
        this.plans = plans;
        this.calendar = calendar;
        this.clock = clock;
    }

    public record Offer(
            Actor actor,
            PlanningContext reference,
            Long existing,
            Draft draft,
            List<Slot> slots,
            Map<LocalDate, DailyPlan> baselines,
            int gap) {}

    private PlanningContext access(Actor actor) {
        var zone = workspaces
                .lockOwned(actor.account())
                .orElseThrow(WorkspaceUseCase.AccessDenied::new)
                .zone();
        return new PlanningContext(clock.instant(), zone);
    }

    public List<Summary> catalog(Actor actor, Long before) {
        access(actor);
        if (before != null && before < 1) throw new PlanUseCase.InvalidPlan();
        return goals.list(before);
    }

    private void verifyName(Long id, Draft draft) {
        if (id != null && !draft.title().equals(goals.title(id))) throw new PlanUseCase.StalePlan();
    }

    /** Carry the unscheduled suffix forward. Synthetic candidate ids never become task ids. */
    public Offer review(Actor actor, Long existing, Draft input) {
        var context = access(actor);
        var draft = RecommendationValidator.checked(input);
        Long linked = draft.mode().equals("trial") ? null : existing;
        verifyName(linked, draft);
        var windows = new TreeMap<LocalDate, List<TimeConstraint.Window>>();
        for (var h : draft.hours()) {
            var day = LocalDate.parse(h.day());
            if (!context.includes(day)) throw new PlanUseCase.InvalidPlan();
            var start = LocalTime.parse(h.start());
            var end = LocalTime.parse(h.end());
            if (!start.isBefore(end) || h.start().length() != 5 || h.end().length() != 5)
                throw new PlanUseCase.InvalidPlan();
            windows.computeIfAbsent(day, k -> new ArrayList<>())
                    .add(new TimeConstraint.Window(day.atTime(start), day.atTime(end)));
        }
        var slots = new ArrayList<Slot>();
        var baselines = new HashMap<LocalDate, DailyPlan>();
        var format = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withZone(context.zone());
        int capacity = 0;
        for (var entry : windows.entrySet()) {
            var day = entry.getKey();
            var base = plans.current(day);
            baselines.put(day, base);
            var candidates = new ArrayList<ScheduleRequest.Candidate>();
            for (int i = slots.size(); i < draft.steps().size(); i++) {
                var time = new TimeConstraint(
                        day,
                        null,
                        null,
                        null,
                        null,
                        DurationEstimate.choose(draft.steps().get(i).minutes(), null),
                        false);
                candidates.add(new ScheduleRequest.Candidate(
                        "a" + i, null, 0L, Task.State.PENDING, false, null, false, time, null));
            }
            var result = engine.preview(new ScheduleRequest(
                    context,
                    base,
                    new ScheduleRequest.Availability(true, entry.getValue(), List.of()),
                    candidates,
                    false));
            capacity += result.capacity().orElseThrow().usableMinutes();
            for (var d : result.decisions()) {
                if (d.slot() == null || !d.candidate().id().equals("a" + slots.size())) break;
                slots.add(new Slot(
                        slots.size(),
                        day.toString(),
                        format.format(d.slot().start()),
                        format.format(d.slot().end())));
            }
        }
        int demand = draft.steps().stream().mapToInt(Step::minutes).sum();
        return new Offer(
                actor,
                context,
                linked,
                draft,
                List.copyOf(slots),
                Map.copyOf(baselines),
                windows.isEmpty() ? 0 : Math.max(0, demand - capacity));
    }

    private PlanningContext recheck(Actor actor, Offer offer) {
        var now = access(actor);
        if (!offer.actor().equals(actor) || offer.reference().needsRefresh(now.reference(), now.zone()))
            throw new PlanUseCase.StalePlan();
        verifyName(offer.existing(), offer.draft());
        return now;
    }

    public Saved save(Actor actor, Offer offer) {
        recheck(actor, offer);
        var draft = offer.draft();
        String goal = "", stage = "";
        if (!draft.mode().equals("trial")) {
            long id = offer.existing() != null ? offer.existing() : goals.insert(draft.title());
            goal = Long.toString(id);
            if (draft.mode().equals("actions")) {
                stage = add(actor, draft.stage());
                goals.link(Long.parseLong(stage), id);
            }
        }
        var ids = new ArrayList<String>();
        for (var step : draft.steps()) {
            String id = add(actor, step.label());
            if (!stage.isEmpty()) tasks.attach(Long.parseLong(id), Long.parseLong(stage));
            ids.add(id);
        }
        return new Saved(goal, stage, List.copyOf(ids));
    }

    private String add(Actor actor, String title) {
        var result = create.create(actor, UUID.randomUUID(), title, null, null);
        if (!result.created()) throw new PlanUseCase.StalePlan();
        return result.task().id();
    }

    /** Reject concurrent edits, moves, elapsed time or closed tasks. Never recreate the saved steps. */
    public void confirmDay(Actor actor, Offer offer, Saved receipt, LocalDate day) {
        var now = recheck(actor, offer);
        var baseline = offer.baselines().get(day);
        if (baseline == null || !baseline.equals(plans.current(day))) throw new PlanUseCase.StalePlan();
        var items = new ArrayList<>(calendar.load(actor, day.toString()).items());
        for (var slot : offer.slots()) {
            if (!slot.day().equals(day.toString())) continue;
            String key = receipt.ids().get(slot.index());
            long id = Long.parseLong(key);
            var task = tasks.lock(id).orElseThrow(PlanUseCase.StalePlan::new);
            if (task.state() != Task.State.PENDING
                    || !task.fields()
                            .equals(new Task.Fields(
                                    offer.draft().steps().get(slot.index()).label(), null, null))
                    || !Objects.toString(task.parentId(), "").equals(receipt.stageId())
                    || goals.planned(id)
                    || DailyPlan.Entry.at(id, day, slot.start(), slot.end(), false, now.zone())
                            .start()
                            .isBefore(now.reference())) throw new PlanUseCase.StalePlan();
            items.add(new PlanUseCase.Item(key, slot.start(), slot.end(), false));
        }
        if (items.size() == baseline.items().size()) throw new PlanUseCase.InvalidPlan();
        calendar.confirm(actor, List.of(new PlanUseCase.Day(day.toString(), baseline.revision(), items)));
    }
}
