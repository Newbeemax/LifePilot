package app.lifepilot.domain.plan;

import static app.lifepilot.domain.plan.SchedulePreview.Status.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import app.lifepilot.domain.plan.SchedulePreview.*;
import app.lifepilot.domain.plan.ScheduleRequest.*;
import app.lifepilot.domain.plan.TimeConstraint.Window;
import app.lifepilot.domain.task.Task;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ScheduleEngineTest {
    private static final ZoneId ZONE = ZoneId.of("Australia/Melbourne");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 31);
    private static final PlanningContext CLOCK = new PlanningContext(at(8, 0), ZONE);
    private static final DailyPlan EMPTY = new DailyPlan(DAY, 4, List.of());
    private static final ScheduleEngine ENGINE = new ScheduleEngine(new PriorityStrategy(Duration.ofHours(2)));

    private static Instant at(int hour, int minute) {
        return DAY.atTime(hour, minute).atZone(ZONE).toInstant();
    }

    private static Window window(int a, int b) {
        return new Window(DAY.atTime(a / 100, a % 100), DAY.atTime(b / 100, b % 100));
    }

    private static Availability open(Window... windows) {
        return new Availability(true, List.of(windows), List.of());
    }

    private static Candidate task(String id, int minutes) {
        return flexible(id, minutes, null, null, null, false);
    }

    private static Candidate flexible(
            String id, int minutes, Integer priority, Window window, LocalDateTime due, boolean optional) {
        var constraint =
                new TimeConstraint(DAY, null, null, window, due, DurationEstimate.choose(minutes, null), false);
        return new Candidate(id, null, null, Task.State.PENDING, false, priority, optional, constraint, null);
    }

    private static Candidate fixed(String id, int a, int b) {
        var bounds = window(a, b);
        var constraint = new TimeConstraint(DAY, bounds.start(), bounds.end(), null, null, null, false);
        return new Candidate(id, null, null, Task.State.PENDING, false, null, false, constraint, null);
    }

    private static Candidate step(long id, Task.State state, boolean deferred, Candidate input) {
        var task = new Task(id, new Task.Fields("Step", input.priority(), null), state, 99L);
        return Candidate.existing(task, input.constraint(), deferred, input.optional());
    }

    private static SchedulePreview preview(DailyPlan day, Availability hours, Candidate... candidates) {
        return ENGINE.preview(new ScheduleRequest(CLOCK, day, hours, List.of(candidates), false));
    }

    private static Decision find(SchedulePreview result, String id) {
        return result.decisions().stream()
                .filter(d -> d.candidate().id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static DailyPlan meeting() {
        return new DailyPlan(DAY, 7, List.of(new DailyPlan.Entry(7, at(15, 0), at(16, 0), true)));
    }

    @Test
    void unconfirmedHoursProduceOnlyAnOrderedListAndTentativeStaysUnreserved() {
        var later = new Candidate(
                "maybe",
                null,
                null,
                Task.State.PENDING,
                false,
                null,
                false,
                new TimeConstraint(DAY, null, null, window(1400, 1800), null, null, true),
                null);
        var result = preview(EMPTY, Availability.unknown(), task("read", 30), later, fixed("meeting", 1100, 1200));
        assertThat(result.capacity()).isEmpty();
        assertThat(result.decisions()).allMatch(d -> d.slot() == null);
        assertThat(find(result, "maybe").issue()).isEqualTo(TimeConstraint.Issue.TENTATIVE);
        assertThat(result.decisions().stream()
                        .filter(d -> d.status() == ORDERED)
                        .map(d -> d.candidate().id()))
                .containsExactly("meeting", "read");
        var zero = preview(EMPTY, open(), task("read", 30));
        assertThat(zero.capacity().orElseThrow().shortfallMinutes()).isEqualTo(30);
        assertThat(find(zero, "read").status()).isEqualTo(OVER_CAPACITY);
    }

    @Test
    void contiguousCapacityShortfallHasTwoChoicesAndDoesNotChangeEitherTask() {
        var result = preview(EMPTY, open(window(900, 1030)), task("develop", 80), task("organize", 40));
        assertThat(result.capacity().orElseThrow().shortfallMinutes()).isEqualTo(30);
        assertThat(find(result, "develop").slot()).isEqualTo(new TimeSlot(at(9, 0), at(10, 20)));
        assertThat(find(result, "organize").slot()).isNull();
        assertThat(find(result, "organize").actions()).contains(Action.DEFER, Action.REDUCE_SCOPE);
        assertThat(result.scopeOptions()).containsExactly(new ScopeOption("develop", 80, 50, "organize"));
        assertThat(result.remaining()).containsExactly(new TimeSlot(at(10, 20), at(10, 30)));
        assertThat(result.baseline()).isSameAs(EMPTY);
    }

    @Test
    void distinguishesFragmentationWindowAndDeadlineWithoutSplitting() {
        var hours = open(window(900, 945), window(1100, 1145));
        var result = preview(
                EMPTY,
                hours,
                task("large", 60),
                flexible("early", 60, null, window(900, 1100), null, false),
                flexible("due", 60, null, null, DAY.atTime(10, 0), false));
        assertThat(find(result, "large").status()).isEqualTo(FRAGMENTED);
        assertThat(find(result, "early").status()).isEqualTo(WINDOW_TOO_SHORT);
        assertThat(find(result, "due").status()).isEqualTo(DEADLINE);
        assertThat(result.capacity().orElseThrow().remainingMinutes()).isEqualTo(90);
        assertThat(preview(EMPTY, hours, task("large", 60))
                        .capacity()
                        .orElseThrow()
                        .shortfallMinutes())
                .isZero();
    }

    @Test
    void lockedMeetingWinsAndHalfOpenEdgesDoNotConflict() {
        var day = meeting();
        var result = preview(
                day,
                open(window(1400, 1800)),
                fixed("late", 1530, 1630),
                fixed("before", 1400, 1500),
                fixed("after", 1600, 1630),
                task("new", 30));
        assertThat(find(result, "late").conflicts())
                .containsExactly(new Overlap("task:7", new TimeSlot(at(15, 30), at(16, 0))));
        assertThat(find(result, "before").status()).isEqualTo(SCHEDULED);
        assertThat(find(result, "after").status()).isEqualTo(SCHEDULED);
        assertThat(find(result, "new").slot().start()).isEqualTo(at(16, 30));
        assertThat(result.capacity().orElseThrow()).isEqualTo(new Capacity(90, 30, 0, 60));
        assertThat(result.baseline()).isSameAs(day);
        assertThat(day.revision()).isEqualTo(7);
    }

    @Test
    void neitherOfTwoNewOverlappingAppointmentsWinsByInputOrder() {
        var result = preview(
                EMPTY, open(window(900, 1200)), fixed("a", 900, 1000), fixed("b", 930, 1030), fixed("c", 1100, 1230));
        assertThat(find(result, "a").status()).isEqualTo(FIXED_OVERLAP);
        assertThat(find(result, "b").conflicts().getFirst().otherId()).isEqualTo("a");
        assertThat(find(result, "c").status()).isEqualTo(OUTSIDE_AVAILABILITY);
        assertThat(result.capacity().orElseThrow().remainingMinutes()).isEqualTo(180);
    }

    @Test
    void mergesAvailabilityAndExclusionsBeforeRoundingReferenceUp() {
        var clock = new PlanningContext(at(9, 0).plusSeconds(1), ZONE);
        var hours = new Availability(
                true,
                List.of(window(1000, 1100), window(800, 1000), window(930, 1030)),
                List.of(window(940, 1000), window(950, 1015)));
        var result = ENGINE.preview(new ScheduleRequest(clock, EMPTY, hours, List.of(task("a", 40)), false));
        assertThat(find(result, "a").slot()).isEqualTo(new TimeSlot(at(10, 15), at(10, 55)));
        assertThat(result.capacity().orElseThrow()).isEqualTo(new Capacity(84, 40, 0, 44));
    }

    @Test
    void closedAndDeferredStepsDropOutButPriorityCannotReorderRemainingSiblings() {
        var result = preview(
                EMPTY,
                open(window(900, 1200)),
                step(1, Task.State.COMPLETED, false, task("a", 30)),
                step(2, Task.State.PENDING, true, task("b", 30)),
                step(3, Task.State.ACTIVE, false, task("c", 30)),
                step(4, Task.State.PENDING, false, flexible("d", 30, 3, null, DAY.atTime(10, 0), false)));
        assertThat(find(result, "task:1").status()).isEqualTo(CLOSED);
        assertThat(find(result, "task:2").status()).isEqualTo(DEFERRED);
        assertThat(find(result, "task:3").slot().start()).isEqualTo(at(9, 0));
        assertThat(find(result, "task:4").slot().start()).isEqualTo(at(9, 30));
        assertThat(result.capacity().orElseThrow().requiredMinutes()).isEqualTo(60);
        assertThat(result.decisions()).hasSize(4);
    }

    @Test
    void cannotBackfillBeforeAPlacedOrAlreadyPlannedStep() {
        var result = preview(
                meeting(),
                open(window(900, 1700)),
                step(7, Task.State.ACTIVE, false, task("same", 30)),
                step(8, Task.State.PENDING, false, task("big", 80)),
                step(9, Task.State.PENDING, false, task("small", 15)));
        assertThat(find(result, "task:7").status()).isEqualTo(ALREADY_PLANNED);
        assertThat(find(result, "task:8").slot()).isNull();
        assertThat(find(result, "task:9").status()).isEqualTo(PREDECESSOR);
        assertThat(result.capacity().orElseThrow().remainingMinutes()).isEqualTo(420);
    }

    @Test
    void fixedSuccessorIsHeldUntilItsPredecessorFits() {
        var result = preview(
                EMPTY,
                open(window(900, 1200)),
                step(1, Task.State.PENDING, false, task("first", 60)),
                step(2, Task.State.PENDING, false, fixed("second", 1000, 1100)),
                flexible("urgent", 90, 3, null, null, false));
        assertThat(find(result, "urgent").status()).isEqualTo(FRAGMENTED);
        assertThat(find(result, "task:1").slot().start()).isEqualTo(at(9, 0));
        assertThat(find(result, "task:2").slot().start()).isEqualTo(at(10, 0));
    }

    @Test
    void stablePriorityBucketsAndOptionalDemand() {
        var request = new ScheduleRequest(
                CLOCK,
                EMPTY,
                open(window(900, 1100)),
                List.of(
                        flexible("extra", 60, 3, null, DAY.atTime(10, 0), true),
                        task("one", 15),
                        task("two", 15),
                        flexible("window", 15, null, window(900, 1200), null, false),
                        flexible("manual", 15, 3, null, null, false),
                        flexible("due", 15, 1, null, DAY.atTime(10, 45), false)),
                false);
        var result = ENGINE.preview(request);
        assertThat(result).isEqualTo(ENGINE.preview(request));
        assertThat(result.decisions())
                .extracting(d -> d.candidate().id())
                .containsExactly("due", "manual", "window", "one", "two", "extra");
        assertThat(result.capacity().orElseThrow()).isEqualTo(new Capacity(120, 75, 60, 45));
        assertThat(result.capacity().orElseThrow().shortfallMinutes()).isZero();
    }

    @Test
    void dailyLimitIncludesUntimedHistoryAndDuplicateCandidatesAreInvalid() {
        var items = new ArrayList<DailyPlan.Entry>();
        for (int i = 1; i <= 99; i++) items.add(new DailyPlan.Entry(i, null, null, false));
        var result = preview(new DailyPlan(DAY, 1, items), open(window(900, 1100)), task("ok", 15), task("limit", 10));
        assertThat(find(result, "limit").status()).isEqualTo(DAY_LIMIT);
        assertThatIllegalArgumentException().isThrownBy(() -> preview(EMPTY, open(), task("a", 5), task("a", 10)));
    }

    @Test
    void repeatedDstEndpointIsNotReportedAsFragmentation() {
        var day = LocalDate.of(2026, 4, 5);
        var context = new PlanningContext(day.atStartOfDay(ZONE).toInstant(), ZONE);
        var available = open(new Window(day.atTime(1, 55), day.atTime(3, 5)));
        var time = new TimeConstraint(day, null, null, null, null, DurationEstimate.choose(30, null), false);
        var item = new Candidate("read", null, null, Task.State.PENDING, false, null, false, time, null);
        var result = ENGINE.preview(
                new ScheduleRequest(context, new DailyPlan(day, 0, List.of()), available, List.of(item), false));
        assertThat(find(result, "read").issue()).isEqualTo(TimeConstraint.Issue.REPEATED_LOCAL_TIME);
        assertThat(find(result, "read").slot()).isNull();
    }

    @Test
    void generatedDaysConserveMinutesAndNeverModifyBaselineOrSplitWork() {
        var random = new Random(19);
        for (int trial = 0; trial < 100; trial++) {
            var items = new ArrayList<Candidate>();
            for (int i = 0; i < 15; i++)
                items.add(flexible(
                        "item" + i,
                        1 + random.nextInt(100),
                        1 + random.nextInt(3),
                        random.nextBoolean() ? window(900, 1200) : null,
                        null,
                        random.nextBoolean()));
            var hours = new Availability(true, List.of(window(900, 1700)), List.of(window(1200, 1300)));
            var result = ENGINE.preview(new ScheduleRequest(CLOCK, meeting(), hours, items, false));
            assertThat(result.decisions()).hasSize(items.size());
            var occupied = new ArrayList<>(result.baseline().items());
            occupied.add(new DailyPlan.Entry(100, at(12, 0), at(13, 0), false));
            int used = 0;
            for (var decision : result.decisions()) {
                var slot = decision.slot();
                if (slot == null) continue;
                assertThat(slot.minutes())
                        .isEqualTo(decision.candidate().constraint().duration().minutes());
                assertThat(slot.start()).isAfterOrEqualTo(at(9, 0));
                assertThat(slot.end())
                        .isBeforeOrEqualTo(at(decision.candidate().constraint().window() == null ? 17 : 12, 0));
                occupied.add(new DailyPlan.Entry(100 + occupied.size(), slot.start(), slot.end(), true));
                used += slot.minutes();
            }
            // Independent check against the existing daily-plan overlap invariant.
            assertThat(new DailyPlan(DAY, 7, occupied).items()).hasSize(occupied.size());
            assertThat(used + result.capacity().orElseThrow().remainingMinutes())
                    .isEqualTo(360);
        }
    }
}
