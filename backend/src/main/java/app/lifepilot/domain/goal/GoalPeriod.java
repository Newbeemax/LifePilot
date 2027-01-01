package app.lifepilot.domain.goal;

import java.util.Locale;
import java.util.regex.Pattern;

/** An explicit short horizon changes the expansion contract, never the user's calendar. */
public final class GoalPeriod {
    private GoalPeriod() {}

    private static final Pattern TWO =
            Pattern.compile("(?<![\\d十])(?:两|二|2)\\s*个?\\s*(?:周|星期|礼拜)|\\b(?:two|2)[ -]weeks?\\b|\\bfortnight\\b");
    private static final Pattern DAYS = Pattern.compile(
            "(?<![\\d十])(1[0-4]|[2-9]|十四|十三|十二|十一|十|[两二三四五六七八九])\\s*天|\\b(1[0-4]|[2-9]|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen)[ -]days?\\b");
    private static final Pattern ONE = Pattern.compile(
            "(?<![\\d十])(?:一|1)\\s*个?\\s*(?:周|星期|礼拜)|这周|本周|下周|每周|\\b(?:weekly|(?:one|1|a)[ -]week|this week|next week)\\b");

    public static int days(String note) {
        String input = note.toLowerCase(Locale.ROOT);
        if (TWO.matcher(input).find()) return 14;
        var match = DAYS.matcher(input);
        if (match.find()) {
            String word = match.group(1) == null ? match.group(2) : match.group(1);
            return switch (word) {
                case "两", "二", "two" -> 2;
                case "三", "three" -> 3;
                case "四", "four" -> 4;
                case "五", "five" -> 5;
                case "六", "six" -> 6;
                case "七", "seven" -> 7;
                case "八", "eight" -> 8;
                case "九", "nine" -> 9;
                case "十", "ten" -> 10;
                case "十一", "eleven" -> 11;
                case "十二", "twelve" -> 12;
                case "十三", "thirteen" -> 13;
                case "十四", "fourteen" -> 14;
                default -> Integer.parseInt(word);
            };
        }
        return ONE.matcher(input).find() ? 7 : 0;
    }
}
