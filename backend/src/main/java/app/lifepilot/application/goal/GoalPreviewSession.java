package app.lifepilot.application.goal;

import app.lifepilot.application.plan.PlanUseCase;
import app.lifepilot.application.task.TaskUseCase.Actor;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.goal.GoalSpec.*;
import app.lifepilot.ports.goal.GoalGateway;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** One owner, one replaceable ten-minute preview. Polling and inference hold no transaction. */
public final class GoalPreviewSession {
    public record Command(
            String action,
            UUID id,
            UUID token,
            String text,
            String goalId,
            Integer index,
            Draft draft,
            String day,
            String cursor) {}

    public record View(
            String status,
            String token,
            String intent,
            String source,
            List<Choice> choices,
            List<String> stages,
            List<Step> steps,
            List<Slot> slots,
            int gap,
            List<String> confirmed,
            List<Summary> catalog,
            String cursor) {}

    private final Actor owner;
    private final GoalCommitService store;
    private final GoalGateway gateway;
    private final Clock clock;
    private Instant expiry;
    private UUID id, token;
    private String text;
    private Long existing;
    private Advice advice;
    private Route route;
    private GoalCommitService.Offer offer;
    private Saved saved;
    private CompletableFuture<Optional<Advice>> suggestions;
    private CompletableFuture<Optional<Route>> expansion;
    private final Set<String> confirmed = new LinkedHashSet<>();

    public GoalPreviewSession(Actor owner, GoalCommitService store, GoalGateway gateway, Clock clock) {
        this.owner = owner;
        this.store = store;
        this.gateway = gateway;
        this.clock = clock;
    }

    private View empty(String status) {
        return new View(status, "", "", "", List.of(), List.of(), List.of(), List.of(), 0, List.of(), List.of(), "");
    }

    private View state(String status) {
        return new View(
                status,
                Objects.toString(token, ""),
                advice == null ? "" : advice.intent(),
                advice == null ? "" : advice.source(),
                advice == null ? List.of() : advice.choices(),
                route == null ? List.of() : route.stages(),
                offer != null ? offer.draft().steps() : route == null ? List.of() : route.steps(),
                offer == null ? List.of() : offer.slots(),
                offer == null ? 0 : offer.gap(),
                List.copyOf(confirmed),
                List.of(),
                "");
    }

    public synchronized View handle(Actor actor, Command cmd) {
        if (!owner.equals(actor)) throw new WorkspaceUseCase.AccessDenied();
        if (cmd.id() == null || cmd.action() == null) throw new PlanUseCase.InvalidPlan();
        if (expiry != null && !clock.instant().isBefore(expiry)) clear();
        try {
            if (cmd.action().equals("catalog")) {
                var list = store.catalog(owner, number(cmd.cursor()));
                var slice = list.stream().limit(20).toList();
                return new View(
                        "catalog",
                        "",
                        "",
                        "",
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        0,
                        List.of(),
                        slice,
                        list.size() > 20 ? slice.getLast().id() : "");
            }
            if (cmd.action().equals("start") || cmd.action().equals("manual")) {
                if (cmd.id().equals(id)) return poll();
                return begin(cmd);
            }
            if (!cmd.id().equals(id)) return empty("expired");
            if (cmd.action().equals("cancel")) {
                clear();
                return empty("cancelled");
            }
            if (cmd.action().equals("poll")) return poll();
            if (token == null || !token.equals(cmd.token())) return empty("expired");
            if (saved != null) {
                if (cmd.action().equals("save")) return state("saved");
                if (cmd.action().equals("day")) {
                    if (!confirmed.contains(cmd.day())) {
                        var day = LocalDate.parse(cmd.day());
                        if (offer.slots().stream()
                                .anyMatch(s -> s.day().compareTo(cmd.day()) < 0 && !confirmed.contains(s.day())))
                            throw new PlanUseCase.InvalidPlan();
                        store.confirmDay(owner, offer, saved, day);
                        confirmed.add(day.toString());
                    }
                    return state("saved");
                }
                return empty("expired");
            }
            if (suggestions != null || expansion != null) return empty("pending");
            return switch (cmd.action()) {
                case "choose" -> choose(cmd.index());
                case "review" -> {
                    if (cmd.draft() == null) throw new PlanUseCase.InvalidPlan();
                    var reviewed = store.review(owner, existing, cmd.draft());
                    offer = reviewed;
                    token = UUID.randomUUID();
                    yield state("reviewed");
                }
                case "save" -> {
                    if (offer == null) throw new PlanUseCase.InvalidPlan();
                    saved = store.save(owner, offer);
                    text = null;
                    advice = null;
                    route = null;
                    yield state("saved");
                }
                default -> throw new PlanUseCase.InvalidPlan();
            };
        } catch (IllegalArgumentException | DateTimeException | NullPointerException e) {
            throw new PlanUseCase.InvalidPlan();
        }
    }

    private static Long number(String s) {
        if (s == null || s.isEmpty()) return null;
        if (!s.matches("[1-9][0-9]{0,18}")) throw new PlanUseCase.InvalidPlan();
        return Long.valueOf(s);
    }

    private View begin(Command cmd) {
        Long linked = number(cmd.goalId());
        if (cmd.text() == null || cmd.text().isBlank() || cmd.text().length() > 1000)
            throw new PlanUseCase.InvalidPlan();
        clear();
        id = cmd.id();
        existing = linked;
        text = cmd.text();
        expiry = clock.instant().plusSeconds(600);
        var expected = expiry;
        CompletableFuture.delayedExecutor(10, TimeUnit.MINUTES).execute(() -> expire(expected));
        if (cmd.action().equals("manual")) {
            token = UUID.randomUUID();
            return state("manual");
        }
        var note = text;
        suggestions = job(() -> gateway.suggest(note).map(RecommendationValidator::checked));
        return poll();
    }

    private View choose(Integer index) {
        if (advice == null
                || index == null
                || index < 0
                || index >= advice.choices().size()) throw new PlanUseCase.InvalidPlan();
        var choice = advice.choices().get(index);
        String note = text;
        token = null;
        route = null;
        offer = null;
        expansion = job(() -> gateway.expand(note, choice).map(r -> RecommendationValidator.checked(r, choice)));
        // Keep the verified first trial if the companion disappears during expansion.
        route = new Route(
                List.of(choice.name(), choice.next()),
                List.of(new Step(choice.trial(), choice.evidence(), choice.minutes())));
        return poll();
    }

    private static <T> CompletableFuture<Optional<T>> job(Supplier<Optional<T>> call) {
        return CompletableFuture.supplyAsync(call)
                .completeOnTimeout(Optional.empty(), 35, TimeUnit.SECONDS)
                .exceptionally(e -> Optional.empty());
    }

    private View poll() {
        if (suggestions != null) {
            if (!suggestions.isDone()) return empty("pending");
            advice = suggestions.join().orElse(null);
            suggestions = null;
            token = UUID.randomUUID();
        }
        if (expansion != null) {
            if (!expansion.isDone()) return empty("pending");
            route = expansion.join().orElse(route);
            expansion = null;
            token = UUID.randomUUID();
        }
        if (saved != null) return state("saved");
        if (offer != null) return state("reviewed");
        if (route != null) return state("route");
        if (advice != null) return state("choices");
        return state("manual");
    }

    private synchronized void expire(Instant expected) {
        if (expected.equals(expiry)) clear();
    }

    private void clear() {
        if (suggestions != null) suggestions.cancel(false);
        if (expansion != null) expansion.cancel(false);
        suggestions = null;
        expansion = null;
        id = null;
        token = null;
        expiry = null;
        existing = null;
        advice = null;
        route = null;
        offer = null;
        saved = null;
        text = null;
        confirmed.clear();
    }
}
