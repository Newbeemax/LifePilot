package app.lifepilot.domain.plan;

import static app.lifepilot.domain.plan.SchedulePreview.Status.*;

import app.lifepilot.domain.plan.SchedulePreview.*;
import app.lifepilot.domain.plan.ScheduleRequest.Candidate;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Deterministic, read-only first-fit scheduling. All mutable state belongs to one preview. */
public final class ScheduleEngine {
    private final PriorityStrategy priorities;
    private final ConflictDetector detector = new ConflictDetector();

    public ScheduleEngine(PriorityStrategy priorities) {
        this.priorities = Objects.requireNonNull(priorities);
    }

    public SchedulePreview preview(ScheduleRequest request) {
        return new Run(request).build();
    }

    record Work(Candidate candidate, TimeConstraint.Ready time, int sequence) {
        String id() {
            return candidate.id();
        }

        Instant endBound() {
            return time.latestFinish().truncatedTo(ChronoUnit.MINUTES);
        }
    }

    private final class Run {
        private final ScheduleRequest request;
        private final DailyPlan day;
        private final Map<String, Decision> results = new LinkedHashMap<>();
        private final List<Work> pending = new ArrayList<>();
        private final Map<String, TimeSlot> anchors = new LinkedHashMap<>();
        private final Map<String, TimeSlot> holds = new LinkedHashMap<>();
        private final Map<String, String> previous = new HashMap<>();
        private final Map<String, Instant> nextStart = new HashMap<>();
        private final Set<String> existing = new HashSet<>();
        private FreeTime available;
        private int required, optional, flexiblePlaced, placed;

        Run(ScheduleRequest request) {
            this.request = request;
            day = request.baseline();
            available = FreeTime.from(request);
            for (var row : day.items()) {
                String key = Candidate.key(row.taskId());
                existing.add(key);
                if (row.start() != null) {
                    var slot = new TimeSlot(row.start(), row.end());
                    // Repeated rows of one existing task may bound steps on either side.
                    anchors.merge(
                            key,
                            slot,
                            (a, b) -> new TimeSlot(
                                    a.start().isBefore(b.start()) ? a.start() : b.start(),
                                    a.end().isAfter(b.end()) ? a.end() : b.end()));
                }
            }
        }

        SchedulePreview build() {
            collect();
            reserveAppointments();
            linkSteps();
            Instant first = available.slots().isEmpty()
                    ? request.context().reference()
                    : available.slots().getFirst().start();
            var order = priorities.order(first);
            while (!pending.isEmpty()) {
                var work = pending.stream()
                        .filter(w -> !previous.containsKey(w.id()) || results.containsKey(previous.get(w.id())))
                        .min(order)
                        .orElseThrow();
                pending.remove(work);
                allocate(work);
            }
            int remaining = available.minutes();
            var capacity = request.availability().confirmed()
                    ? Optional.of(new Capacity(remaining + flexiblePlaced, required, optional, remaining))
                    : Optional.<Capacity>empty();
            return new SchedulePreview(
                    request.context(),
                    day,
                    List.copyOf(results.values()),
                    capacity,
                    available.slots(),
                    request.unassignedText());
        }

        private void collect() {
            for (var item : request.candidates()) {
                if (item.state().closed()) skip(item, CLOSED);
                else if (item.deferred()) skip(item, DEFERRED);
                else if (existing.contains(item.id())) skip(item, ALREADY_PLANNED);
                else if (item.review() != null) review(item, item.review());
                else if (!day.day().equals(item.constraint().day())) skip(item, OTHER_DAY);
                else {
                    var resolved = item.constraint().resolve(request.context());
                    if (resolved instanceof TimeConstraint.NeedsReview error) {
                        review(item, error.reason());
                        continue;
                    }
                    var ready = (TimeConstraint.Ready) resolved;
                    pending.add(new Work(item, ready, pending.size()));
                    if (ready.fixed()) holds.put(item.id(), new TimeSlot(ready.earliestStart(), ready.latestFinish()));
                    else if (item.optional()) optional += ready.duration().minutes();
                    else required += ready.duration().minutes();
                }
            }
        }

        private void reserveAppointments() {
            // An appointment already rejected by the baseline must not block a valid neighbour.
            for (var work : pending) {
                if (!work.time().fixed()) continue;
                var item = work.candidate();
                String id = item.id();
                var slot = holds.get(id);
                var overlaps = detector.withBaseline(slot, day);
                if (!overlaps.isEmpty()) {
                    results.put(id, new Decision(item, FIXED_OVERLAP, null, null, overlaps));
                    holds.remove(id);
                } else if (request.availability().confirmed() && !available.contains(slot)) {
                    skip(item, OUTSIDE_AVAILABILITY);
                    holds.remove(id);
                }
            }
            var viable = new LinkedHashMap<>(holds);
            for (var work : pending) {
                var slot = viable.get(work.id());
                if (slot == null) continue;
                var overlaps = detector.withCandidates(work.id(), slot, viable);
                if (!overlaps.isEmpty()) {
                    results.put(work.id(), new Decision(work.candidate(), FIXED_OVERLAP, null, null, overlaps));
                    holds.remove(work.id());
                }
            }
            pending.removeIf(w -> results.containsKey(w.id()));
        }

        /** Only selected siblings form a chain. Skipped steps neither block nor consume time. */
        private void linkSteps() {
            Map<Long, String> last = new HashMap<>();
            Map<Long, Instant> next = new HashMap<>();
            for (var item : request.candidates()) {
                if (item.parentId() == null || item.state().closed() || item.deferred()) continue;
                String prior = last.put(item.parentId(), item.id());
                if (prior != null) previous.put(item.id(), prior);
            }
            for (var item : request.candidates().reversed()) {
                Long parent = item.parentId();
                if (parent == null || item.state().closed() || item.deferred()) continue;
                if (next.containsKey(parent)) nextStart.put(item.id(), next.get(parent));
                TimeSlot anchor = anchors.getOrDefault(item.id(), holds.get(item.id()));
                if (anchor != null) next.put(parent, anchor.start());
            }
        }

        private void allocate(Work work) {
            var candidate = work.candidate();
            var fixed = holds.remove(work.id());
            var prior = results.get(previous.get(work.id()));
            Instant from = work.time().earliestStart();
            Instant until = work.endBound();
            if (prior != null) {
                var slot = prior.status() == ALREADY_PLANNED
                        ? anchors.get(prior.candidate().id())
                        : prior.slot();
                if (slot == null && prior.status() != ORDERED) {
                    skip(candidate, PREDECESSOR);
                    return;
                }
                if (slot != null && slot.end().isAfter(from)) from = slot.end();
            }
            var limit = nextStart.get(work.id());
            if (limit != null && limit.isBefore(until)) until = limit;
            if (fixed != null && (from.isAfter(fixed.start()) || until.isBefore(fixed.end()))) {
                skip(candidate, PREDECESSOR);
                return;
            }
            if (!request.availability().confirmed()) {
                skip(candidate, ORDERED);
                return;
            }
            if (day.items().size() + placed >= 100) {
                skip(candidate, DAY_LIMIT);
                return;
            }
            var slot = fixed;
            if (slot == null) {
                // A fixed successor may still be waiting for a prerequisite.
                var free = available;
                for (var reserved : holds.values()) free = free.minus(reserved);
                var allowed = free.between(from, until);
                slot = allowed.firstFit(
                        work.time().duration().minutes(), request.context().zone());
                if (slot == null) {
                    if (allowed.slots().stream()
                            .anyMatch(gap ->
                                    gap.minutes() >= work.time().duration().minutes()))
                        review(candidate, TimeConstraint.Issue.REPEATED_LOCAL_TIME);
                    else skip(candidate, detector.unavailable(work, free, allowed, from, until));
                    return;
                }
                flexiblePlaced += slot.minutes();
            }
            placed++;
            available = available.minus(slot);
            results.put(work.id(), new Decision(candidate, SCHEDULED, slot, null, List.of()));
        }

        private void skip(Candidate item, Status status) {
            results.put(item.id(), new Decision(item, status, null, null, List.of()));
        }

        private void review(Candidate item, TimeConstraint.Issue issue) {
            results.put(item.id(), new Decision(item, REVIEW, null, issue, List.of()));
        }
    }
}
