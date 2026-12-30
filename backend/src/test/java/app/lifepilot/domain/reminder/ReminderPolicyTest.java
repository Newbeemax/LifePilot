package app.lifepilot.domain.reminder;

import static org.assertj.core.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReminderPolicyTest {
    @Test
    void thresholds() {
        var now = Instant.EPOCH;
        assertThat(ReminderPolicy.allowSuggestion(now, now.minusSeconds(1799), true, List.of()))
                .isFalse();
        assertThat(ReminderPolicy.allowSuggestion(now, now.minusSeconds(1800), true, List.of()))
                .isTrue();
        assertThat(ReminderPolicy.allowSuggestion(now, null, true, List.of("expired", "expired", "expired")))
                .isFalse();
        assertThat(ReminderPolicy.reduce(List.of("reject", "later", "dismiss", "reject", "edit", "reject")))
                .isFalse();
        assertThat(ReminderPolicy.reduce(List.of("reject", "later", "reject", "dismiss", "reject")))
                .isTrue();
    }
}
