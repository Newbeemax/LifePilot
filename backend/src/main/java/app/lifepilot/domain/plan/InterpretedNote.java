package app.lifepilot.domain.plan;

import java.util.List;

/** Untrusted extraction. All positions are half-open UTF-16 indices into the same original note. */
public record InterpretedNote(List<Candidate> items, boolean unassignedText) {
    public InterpretedNote {
        items = List.copyOf(items);
        if (items.isEmpty() || items.size() > 8) throw new IllegalArgumentException("Invalid batch size");
    }

    public enum Kind {
        DATE,
        FIXED,
        DEADLINE,
        WINDOW,
        DURATION,
        RELATIVE,
        FLEXIBLE,
        TENTATIVE
    }

    public record Evidence(Kind kind, String phrase, int start, int end) {}

    public record Candidate(
            String id,
            String title,
            String source,
            int sourceStart,
            int sourceEnd,
            List<Evidence> timeEvidence,
            Integer durationMinutes,
            DurationEstimate.Source durationSource,
            boolean tentative,
            boolean optional,
            boolean needsClarification,
            List<String> issues) {
        public Candidate {
            timeEvidence = List.copyOf(timeEvidence);
            issues = List.copyOf(issues);
        }

        boolean verified(String note, int cursor) {
            if (sourceStart < cursor
                    || !matches(note, source, sourceStart, sourceEnd)
                    || title == null
                    || title.isBlank()
                    || title.length() > 255
                    || title.codePoints().anyMatch(Character::isISOControl)) return false;
            int last = sourceStart;
            for (var quote : timeEvidence) {
                if (quote.kind == null
                        || quote.start < last
                        || quote.end > sourceEnd
                        || !matches(note, quote.phrase, quote.start, quote.end)) return false;
                last = quote.end;
            }
            return true;
        }

        private static boolean matches(String note, String quote, int start, int end) {
            return quote != null
                    && !quote.isBlank()
                    && start >= 0
                    && end > start
                    && end <= note.length()
                    && note.substring(start, end).equals(quote);
        }
    }
}
