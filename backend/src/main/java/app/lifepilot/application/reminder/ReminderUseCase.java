package app.lifepilot.application.reminder;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.reminder.ReminderPolicy;
import app.lifepilot.ports.reminder.ReminderRepository;
import app.lifepilot.ports.reminder.ReminderRepository.*;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** The profile lock serializes reminders with task results and plan changes. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class ReminderUseCase {
    private final ReminderRepository repo;
    private final WorkspaceRepository accounts;
    private final TaskUseCase tasks;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public ReminderUseCase(
            ReminderRepository repo,
            WorkspaceRepository accounts,
            TaskUseCase tasks,
            Clock clock,
            ApplicationEventPublisher events) {
        this.repo = repo;
        this.accounts = accounts;
        this.tasks = tasks;
        this.clock = clock;
        this.events = events;
    }

    public record Notice(boolean chinese) {}

    public record ReminderCard(String id, String taskId, String title, String day, boolean suggested) {}

    public record ReminderResult(boolean muted, boolean suggestions, ReminderCard card) {}

    private record Live(Prompt prompt, Slot slot) {}

    public ReminderResult handle(TaskUseCase.Actor actor, String action, String id) {
        var account = accounts.lockOwned(actor.account()).orElseThrow(WorkspaceUseCase.AccessDenied::new);
        var now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        boolean enabled = account.dailyPromptEnabled();
        if (action.equals("mute") || action.equals("unmute")) repo.mute(action.equals("mute"));
        if (action.equals("enable") || action.equals("disable")) {
            enabled = action.equals("enable");
            repo.initiative(enabled);
        }
        boolean muted = repo.muted();
        var slots = repo.slots(now.minus(1, ChronoUnit.DAYS), now);
        var live = eligible(slots, now, muted, enabled);
        if (id != null) {
            var target = live.stream()
                    .filter(a -> a.prompt().shown() != null
                            && Long.toString(a.prompt().id()).equals(id))
                    .findFirst()
                    .orElseThrow(TaskUseCase.Conflict::new);
            var slot = target.slot();
            var prompt = target.prompt();
            repo.respond(prompt.id(), action, now);
            if (action.equals("later"))
                repo.add(slot.task(), "later1:" + slot.key(), now.plus(ReminderPolicy.SNOOZE), null);
            if (action.equals("smaller")) tasks.transition(actor, slot.task(), slot.state(), "active", null);
            if (action.equals("reject")
                    && prompt.kind().startsWith("auto1:")
                    && ReminderPolicy.reduce(repo.recentReplies())) {
                repo.initiative(false);
                enabled = false;
            }
            return new ReminderResult(muted, enabled, null);
        }
        if (muted || !Set.of("poll", "tray_en", "tray_zh").contains(action))
            return new ReminderResult(muted, enabled, null);
        var zone = account.zone();
        for (var item : live) {
            var prompt = item.prompt();
            if (prompt.due().isAfter(now)) continue;
            if (prompt.shown() == null) {
                repo.show(prompt.id(), now);
                notifyTray(action);
            }
            return new ReminderResult(
                    false,
                    enabled,
                    view(item.slot(), prompt.id(), zone, prompt.kind().startsWith("auto1:")));
        }
        for (var slot : slots) {
            if (!slot.start().plus(ReminderPolicy.WINDOW).isAfter(now)
                    || !slot.end().isAfter(now)
                    || repo.sent(slot)) continue;
            if (slot.estimated()
                    && !ReminderPolicy.allowSuggestion(
                            now,
                            repo.lastSuggested(),
                            enabled,
                            repo.recentToday(now.atZone(zone)
                                    .toLocalDate()
                                    .atStartOfDay(zone)
                                    .toInstant()))) continue;
            long key = repo.add(slot.task(), (slot.estimated() ? "auto1:" : "plan1:") + slot.key(), slot.start(), now);
            notifyTray(action);
            return new ReminderResult(false, enabled, view(slot, key, zone, slot.estimated()));
        }
        return new ReminderResult(false, enabled, null);
    }

    private void notifyTray(String action) {
        if (action.startsWith("tray_")) events.publishEvent(new Notice(action.equals("tray_zh")));
    }

    private ReminderCard view(Slot slot, long id, ZoneId zone, boolean suggested) {
        return new ReminderCard(
                Long.toString(id),
                Long.toString(slot.task()),
                slot.title(),
                slot.start().atZone(zone).toLocalDate().toString(),
                suggested);
    }
    // Expiration is not feedback. A snooze follows its original task and start time.
    private List<Live> eligible(List<Slot> slots, Instant now, boolean muted, boolean enabled) {
        List<Live> result = new ArrayList<>();
        for (var p : repo.pending()) {
            var slot = slots.stream().filter(p::matches).findFirst().orElse(null);
            var base = p.shown() == null ? p.due() : p.shown();
            if (slot == null) repo.finish(p.id(), "withdrawn");
            else if (!base.plus(ReminderPolicy.WINDOW).isAfter(now)) repo.finish(p.id(), "expired");
            else if (muted || (!enabled && p.kind().startsWith("auto1:"))) repo.finish(p.id(), "suppressed");
            else result.add(new Live(p, slot));
        }
        return result;
    }
}
