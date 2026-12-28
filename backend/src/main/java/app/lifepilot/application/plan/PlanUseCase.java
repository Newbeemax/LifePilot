package app.lifepilot.application.plan;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.plan.DailyPlan;
import app.lifepilot.ports.plan.PlanRepository;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** A move can touch two days. Both baselines are verified under the workspace lock before either is saved. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class PlanUseCase {
    public record Item(String taskId, String start, String end, boolean estimated) {}

    public record Day(String day, long revision, List<Item> items) {}

    public static final class InvalidPlan extends RuntimeException {}

    public static final class StalePlan extends RuntimeException {}

    private final PlanRepository plans;
    private final WorkspaceRepository workspaces;

    public PlanUseCase(PlanRepository plans, WorkspaceRepository workspaces) {
        this.plans = plans;
        this.workspaces = workspaces;
    }

    private ZoneId authorise(TaskUseCase.Actor actor) {
        return workspaces
                .lockOwned(actor.account())
                .orElseThrow(WorkspaceUseCase.AccessDenied::new)
                .zone();
    }

    public Day load(TaskUseCase.Actor actor, String day) {
        var zone = authorise(actor);
        return view(plans.current(date(day)), zone);
    }

    public List<Day> confirm(TaskUseCase.Actor actor, List<Day> changes) {
        var zone = authorise(actor);
        if (changes.isEmpty() || changes.size() > 2) throw new InvalidPlan();
        var days = new HashSet<LocalDate>();
        var result = new ArrayList<Day>();
        var pending = new ArrayList<DailyPlan>();
        var required = new HashSet<Long>();
        for (var change : changes) {
            var day = date(change.day());
            if (!days.add(day)) throw new InvalidPlan();
            var old = plans.current(day);
            if (old.revision() != change.revision()) throw new StalePlan();
            var next = proposed(day, change, zone);
            if (old.items().equals(next.items())) {
                result.add(view(old, zone));
                continue;
            }
            // Already completed rows may remain as history, but can't be scheduled again.
            var unchanged = new ArrayList<>(old.items());
            for (var entry : next.items()) if (!unchanged.remove(entry)) required.add(entry.taskId());
            result.add(view(next, zone));
            pending.add(next);
        }
        if (!plans.schedulable(required).equals(required)) throw new StalePlan();
        pending.forEach(plans::append);
        return List.copyOf(result);
    }

    private static LocalDate date(String value) {
        try {
            var date = LocalDate.parse(value);
            if (date.getYear() < 1001 || date.getYear() > 9998) throw new InvalidPlan();
            return date;
        } catch (DateTimeException ex) {
            throw new InvalidPlan();
        }
    }

    private static DailyPlan proposed(LocalDate date, Day draft, ZoneId zone) {
        try {
            return new DailyPlan(
                    date,
                    draft.revision() + 1,
                    draft.items().stream()
                            .map(i -> DailyPlan.Entry.at(
                                    Long.parseLong(i.taskId()), date, i.start(), i.end(), i.estimated(), zone))
                            .toList());
        } catch (DateTimeException | IllegalArgumentException ex) {
            throw new InvalidPlan();
        }
    }

    private static Day view(DailyPlan plan, ZoneId zone) {
        var time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withZone(zone);
        return new Day(
                plan.day().toString(),
                plan.revision(),
                plan.items().stream()
                        .map(i -> new Item(
                                Long.toString(i.taskId()),
                                i.start() == null ? null : time.format(i.start()),
                                i.end() == null ? null : time.format(i.end()),
                                i.estimated()))
                        .toList());
    }
}
