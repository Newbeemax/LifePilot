package app.lifepilot.application.plan;

import app.lifepilot.application.plan.AiPlanUseCase.*;
import app.lifepilot.application.task.TaskUseCase.Actor;
import app.lifepilot.domain.plan.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** One isolated preview per login. No notes or model responses are persisted in the database. */
public final class AiPlanSession {
    public record Command(
            String action,
            UUID id,
            String text,
            LocalDate day,
            Long revision,
            List<Hours> hours,
            String goal,
            List<Edit> edits,
            UUID token) {}

    private static final long LIFETIME = TimeUnit.MINUTES.toNanos(10);
    private final AiPlanUseCase plans;
    private final InterpretTimeUseCase interpreter;
    private final Actor owner;
    private UUID id;
    private long expiry;
    private Snapshot snapshot;
    private List<Hours> initial;
    private CompletableFuture<Optional<TimeNormalizer.Preview>> job;
    private Offer offer;
    private UUID saved;

    public AiPlanSession(AiPlanUseCase plans, InterpretTimeUseCase interpreter, Actor owner) {
        this.plans = plans;
        this.interpreter = interpreter;
        this.owner = owner;
    }

    public synchronized PlanReview handle(Actor actor, Command cmd) {
        if (!owner.equals(actor)) throw new app.lifepilot.application.workspace.WorkspaceUseCase.AccessDenied();
        if (cmd.action() == null || cmd.id() == null) throw new PlanUseCase.InvalidPlan();
        if (id != null && System.nanoTime() - expiry >= 0) clear();
        if (cmd.action().equals("generate") || cmd.action().equals("manual")) {
            if (cmd.id().equals(id)) return poll();
            if (job != null && !job.isDone()) return PlanReview.state("busy");
            return begin(cmd);
        }
        if (!cmd.id().equals(id)) return PlanReview.state("expired");
        if (saved != null) {
            return saved.equals(cmd.token()) && cmd.action().equals("confirm")
                    ? PlanReview.state("saved")
                    : PlanReview.state("expired");
        }
        if (cmd.action().equals("cancel")) {
            clear();
            return PlanReview.state("cancelled");
        }
        if (cmd.action().equals("poll")) return poll();
        if (offer == null || !offer.view().token().equals(Objects.toString(cmd.token(), "")))
            throw new PlanUseCase.StalePlan();
        if (cmd.action().equals("replan") && cmd.edits() != null) {
            offer = plans.review(actor, snapshot, job.join().orElseThrow(), cmd.hours(), cmd.goal(), cmd.edits());
            return offer.view();
        }
        if (!cmd.action().equals("confirm")) throw new PlanUseCase.InvalidPlan();
        plans.confirm(actor, offer);
        // Only acknowledge after the transactional proxy commits. Retries reuse this receipt.
        saved = cmd.token();
        discardContent();
        return PlanReview.state("saved");
    }

    private PlanReview begin(Command cmd) {
        if (cmd.text() == null
                || cmd.text().isBlank()
                || cmd.text().length() > 1000
                || cmd.day() == null
                || cmd.revision() == null
                || cmd.hours() == null
                || cmd.hours().size() > 4
                || cmd.hours().stream().anyMatch(Objects::isNull)) throw new PlanUseCase.InvalidPlan();
        var base = plans.begin(owner, cmd.day(), cmd.revision());
        var manual = cmd.action().equals("manual") ? manual(base, cmd.text()) : null;
        clear();
        snapshot = base;
        id = cmd.id();
        expiry = System.nanoTime() + LIFETIME;
        initial = List.copyOf(cmd.hours());
        job = manual != null
                ? CompletableFuture.completedFuture(Optional.of(manual))
                : CompletableFuture.supplyAsync(
                                () -> interpreter.preview(cmd.text(), base.reference(), cmd.day(), DayParts.defaults()))
                        .completeOnTimeout(Optional.empty(), 35, TimeUnit.SECONDS)
                        .exceptionally(ex -> Optional.empty());
        long deadline = expiry;
        CompletableFuture.delayedExecutor(10, TimeUnit.MINUTES).execute(() -> expire(deadline));
        return poll();
    }

    private PlanReview poll() {
        if (offer != null) return offer.view();
        if (job == null) return PlanReview.state("expired");
        if (!job.isDone()) return PlanReview.state("pending");
        var result = job.join();
        if (result.isEmpty()) {
            clear();
            return PlanReview.state("unavailable");
        }
        offer = plans.review(owner, snapshot, result.get(), initial, "", null);
        return offer.view();
    }

    private synchronized void expire(long expected) {
        if (expiry == expected) clear();
    }

    private void discardContent() {
        if (job != null) job.cancel(false);
        snapshot = null;
        job = null;
        initial = null;
        offer = null;
    }

    private void clear() {
        discardContent();
        id = null;
        saved = null;
    }

    /** The offline path treats each line as a literal title. No temporal guesses are made. */
    private static TimeNormalizer.Preview manual(Snapshot base, String note) {
        List<InterpretedNote.Candidate> rows = new ArrayList<>();
        int cursor = 0;
        for (var line :
                note.lines().map(String::strip).filter(s -> !s.isEmpty()).toList()) {
            if (rows.size() >= 8 || line.length() > 255 || line.codePoints().anyMatch(Character::isISOControl))
                throw new PlanUseCase.InvalidPlan();
            int start = note.indexOf(line, cursor);
            cursor = start + line.length();
            rows.add(new InterpretedNote.Candidate(
                    "p" + (rows.size() + 1),
                    line,
                    line,
                    start,
                    cursor,
                    List.of(),
                    30,
                    DurationEstimate.Source.DEFAULT,
                    false,
                    false,
                    false,
                    List.of()));
        }
        if (rows.isEmpty()) throw new PlanUseCase.InvalidPlan();
        return new TimeNormalizer(base.reference(), base.day().day(), DayParts.defaults())
                .normalize(note, new InterpretedNote(rows, false));
    }
}
