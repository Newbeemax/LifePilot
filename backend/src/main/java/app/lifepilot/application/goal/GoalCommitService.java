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

/** V001 goal, stage and selected steps share a transaction. A batch confirmation also commits all reviewed dates atomically. */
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
        return new PlanningContext(clock.instant(), zone, 28);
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
        return review(actor, existing, input, false);
    }

    public Offer reviewWeek(Actor actor, Long existing, Draft input) {
        return review(actor, existing, input, true);
    }

    private Offer review(Actor actor, Long existing, Draft input, boolean weekly) {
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
            if (base.items().size() >= 100) continue;
            baselines.put(day, base);
            var candidates = new ArrayList<ScheduleRequest.Candidate>();
            // A long free window must not collapse the whole week into one day.
            int until = weekly
                    ? Math.min(slots.size() + 1, draft.steps().size())
                    : draft.steps().size();
            until = Math.min(until, slots.size() + 100 - base.items().size());
            if (until == slots.size()) break;
            for (int i = slots.size(); i < until; i++) {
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
        if (!windows.isEmpty() && slots.size() < draft.steps().size())
            app.lifepilot.diagnostics.Diagnostics.warning(
                    "goal.review", slots.isEmpty() ? "NO_FITTING_SLOT" : "PARTIAL_SCHEDULE");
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

    /** Already saved steps are resolved on the server. Only explicit repetitions need new task IDs. */
    public record Pick(String id, int minutes, int repeat) {}

    public record Arrangement(List<Pick> picks, List<Hours> hours) {}

    public record Selection(Offer offer, List<Task> originals) {}

    public Selection arrange(Actor actor, Arrangement request) {
        access(actor);
        if (request.picks().isEmpty()
                || request.picks().size() > 14
                || request.hours().isEmpty()) throw new PlanUseCase.InvalidPlan();
        var ordered = new ArrayList<Task>();
        var steps = new ArrayList<Step>();
        var seen = new HashSet<Long>();
        for (var pick : request.picks()) {
            long id = Long.parseLong(pick.id());
            if (!seen.add(id) || id < 1 || pick.repeat() < 1 || pick.repeat() > 14 - steps.size())
                throw new PlanUseCase.InvalidPlan();
            var task = tasks.lock(id).orElseThrow(PlanUseCase.StalePlan::new);
            if (task.parentId() == null
                    || task.state().closed()
                    || goals.planned(id)
                    || (!ordered.isEmpty() && !ordered.getFirst().parentId().equals(task.parentId())))
                throw new PlanUseCase.StalePlan();
            for (int i = 1; i <= pick.repeat(); i++) {
                ordered.add(task);
                steps.add(new Step(
                        task.fields().title() + (i == 1 ? "" : " · " + i + "/" + pick.repeat()), "", pick.minutes()));
            }
        }
        var draft = new Draft("actions", "Existing", "Existing", steps, request.hours());
        return new Selection(reviewWeek(actor, null, draft), List.copyOf(ordered));
    }

    /** Only the reviewed offer is committed. Any stale day rolls back task creation and all dates. */
    public Saved schedule(Actor actor, Offer offer, List<Task> originals) {
        recheck(actor, offer);
        if (offer.slots().isEmpty()) throw new PlanUseCase.InvalidPlan();
        Saved receipt;
        if (originals.isEmpty()) receipt = save(actor, offer);
        else {
            if (originals.size() != offer.slots().size()) throw new PlanUseCase.InvalidPlan();
            var ids = new ArrayList<String>();
            var seen = new HashSet<Long>();
            for (var original : originals) {
                if (seen.add(original.id())) {
                    if (!tasks.lock(original.id()).filter(original::equals).isPresent() || goals.planned(original.id()))
                        throw new PlanUseCase.StalePlan();
                    ids.add(Long.toString(original.id()));
                } else {
                    String id = add(actor, offer.draft().steps().get(ids.size()).label());
                    tasks.attach(Long.parseLong(id), original.parentId());
                    ids.add(id);
                }
            }
            receipt = new Saved("", originals.getFirst().parentId().toString(), List.copyOf(ids));
        }
        for (var day : offer.slots().stream().map(Slot::day).distinct().toList())
            appendDay(actor, offer, receipt, LocalDate.parse(day), !originals.isEmpty());
        return receipt;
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
        appendDay(actor, offer, receipt, day, false);
    }

    private void appendDay(Actor actor, Offer offer, Saved receipt, LocalDate day, boolean existingSteps) {
        var now = recheck(actor, offer);
        var baseline = offer.baselines().get(day);
        if (baseline == null || !baseline.equals(plans.current(day))) throw new PlanUseCase.StalePlan();
        var items = new ArrayList<>(calendar.load(actor, day.toString()).items());
        for (var slot : offer.slots()) {
            if (!slot.day().equals(day.toString())) continue;
            String key = receipt.ids().get(slot.index());
            long id = Long.parseLong(key);
            var task = tasks.lock(id).orElseThrow(PlanUseCase.StalePlan::new);
            var expected = offer.draft().steps().get(slot.index()).label();
            if (task.state().closed()
                    || !task.fields().title().equals(expected)
                    || (!existingSteps
                            && (task.state() != Task.State.PENDING
                                    || !task.fields().equals(new Task.Fields(expected, null, null))))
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
