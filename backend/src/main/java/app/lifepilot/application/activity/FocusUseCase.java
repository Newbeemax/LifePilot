package app.lifepilot.application.activity;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.activity.ActivityTimeline;
import app.lifepilot.domain.focus.FocusSignal;
import app.lifepilot.ports.activity.ActivityRepository;
import app.lifepilot.ports.focus.FocusRepository;
import app.lifepilot.ports.focus.FocusRepository.Running;
import app.lifepilot.ports.reminder.ReminderRepository;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.*;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** All mutable signal state is accessed under the account lock, including activity ticks. */
@Service
@Profile("desktop")
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class FocusUseCase {
    private final FocusRepository links;
    private final ActivityRepository activity;
    private final ReminderRepository reminders;
    private final WorkspaceRepository accounts;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final FocusSignal signal = new FocusSignal();
    private Pending pending;
    private Long previousMatch;
    private Instant observed;

    private record Pending(long id, long session, Instant until) {}

    public record Notice(boolean chinese) {}

    public record Card(String id, String title) {}

    public record View(List<String> apps, String trigger, long linkedMs, boolean ready, Card card) {}

    public FocusUseCase(
            FocusRepository links,
            ActivityRepository activity,
            ReminderRepository reminders,
            WorkspaceRepository accounts,
            Clock clock,
            ApplicationEventPublisher events) {
        this.links = links;
        this.activity = activity;
        this.reminders = reminders;
        this.accounts = accounts;
        this.clock = clock;
        this.events = events;
    }

    private void close(String status) {
        if (pending != null && links.current(pending.id())) reminders.finish(pending.id(), status);
        pending = null;
    }

    void reset() {
        previousMatch = null;
        observed = null;
        signal.reset();
        close("withdrawn");
    }

    void exclude(String app) {
        links.forget(app);
    }

    private Card current(Running active, Instant now) {
        if (pending == null) return null;
        if (!now.isBefore(pending.until())) close("expired");
        else if (active == null
                || active.session() != pending.session()
                || observed == null
                || now.isAfter(observed.plusSeconds(12))
                || !links.current(pending.id())) close("withdrawn");
        return pending == null ? null : new Card(Long.toString(pending.id()), active.title());
    }

    /** Require both endpoints of a credited interval to belong to the same running session. */
    Long sample(Optional<String> name, Instant now, boolean idleAllowed, boolean chinese) {
        if (name.isEmpty()) {
            reset();
            return null;
        }
        var active = links.singleRunning().orElse(null);
        if (active == null || now.isBefore(active.start())) {
            reset();
            return null;
        }
        boolean match = links.links(active.task()).contains(name.get());
        Long session = match ? active.session() : null;
        Long credit = Objects.equals(previousMatch, session) ? session : null;
        previousMatch = session;
        if (!idleAllowed || reminders.muted()) {
            signal.reset();
            close("suppressed");
            return credit;
        }
        current(active, now);
        observed = now;
        if (match) close("withdrawn");
        boolean watched = !match && name.get().equals(links.trigger(active.task()));
        if (signal.observe(active.session(), now, match, watched)
                && pending == null
                && links.eligible(active.session(), now)) {
            long id = reminders.add(active.task(), "focus1:" + active.session(), now, now);
            pending = new Pending(id, active.session(), now.plusSeconds(300));
            events.publishEvent(new Notice(chinese));
        }
        return credit;
    }

    public View handle(TaskUseCase.Actor actor, String action, String id, String value) {
        accounts.lockOwned(actor.account()).orElseThrow(WorkspaceUseCase.AccessDenied::new);
        var rights = activity.permissions();
        boolean ready = rights.running() && rights.idle() && !reminders.muted();
        var now = clock.instant();
        if (!ready) close("suppressed");
        if (Set.of("poll", "correct", "dismiss").contains(action)) {
            var card = pending == null ? null : current(links.singleRunning().orElse(null), now);
            if (!action.equals("poll")) {
                if (card == null || !card.id().equals(id)) throw new TaskUseCase.Conflict();
                reminders.respond(pending.id(), action, now);
                pending = null;
                card = null;
                signal.reset();
            }
            return new View(List.of(), null, 0, ready, card);
        }
        long task;
        try {
            task = Long.parseLong(id);
        } catch (NumberFormatException bad) {
            throw new TaskUseCase.Conflict();
        }
        var state = links.state(task).orElseThrow(TaskUseCase.Conflict::new);
        if (!action.equals("get")) {
            var apps = links.links(task);
            var app = value == null ? null : ActivityTimeline.executable(value).orElseThrow(TaskUseCase.Conflict::new);
            if (action.equals("off")) links.watch(task, null);
            else if (action.equals("unlink")) {
                links.link(task, app, false);
                if (links.links(task).isEmpty()) links.watch(task, null);
            } else {
                if (app == null
                        || activity.exclusions().contains(app)
                        || Set.of("completed", "cancelled").contains(state)) throw new TaskUseCase.Conflict();
                if (action.equals("link")) {
                    if (app.equals(links.trigger(task)) || apps.size() >= 20) throw new TaskUseCase.Conflict();
                    if (!apps.contains(app)) links.link(task, app, true);
                } else if (action.equals("watch") && !apps.isEmpty() && !apps.contains(app)) links.watch(task, app);
                else throw new TaskUseCase.Conflict();
            }
            reset();
        }
        return new View(links.links(task), links.trigger(task), links.linkedMs(task), ready, null);
    }
}
