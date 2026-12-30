package app.lifepilot.domain.plan;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

/** Recompute whole minutes from evidence. A model-supplied number alone is never a user estimate. */
final class MinuteWords {
    private static final List<String> SMALL = List.of(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve");
    private static final String NUMBER = "([0-9]{1,5}(?:\\.[0-9]{1,6})?|[零〇一二两三四五六七八九十百]{1,6}|[a-z]{1,8}|半)";
    private static final Pattern HOURS = Pattern.compile(
            NUMBER + "\\s*(个?半|and a half)?\\s*(?:an? )?(?:个?小时|hours?|hrs?|h)(半| and a half)?(?:\\s*(?:and )?" + NUMBER
                    + "\\s*(?:分钟|minutes?|mins?|m))?");
    private static final Pattern MINUTES = Pattern.compile(NUMBER + "\\s*(?:分钟|minutes?|mins?|m)");

    private MinuteWords() {}

    static int parse(String text, boolean delay) {
        var raw = text.replaceFirst("^(?:in |after |within )", "")
                .replaceFirst("(?:[之以]?[后内]| later| from now)$", "")
                .strip();
        boolean offsetPhrase = !raw.equals(text);
        if (delay != offsetPhrase) throw invalid();
        var hours = HOURS.matcher(raw);
        var minutes = MINUTES.matcher(raw);
        BigDecimal total;
        if (hours.matches()) {
            total = number(hours.group(1)).multiply(BigDecimal.valueOf(60));
            if (hours.group(2) != null && hours.group(3) != null) throw invalid();
            if (hours.group(2) != null || hours.group(3) != null) total = total.add(BigDecimal.valueOf(30));
            if (hours.group(4) != null) total = total.add(number(hours.group(4)));
        } else if (minutes.matches()) total = number(minutes.group(1));
        else throw invalid();
        try {
            int value = total.intValueExact();
            if (value < 1 || value > (delay ? 10080 : 1439)) throw invalid();
            return value;
        } catch (ArithmeticException ex) {
            throw invalid();
        }
    }

    private static BigDecimal number(String token) {
        return switch (token) {
            case "a", "an" -> BigDecimal.ONE;
            case "half", "半" -> new BigDecimal("0.5");
            default -> {
                int word = SMALL.indexOf(token);
                if (word >= 0) yield BigDecimal.valueOf(word);
                if (Character.isDigit(token.charAt(0))) yield new BigDecimal(token);
                yield BigDecimal.valueOf(integer(token));
            }
        };
    }

    static int integer(String text) {
        if (text.matches("[0-9]{1,3}")) return Integer.parseInt(text);
        String digits = text.replace('两', '二').replace('〇', '零');
        if (digits.length() == 1) {
            int digit = "零一二三四五六七八九".indexOf(digits);
            if (digit >= 0) return digit;
        }
        for (String unit : List.of("百", "十")) {
            int at = digits.indexOf(unit);
            if (at < 0) continue;
            if (at > 1 || digits.lastIndexOf(unit) != at) throw invalid();
            int factor = unit.equals("百") ? 100 : 10;
            int first = at == 0 ? 1 : integer(digits.substring(0, at));
            String rest = digits.substring(at + 1).replaceFirst("^零", "");
            int tail = rest.isEmpty() ? 0 : integer(rest);
            if (first > 9 || tail >= factor) throw invalid();
            return first * factor + tail;
        }
        throw invalid();
    }

    private static PlanningContext.InvalidTime invalid() {
        return new PlanningContext.InvalidTime(TimeConstraint.Issue.INVALID_DURATION);
    }
}
