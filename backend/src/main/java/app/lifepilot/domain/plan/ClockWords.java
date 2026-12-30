package app.lifepilot.domain.plan;

import static app.lifepilot.domain.plan.TimeConstraint.Issue.*;

import java.time.*;
import java.util.regex.Pattern;

/** A shared meridiem may sit on either side of a range, e.g. 下午三点到四点 or 3 to 4 pm. */
record ClockWords(LocalTime start, LocalTime end) {
    private static final String DIGITS = "[零〇一二两三四五六七八九十0-9]{1,3}";
    private static final Pattern CLOCK = Pattern.compile(
            "(凌晨|早上|上午|中午|下午|傍晚|晚上)?(" + DIGITS + ")(?:[:：]([0-9]{2})|[点时時](半|一刻|三刻|" + DIGITS + "分?)?)?\\s*(am|pm)?");

    static ClockWords read(String value, String dayWord) {
        // The extractor separates 明早 and 九点. Carry only an explicit period in this item.
        String inherited =
                switch (dayWord == null ? "" : dayWord) {
                    case "今早", "明早" -> "上午";
                    case "今晚", "明晚", "tonight" -> "晚上";
                    default -> null;
                };
        String[] times = value.replaceAll("([ap])\\.?m\\.?", "$1m")
                .replaceFirst("^from ", "")
                .split("\\s*(?:到|至|[-–—~]|\\bto\\b|\\buntil\\b)\\s*", -1);
        if (times.length > 2) throw new PlanningContext.InvalidTime(AMBIGUOUS_TIME);
        var a = Face.parse(times[0]);
        if (times.length == 1) return new ClockWords(a.resolve(inherited), null);
        var b = Face.parse(times[1]);
        return new ClockWords(
                a.resolve(b.period == null ? inherited : b.period), b.resolve(a.period == null ? inherited : a.period));
    }

    private record Face(int hour, int minute, String period, boolean digital) {
        static Face parse(String text) {
            if (text.equals("noon")) return new Face(12, 0, "pm", true);
            if (text.equals("midnight")) return new Face(0, 0, null, true);
            var match = CLOCK.matcher(text);
            if (!match.matches() || (match.group(1) != null && match.group(5) != null))
                throw new PlanningContext.InvalidTime(INVALID_TIME);
            try {
                String part = match.group(4);
                int minute = match.group(3) != null
                        ? Integer.parseInt(match.group(3))
                        : part == null
                                ? 0
                                : switch (part) {
                                    case "半" -> 30;
                                    case "一刻" -> 15;
                                    case "三刻" -> 45;
                                    default ->
                                        MinuteWords.integer(
                                                part.replace("分", "").replaceFirst("^[零〇](?=.)", ""));
                                };
                return new Face(
                        MinuteWords.integer(match.group(2)),
                        minute,
                        match.group(1) == null ? match.group(5) : match.group(1),
                        match.group(3) != null);
            } catch (PlanningContext.InvalidTime ex) {
                throw new PlanningContext.InvalidTime(INVALID_TIME);
            }
        }

        LocalTime resolve(String inherited) {
            String marker = period == null && hour >= 1 && hour <= 12 ? inherited : period;
            int h = hour;
            if (marker != null) {
                if (hour == 0 || hour > 12) throw new PlanningContext.InvalidTime(INVALID_TIME);
                h = switch (marker) {
                    case "am", "凌晨", "上午", "早上" -> hour % 12;
                    case "中午" -> hour == 11 ? 11 : hour % 12 + 12;
                    default -> hour % 12 + 12;
                };
            } else if (!digital && hour >= 1 && hour <= 12) {
                throw new PlanningContext.InvalidTime(AMBIGUOUS_TIME);
            }
            try {
                return LocalTime.of(h, minute);
            } catch (DateTimeException ex) {
                throw new PlanningContext.InvalidTime(INVALID_TIME);
            }
        }
    }
}
