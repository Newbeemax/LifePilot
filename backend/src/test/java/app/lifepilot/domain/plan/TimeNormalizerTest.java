package app.lifepilot.domain.plan;

import static app.lifepilot.domain.plan.InterpretedNote.Kind.*;
import static org.assertj.core.api.Assertions.assertThat;

import app.lifepilot.domain.plan.InterpretedNote.*;
import app.lifepilot.domain.plan.TimeConstraint.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

class TimeNormalizerTest {
    private static final ZoneId ZONE = ZoneId.of("Australia/Melbourne");
    private static final PlanningContext CLOCK = clock("2026-12-30T21:00:00Z");
    private static final LocalDate NEW_YEAR = LocalDate.of(2027, 1, 1);

    private static PlanningContext clock(String when) {
        return new PlanningContext(Instant.parse(when), ZONE);
    }

    private static TimeNormalizer.Item one(PlanningContext context, Kind kind, String phrase) {
        var normalizer = new TimeNormalizer(context, context.today(), DayParts.defaults());
        return item(normalizer, null, Map.entry(kind, phrase));
    }

    @SafeVarargs
    private static TimeNormalizer.Item item(
            TimeNormalizer normalizer, Integer minutes, Map.Entry<Kind, String>... phrases) {
        String text = "📖 Study";
        var evidence = new ArrayList<Evidence>();
        for (var p : phrases) {
            int start = text.length() + 1;
            text += " " + p.getValue();
            evidence.add(new Evidence(p.getKey(), p.getValue(), start, text.length()));
        }
        var row = new Candidate(
                "p1",
                "Study",
                text,
                0,
                text.length(),
                evidence,
                minutes,
                minutes == null ? null : DurationEstimate.Source.USER,
                false,
                false,
                false,
                List.of());
        return normalizer
                .normalize(text, new InterpretedNote(List.of(row), false))
                .items()
                .getFirst();
    }

    private static void review(TimeNormalizer.Item item, Issue issue) {
        assertThat(item.resolution()).isEqualTo(new NeedsReview(item.constraint(), issue));
    }

    @ParameterizedTest
    @ValueSource(strings = {"明天", "Tomorrow", "周五", "星期五", "Friday", "this Friday", "2027-01-01", "1月1日", "2027年1月1号"})
    void yearBoundaryInWorkspaceZone(String date) {
        var result = (Ready) one(CLOCK, DATE, date).resolution();
        assertThat(result.day()).isEqualTo(NEW_YEAR);
        assertThat(result.fixed()).isFalse();
    }

    @Test
    void configurableWindowKeepsDeadlineAndUserEstimate() {
        var parts =
                new DayParts(Map.of(DayParts.Part.MORNING, new DayParts.Bounds(LocalTime.of(9, 15), LocalTime.NOON)));
        var normalizer = new TimeNormalizer(CLOCK, CLOCK.today(), parts);
        var result = item(
                normalizer,
                90,
                Map.entry(DATE, "明天"),
                Map.entry(WINDOW, "上午"),
                Map.entry(DURATION, "一个半小时"),
                Map.entry(DEADLINE, "上午十一点半前"));
        Ready ready = (Ready) result.resolution();
        assertThat(ready.day()).isEqualTo(NEW_YEAR);
        assertThat(ready.earliestStart().atZone(ZONE).toLocalTime()).isEqualTo(LocalTime.of(9, 15));
        assertThat(ready.latestFinish()).isEqualTo(ready.deadline()).isEqualTo(Instant.parse("2027-01-01T00:30:00Z"));
        assertThat(ready.duration().estimated()).isFalse();
        assertThat(ready.fixed()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"下午三点到四点", "from 3 to 4 pm", "15:00–16:00", "3 p.m. to 4 p.m.", "下午3点至下午4点"})
    void rangeIsFixedAndDurationDerived(String phrase) {
        var ready = (Ready) one(CLOCK, FIXED, phrase).resolution();
        assertThat(ready.fixed()).isTrue();
        assertThat(ready.earliestStart()).isEqualTo(Instant.parse("2026-12-31T04:00:00Z"));
        assertThat(ready.duration().minutes()).isEqualTo(60);
    }

    @Test
    void combinedDayWordsSupplyTheMissingPeriod() {
        var n = new TimeNormalizer(CLOCK, CLOCK.today(), DayParts.defaults());
        var evening = item(n, 60, Map.entry(DATE, "明晚"), Map.entry(FIXED, "七点零五分"), Map.entry(DURATION, "一个小时"));
        assertThat(evening.constraint().fixedStart()).isEqualTo(NEW_YEAR.atTime(19, 5));
        assertThat(evening.resolution()).isInstanceOf(Ready.class);
        var morning = one(CLOCK, DEADLINE, "明早九点前");
        assertThat(morning.constraint().deadline()).isEqualTo(NEW_YEAR.atTime(9, 0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"within two hours", "两小时以内"})
    void relativeDeadlineIsAnUpperBound(String phrase) {
        var r = (Ready) one(CLOCK, DEADLINE, phrase).resolution();
        assertThat(r.deadline()).isEqualTo(CLOCK.reference().plusSeconds(7200));
        assertThat(r.fixed()).isFalse();
        assertThat(r.duration().source()).isEqualTo(DurationEstimate.Source.DEFAULT);
    }

    @Test
    void ambiguousDeadlineBoundariesRequireConfirmation() {
        var before = one(CLOCK, DEADLINE, "周五之前");
        var end = one(CLOCK, DEADLINE, "by end of Friday");
        review(before, Issue.AMBIGUOUS_DEADLINE);
        review(end, Issue.AMBIGUOUS_DEADLINE);
        assertThat(before.constraint().deadline()).isEqualTo(NEW_YEAR.atStartOfDay());
        assertThat(end.constraint().deadline()).isEqualTo(NEW_YEAR.atTime(23, 59));
        review(one(CLOCK, DEADLINE, "明天下午前"), Issue.AMBIGUOUS_DEADLINE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"两小时后", "in two hours", "120 minutes later", "after 2 hrs", "2小时之后"})
    void delayCrossesYearAndIsNotAWorkEstimate(String phrase) {
        var result = one(clock("2026-12-31T12:30:00Z"), RELATIVE, phrase);
        assertThat(result.constraint().fixedStart()).isEqualTo(NEW_YEAR.atTime(1, 30));
        assertThat(result.constraint().duration()).isNull();
        review(result, Issue.MISSING_DURATION);
    }

    @Test
    void explicitAndElapsedTimesObeyDifferentDstRules() {
        var spring = clock("2026-10-03T15:30:00Z");
        var autumn = clock("2026-04-04T13:30:00Z");
        review(one(spring, FIXED, "02:30"), Issue.MISSING_LOCAL_TIME);
        review(one(autumn, FIXED, "02:30"), Issue.REPEATED_LOCAL_TIME);
        var result = item(
                new TimeNormalizer(spring, spring.today(), DayParts.defaults()),
                30,
                Map.entry(RELATIVE, "in two hours"),
                Map.entry(DURATION, "半小时"));
        assertThat(result.constraint().fixedStart().toLocalTime()).isEqualTo(LocalTime.of(4, 30));
        assertThat(((Ready) result.resolution()).earliestStart())
                .isEqualTo(spring.reference().plusSeconds(7200));
    }

    @Test
    void invalidDatesPastStartsAndCrossDayBookingsStayUnscheduled() {
        review(one(CLOCK, DATE, "2027-02-29"), Issue.INVALID_DATE);
        review(one(CLOCK, DATE, "2027-01-07"), Issue.OUTSIDE_HORIZON);
        review(one(CLOCK, FIXED, "23:30-00:30"), Issue.OVERNIGHT);
        review(one(CLOCK, FIXED, "07:00"), Issue.PAST_START);
        review(one(CLOCK, FIXED, "25:10"), Issue.INVALID_TIME);
        review(one(CLOCK, FIXED, "三点"), Issue.AMBIGUOUS_TIME);
        review(one(CLOCK, FIXED, "15:00"), Issue.MISSING_DURATION);
        review(one(CLOCK, WINDOW, "dawn-ish"), Issue.AMBIGUOUS_TIME);
    }

    @Test
    void contradictorySignalsAndFalseDurationsCannotReserveTime() {
        var n = new TimeNormalizer(CLOCK, NEW_YEAR, DayParts.defaults());
        review(item(n, 30, Map.entry(DURATION, "两小时")), Issue.DURATION_MISMATCH);
        review(item(n, 30), Issue.UNVERIFIED_EVIDENCE);
        review(item(n, 1, Map.entry(DURATION, "0.5 minutes")), Issue.INVALID_DURATION);
        review(item(n, 1440, Map.entry(DURATION, "24 hours")), Issue.INVALID_DURATION);
        review(item(n, null, Map.entry(DATE, "明天"), Map.entry(DATE, "后天")), Issue.AMBIGUOUS_TIME);
        review(item(n, null, Map.entry(FIXED, "15:00-16:00"), Map.entry(DEADLINE, "下午三点半前")), Issue.DEADLINE_CONFLICT);
        assertThat(item(n, null, Map.entry(WINDOW, "morning")).constraint().day())
                .isEqualTo(NEW_YEAR);
    }

    @Test
    void forgedQuoteIsIsolatedAndDuplicateTitlesRemainSeparate() {
        var first = new Candidate(
                "p1",
                "Read",
                "今天",
                0,
                2,
                List.of(new Evidence(DATE, "明天", 0, 2)),
                null,
                null,
                false,
                false,
                false,
                List.of());
        var second = new Candidate(
                "p2",
                "Read",
                "明天",
                3,
                5,
                List.of(new Evidence(DATE, "明天", 3, 5)),
                25,
                DurationEstimate.Source.MODEL,
                false,
                false,
                false,
                List.of());
        var preview = new TimeNormalizer(CLOCK, CLOCK.today(), DayParts.defaults())
                .normalize("今天，明天…", new InterpretedNote(List.of(first, second), true));
        assertThat(preview.unassignedText()).isTrue();
        review(preview.items().getFirst(), Issue.UNVERIFIED_EVIDENCE);
        Ready ready = (Ready) preview.items().getLast().resolution();
        assertThat(ready.day()).isEqualTo(NEW_YEAR);
        assertThat(ready.duration().source()).isEqualTo(DurationEstimate.Source.MODEL);
    }
}
