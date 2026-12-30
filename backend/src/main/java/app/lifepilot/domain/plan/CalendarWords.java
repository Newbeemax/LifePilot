package app.lifepilot.domain.plan;

import static app.lifepilot.domain.plan.TimeConstraint.Issue.*;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.regex.Pattern;

/** Resolve calendar words against one workspace date, independent of the server time zone. */
final class CalendarWords {
    private static final String WEEKDAY =
            "(?:(?:下下|下|本|这)?(?:星期|礼拜|周)[一二三四五六日天]|(?:(?:this|next) )?(?:mon|tues|wednes|thurs|fri|satur|sun)day)";
    private static final String DATE = "(?:(?:\\d{4}年)?\\d{1,2}月\\d{1,2}[日号]?|\\d{4}-\\d{1,2}-\\d{1,2})";
    private static final Pattern DAYS = Pattern.compile(
            "大后天|后天|明天|明日|今天|今日|今早|今晚|明早|明晚|the day after tomorrow|tomorrow|today|tonight|" + WEEKDAY + "|" + DATE);
    private static final Pattern EXPLICIT = Pattern.compile("(?:(\\d{4})[-年])?(\\d{1,2})[-月](\\d{1,2})[日号]?");

    private final LocalDate today;

    CalendarWords(LocalDate today) {
        this.today = today;
    }

    LocalDate day(String phrase) {
        if (!DAYS.matcher(phrase).matches()) throw new PlanningContext.InvalidTime(INVALID_DATE);
        return switch (phrase) {
            case "今天", "今日", "今早", "今晚", "today", "tonight" -> today;
            case "明天", "明日", "明早", "明晚", "tomorrow" -> today.plusDays(1);
            case "后天", "the day after tomorrow" -> today.plusDays(2);
            case "大后天" -> today.plusDays(3);
            default -> explicitOrWeekday(phrase);
        };
    }

    private LocalDate explicitOrWeekday(String phrase) {
        var numeric = EXPLICIT.matcher(phrase);
        if (numeric.matches()) {
            try {
                int month = Integer.parseInt(numeric.group(2));
                int day = Integer.parseInt(numeric.group(3));
                if (numeric.group(1) != null) return LocalDate.of(Integer.parseInt(numeric.group(1)), month, day);
                int year = today.getYear();
                if (month == 1 && today.getMonthValue() == 12) year++;
                return LocalDate.of(year, month, day);
            } catch (DateTimeException ex) {
                throw new PlanningContext.InvalidTime(INVALID_DATE);
            }
        }
        String name = phrase.replaceFirst("^(?:this |next |下下|下|本|这)", "");
        DayOfWeek weekday =
                switch (name) {
                    case "monday" -> DayOfWeek.MONDAY;
                    case "tuesday" -> DayOfWeek.TUESDAY;
                    case "wednesday" -> DayOfWeek.WEDNESDAY;
                    case "thursday" -> DayOfWeek.THURSDAY;
                    case "friday" -> DayOfWeek.FRIDAY;
                    case "saturday" -> DayOfWeek.SATURDAY;
                    case "sunday" -> DayOfWeek.SUNDAY;
                    default ->
                        DayOfWeek.of(
                                1 + "一二三四五六日".indexOf(name.replace('天', '日').charAt(name.length() - 1)));
                };
        if (name.equals(phrase)) return today.with(TemporalAdjusters.nextOrSame(weekday));
        int weeks = phrase.startsWith("下下") ? 2 : phrase.startsWith("下") || phrase.startsWith("next ") ? 1 : 0;
        return today.with(DayOfWeek.MONDAY).plusWeeks(weeks).with(weekday);
    }

    record Deadline(LocalDate date, LocalTime clock, boolean review) {}

    /** Date-only boundaries remain suggestions until confirmed, including end-of-day wording. */
    Deadline deadline(String phrase) {
        String body = phrase.replaceFirst("^(?:最晚|截至|截止到?|不晚于|due(?: by)? |by |before |no later than )", "")
                .replaceFirst("(?:之|以)?前$", "")
                .strip();
        if (body.equals(phrase)) throw new PlanningContext.InvalidTime(AMBIGUOUS_DEADLINE);
        var match = DAYS.matcher(body);
        LocalDate date = null;
        String dayWord = null;
        if (match.find()) {
            dayWord = match.group();
            date = day(dayWord);
            body = (body.substring(0, match.start()) + " " + body.substring(match.end())).strip();
            if (match.find()) throw new PlanningContext.InvalidTime(AMBIGUOUS_DEADLINE);
        }
        if (body.isEmpty() || body.equals("end of") || body.equals("结束")) {
            if (date == null) throw new PlanningContext.InvalidTime(AMBIGUOUS_DEADLINE);
            boolean end = !body.isEmpty() || phrase.startsWith("by ") || phrase.startsWith("due ");
            return new Deadline(date, end ? LocalTime.of(23, 59) : LocalTime.MIDNIGHT, true);
        }
        try {
            var clock = ClockWords.read(body, dayWord);
            if (clock.end() != null) throw new PlanningContext.InvalidTime(AMBIGUOUS_DEADLINE);
            return new Deadline(date, clock.start(), false);
        } catch (PlanningContext.InvalidTime ex) {
            throw new PlanningContext.InvalidTime(AMBIGUOUS_DEADLINE);
        }
    }
}
