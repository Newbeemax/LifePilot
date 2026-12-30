package app.lifepilot.domain.plan;

import static app.lifepilot.domain.plan.InterpretedNote.Kind.*;
import static app.lifepilot.domain.plan.TimeConstraint.Issue.*;

import app.lifepilot.domain.plan.InterpretedNote.Candidate;
import app.lifepilot.domain.plan.InterpretedNote.Kind;
import app.lifepilot.domain.plan.TimeConstraint.*;
import java.time.*;
import java.util.*;

/** Pure preview transformation. Each item uses the same clock, but never inherits another item's date. */
public final class TimeNormalizer {
    private final PlanningContext context;
    private final LocalDate selected;
    private final DayParts periods;
    private final CalendarWords calendar;

    public TimeNormalizer(PlanningContext context, LocalDate selected, DayParts periods) {
        this.context = Objects.requireNonNull(context);
        this.selected = Objects.requireNonNull(selected);
        this.periods = Objects.requireNonNull(periods);
        calendar = new CalendarWords(context.today());
    }

    public record Item(Candidate original, TimeConstraint constraint, Resolution resolution) {}

    public record Preview(List<Item> items, boolean unassignedText) {
        public Preview {
            items = List.copyOf(items);
        }
    }

    public Preview normalize(String note, InterpretedNote batch) {
        if (note == null || note.isBlank() || note.length() > 1000) throw new IllegalArgumentException("Invalid note");
        List<Item> results = new ArrayList<>();
        int cursor = 0;
        for (Candidate row : batch.items()) {
            if (!("p" + (results.size() + 1)).equals(row.id()) || !row.verified(note, cursor)) {
                results.add(blocked(row, UNVERIFIED_EVIDENCE));
                continue;
            }
            cursor = row.sourceEnd();
            try {
                results.add(convert(row));
            } catch (PlanningContext.InvalidTime ex) {
                results.add(blocked(row, ex.issue));
            }
        }
        return new Preview(results, batch.unassignedText());
    }

    private Item blocked(Candidate row, Issue reason) {
        var empty = new TimeConstraint(selected, null, null, null, null, null, row.tentative());
        return new Item(row, empty, new NeedsReview(empty, reason));
    }

    private Item convert(Candidate row) {
        var words = new EnumMap<Kind, String>(Kind.class);
        for (var quote : row.timeEvidence()) {
            String phrase = quote.phrase().strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            if (words.putIfAbsent(quote.kind(), phrase) != null
                    && quote.kind() != FLEXIBLE
                    && quote.kind() != Kind.TENTATIVE) throw new PlanningContext.InvalidTime(AMBIGUOUS_TIME);
        }
        if (row.tentative() != words.containsKey(Kind.TENTATIVE) || row.optional() != words.containsKey(FLEXIBLE))
            throw new PlanningContext.InvalidTime(UNVERIFIED_EVIDENCE);
        String date = words.get(DATE);
        LocalDate day = date == null ? null : calendar.day(date);
        String window = words.get(WINDOW);
        if (date != null && Set.of("今早", "明早", "今晚", "明晚", "tonight").contains(date)) {
            if (window != null) throw new PlanningContext.InvalidTime(AMBIGUOUS_TIME);
            window = date;
        }
        LocalDateTime start = null, end = null, due = null;
        boolean vagueDeadline = false;
        if (words.containsKey(RELATIVE)) {
            if (words.containsKey(FIXED)) throw new PlanningContext.InvalidTime(AMBIGUOUS_TIME);
            String delay = words.get(RELATIVE);
            if (delay.startsWith("within ") || delay.endsWith("内"))
                throw new PlanningContext.InvalidTime(AMBIGUOUS_TIME);
            start = after(delay);
            if (day != null && !day.equals(start.toLocalDate())) throw new PlanningContext.InvalidTime(DIFFERENT_DAY);
            day = start.toLocalDate();
        }
        if (words.containsKey(DEADLINE)) {
            var phrase = words.get(DEADLINE);
            if (phrase.startsWith("within ") || phrase.endsWith("内")) {
                due = after(phrase);
                if (day == null) day = due.toLocalDate();
            } else {
                var boundary = calendar.deadline(phrase);
                if (day == null) day = boundary.date();
                var dueDay = boundary.date() != null ? boundary.date() : day == null ? selected : day;
                due = dueDay.atTime(boundary.clock());
                vagueDeadline = boundary.review();
            }
        }
        if (day == null) day = selected;
        if (words.containsKey(FIXED)) {
            var clock = ClockWords.read(words.get(FIXED), date);
            start = day.atTime(clock.start());
            if (clock.end() != null) end = day.atTime(clock.end());
        }

        var constraint = new TimeConstraint(
                day,
                start,
                end,
                window == null ? null : periods.on(day, window),
                due,
                duration(row, words.get(DURATION)),
                row.tentative());
        Issue reason = review(row, constraint, vagueDeadline);
        return new Item(
                row, constraint, reason == null ? constraint.resolve(context) : new NeedsReview(constraint, reason));
    }

    private LocalDateTime after(String phrase) {
        return context.afterMinutes(MinuteWords.parse(phrase, true)).toLocalDateTime();
    }

    private DurationEstimate duration(Candidate row, String phrase) {
        if (phrase != null) {
            int minutes = MinuteWords.parse(phrase, false);
            if (row.durationSource() != DurationEstimate.Source.USER || !Objects.equals(row.durationMinutes(), minutes))
                throw new PlanningContext.InvalidTime(DURATION_MISMATCH);
            return DurationEstimate.choose(minutes, null);
        }
        var source = row.durationSource();
        Integer value = row.durationMinutes();
        if (source == null && value == null) return null;
        if (source == DurationEstimate.Source.USER) throw new PlanningContext.InvalidTime(UNVERIFIED_EVIDENCE);
        if (source == null
                || value == null
                || value < 1
                || value > 1439
                || (source == DurationEstimate.Source.DEFAULT && value != 30))
            throw new PlanningContext.InvalidTime(INVALID_DURATION);
        return new DurationEstimate(value, source);
    }

    /** Diagnostics may tighten eligibility but can never override local checks or force a booking. */
    private Issue review(Candidate row, TimeConstraint value, boolean vagueDeadline) {
        if (row.issues().contains("UNVERIFIED_TIME") || row.issues().contains("CHECK_SOURCE"))
            return UNVERIFIED_EVIDENCE;
        if (value.tentative()) return Issue.TENTATIVE;
        if (value.fixedEnd() != null && value.fixedEnd().isBefore(value.fixedStart())) return OVERNIGHT;
        if (vagueDeadline) return AMBIGUOUS_DEADLINE;
        if (row.issues().contains("MISSING_DURATION")) return MISSING_DURATION;
        if (row.issues().contains("INVALID_DURATION") || row.issues().contains("AMBIGUOUS_DURATION"))
            return INVALID_DURATION;
        if (row.issues().contains("CHECK_DEADLINE")) return AMBIGUOUS_DEADLINE;
        if (row.needsClarification() || !row.issues().isEmpty()) return AMBIGUOUS_TIME;
        return null;
    }
}
