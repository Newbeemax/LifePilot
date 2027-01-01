package app.lifepilot.application.activity;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.activity.ActivityTimeline;
import app.lifepilot.ports.activity.*;
import app.lifepilot.ports.activity.ActivityRepository.*;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Privacy changes and observations share one lock. A gap never implies a task outcome. */
@Service
@Profile("desktop")
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class ActivityUseCase {
    private final ActivityRepository repo;
    private final WorkspaceRepository accounts;
    private final Foreground source;
    private final Clock clock;
    private final FocusUseCase focus;
    private final ActivityTimeline timeline = new ActivityTimeline();
    private long session = Long.MIN_VALUE;
    private LocalDate purged;

    public ActivityUseCase(
            ActivityRepository repo, WorkspaceRepository accounts, Foreground source, Clock clock, FocusUseCase focus) {
        this.focus = focus;
        this.repo = repo;
        this.accounts = accounts;
        this.source = source;
        this.clock = clock;
    }

    public record Command(String action, String app, LocalDate day, Boolean idle) {}

    public record Row(String app, long ms) {}

    public record View(boolean running, boolean idle, String day, Set<String> excluded, List<Row> totals) {}

    public record Snapshot(View view, String prompt) {}

    /** Capture the current anonymous prompt inside the transaction that recorded the sample. */
    public Snapshot snapshot(TaskUseCase.Actor actor, long login, Command cmd) {
        View result = handle(actor, login, cmd);
        boolean tick = "tick".equals(cmd.action()) || "tick_zh".equals(cmd.action());
        return new Snapshot(result, tick && result.running() && result.idle() ? focus.pendingId() : null);
    }

    public View handle(TaskUseCase.Actor actor, long login, Command cmd) {
        var zone = accounts.lockOwned(actor.account())
                .orElseThrow(WorkspaceUseCase.AccessDenied::new)
                .zone();
        var now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        var today = now.atZone(zone).toLocalDate();
        var day = cmd.day() == null ? today : cmd.day();
        if (!today.equals(purged) || "view".equals(cmd.action())) {
            repo.purge(today);
            purged = today;
        }
        if (login != session) {
            timeline.reset();
            focus.reset();
            session = login;
        }
        var rights = repo.permissions();
        var excluded = repo.exclusions();
        if ("tick".equals(cmd.action()) || "tick_zh".equals(cmd.action())) {
            if (rights.running()) {
                var sample = source.read(rights.idle())
                        .flatMap(ActivityTimeline::executable)
                        .filter(app -> !excluded.contains(app));
                var match = focus.sample(sample, now, rights.idle());
                timeline.observe(now, zone, sample, excluded).forEach(i -> repo.record(i, match));
            } else timeline.reset();
            return new View(rights.running(), rights.idle(), today.toString(), Set.of(), List.of());
        }
        if (!"view".equals(cmd.action())) {
            timeline.reset();
            focus.reset();
        }
        switch (cmd.action()) {
            case "start" -> repo.save(new Permissions(true, true, Boolean.TRUE.equals(cmd.idle()), false), now);
            case "pause" -> repo.pause();
            case "revoke" -> repo.save(new Permissions(false, false, false, true), now);
            case "exclude", "include" -> {
                String app = ActivityTimeline.executable(cmd.app()).orElseThrow(TaskUseCase.Conflict::new);
                boolean add = cmd.action().equals("exclude");
                if (add && !excluded.contains(app) && excluded.size() >= 100) throw new TaskUseCase.Conflict();
                if (add != excluded.contains(app)) repo.exclude(app, add);
                if (add) focus.exclude(app);
            }
            case "clear" -> {
                repo.pause();
                repo.clear();
            }
            case "view" -> {}
            default -> throw new TaskUseCase.Conflict();
        }
        rights = repo.permissions();
        return new View(
                rights.running(),
                rights.idle(),
                day.toString(),
                repo.exclusions(),
                repo.totals(day).stream().map(t -> new Row(t.app(), t.ms())).toList());
    }
}
