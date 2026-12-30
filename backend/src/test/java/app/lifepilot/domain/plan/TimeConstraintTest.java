package app.lifepilot.domain.plan;

import static app.lifepilot.domain.plan.TimeConstraint.*;
import static org.assertj.core.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class TimeConstraintTest {
    private static final ZoneId ZONE = ZoneId.of("Australia/Melbourne");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 31);
    private static final PlanningContext CLOCK = new PlanningContext(Instant.parse("2026-12-29T23:00:00Z"), ZONE);

    private static void blocked(TimeConstraint input, Issue reason) {
        assertThat(input.resolve(CLOCK)).isEqualTo(new NeedsReview(input, reason));
    }

    private static TimeConstraint event(LocalDateTime start, LocalDateTime end, DurationEstimate duration) {
        return new TimeConstraint(DAY, start, end, null, null, duration, false);
    }

    @Test
    void clockIsWorkspaceRelativeAndHorizonIncludesExactlySevenDays() {
        assertThat(CLOCK.today()).isEqualTo(DAY.minusDays(1));
        assertThat(CLOCK.includes(DAY.minusDays(2))).isFalse();
        assertThat(CLOCK.includes(DAY.plusDays(5))).isTrue();
        assertThat(CLOCK.includes(DAY.plusDays(6))).isFalse();
        assertThat(CLOCK.needsRefresh(CLOCK.reference(), ZONE)).isFalse();
        assertThat(CLOCK.needsRefresh(CLOCK.reference(), ZoneOffset.UTC)).isTrue();
        assertThat(CLOCK.needsRefresh(DAY.atStartOfDay(ZONE).toInstant(), ZONE)).isTrue();
        blocked(new TimeConstraint(DAY.plusDays(6), null, null, null, null, null, false), Issue.OUTSIDE_HORIZON);
    }

    @Test
    void elapsedHoursCrossSpringForwardAndYearBoundary() {
        var clock = new PlanningContext(Instant.parse("2026-10-03T15:30:00Z"), ZONE);
        assertThat(clock.afterMinutes(120).toLocalTime()).isEqualTo(LocalTime.of(4, 30));
        assertThat(new PlanningContext(DAY.atTime(23, 30).atZone(ZONE).toInstant(), ZONE)
                        .afterMinutes(90)
                        .toLocalDateTime())
                .isEqualTo(LocalDateTime.of(2027, 1, 1, 1, 0));
    }

    @Test
    void deadlineIsNotAStartTimeAndWindowSurvives() {
        var duration = DurationEstimate.choose(120, 30);
        var task = new TimeConstraint(
                DAY, null, null, new Window(DAY.atTime(9, 0), DAY.atTime(18, 0)), DAY.atTime(17, 0), duration, false);
        var ready = (Ready) task.resolve(CLOCK);
        assertThat(ready.earliestStart()).isEqualTo(Instant.parse("2026-12-30T22:00:00Z"));
        assertThat(ready.latestFinish())
                .isEqualTo(Instant.parse("2026-12-31T06:00:00Z"))
                .isEqualTo(ready.deadline());
        assertThat(ready.duration().minutes()).isEqualTo(120);
        assertThat(ready.duration().estimated()).isFalse();
        assertThat(ready.fixed()).isFalse();
    }

    @Test
    void estimatePrecedenceAndBounds() {
        assertThat(DurationEstimate.choose(null, 90).source()).isEqualTo(DurationEstimate.Source.MODEL);
        assertThat(DurationEstimate.choose(null, null))
                .isEqualTo(new DurationEstimate(30, DurationEstimate.Source.DEFAULT));
        assertThatIllegalArgumentException().isThrownBy(() -> DurationEstimate.choose(0, 30));
        assertThatIllegalArgumentException().isThrownBy(() -> DurationEstimate.choose(null, 1440));
        assertThat(DurationEstimate.choose(1439, null).minutes()).isEqualTo(1439);
    }

    @Test
    void fixedAnchorsDoNotAcquireAnInventedEnd() {
        var start = DAY.atTime(15, 0);
        var end = DAY.atTime(16, 0);
        blocked(event(start, null, null), Issue.MISSING_DURATION);
        blocked(event(start, null, DurationEstimate.choose(null, 45)), Issue.MISSING_DURATION);
        blocked(event(null, end, null), Issue.MISSING_START);
        blocked(event(start, end, DurationEstimate.choose(45, null)), Issue.DURATION_MISMATCH);
        blocked(event(start, end.plusDays(1), null), Issue.OVERNIGHT);
        blocked(event(start, start, null), Issue.INVALID_INTERVAL);
        blocked(event(start.plusSeconds(1), end, null), Issue.SUBMINUTE_TIME);
        blocked(event(DAY.atTime(23, 30), null, DurationEstimate.choose(60, null)), Issue.OVERNIGHT);
        var ready =
                (Ready) event(start, null, DurationEstimate.choose(60, null)).resolve(CLOCK);
        assertThat(ready.fixed()).isTrue();
        assertThat(ready.latestFinish()).isEqualTo(end.atZone(ZONE).toInstant());
        assertThat(event(start, end, null).resolve(CLOCK)).isEqualTo(ready);
    }

    @Test
    void tentativeAndContradictoryItemsReserveNothing() {
        var start = DAY.atTime(15, 0);
        var end = DAY.atTime(16, 0);
        blocked(new TimeConstraint(DAY, start, end, null, null, null, true), Issue.TENTATIVE);
        blocked(new TimeConstraint(DAY, start, end, null, end.minusMinutes(1), null, false), Issue.DEADLINE_CONFLICT);
        blocked(
                new TimeConstraint(DAY, start, end, new Window(start.plusMinutes(1), end), null, null, false),
                Issue.OUTSIDE_WINDOW);
        blocked(
                new TimeConstraint(
                        DAY, null, null, new Window(start, end), null, DurationEstimate.choose(61, null), false),
                Issue.INSUFFICIENT_TIME);
        assertThat(new TimeConstraint(DAY, start, end, null, end, null, false).resolve(CLOCK))
                .isInstanceOf(Ready.class);
    }

    @Test
    void todayRoundsUpRatherThanBookingElapsedTime() {
        var clock = new PlanningContext(CLOCK.reference().plusMillis(1), ZONE);
        var day = clock.today();
        var flexible = new TimeConstraint(day, null, null, null, null, null, false);
        assertThat(((Ready) flexible.resolve(clock)).earliestStart())
                .isEqualTo(CLOCK.reference().plusSeconds(60));
        var past = new TimeConstraint(day, day.atTime(10, 0), day.atTime(11, 0), null, null, null, false);
        assertThat(past.resolve(clock)).isEqualTo(new NeedsReview(past, Issue.PAST_START));
    }

    @Test
    void skippedAndRepeatedMinutesHaveDifferentClarificationReasons() {
        for (int month : new int[] {4, 10}) {
            var day = LocalDate.of(2026, month, month == 4 ? 5 : 4);
            var clock = new PlanningContext(day.atStartOfDay(ZONE).toInstant(), ZONE);
            var task = new TimeConstraint(day, null, null, null, day.atTime(2, 15), null, false);
            assertThat(task.resolve(clock))
                    .isEqualTo(
                            new NeedsReview(task, month == 4 ? Issue.REPEATED_LOCAL_TIME : Issue.MISSING_LOCAL_TIME));
        }
    }
}
