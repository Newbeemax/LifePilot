package app.lifepilot.domain.workspace;

import static app.lifepilot.domain.workspace.VerifiedAccount.Verification.*;
import static org.assertj.core.api.Assertions.*;

import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class VerifiedAccountTest {
    @Test
    void identityIsOpaqueBoundedAndRedacted() {
        var id = "用户".repeat(21) + "ab";
        var account = new VerifiedAccount(id, ONLINE);
        assertThat(account.subject()).isEqualTo(id);
        assertThat(account.toString()).doesNotContain(id);
        assertThat(new VerifiedAccount("AB", ONLINE)).isNotEqualTo(new VerifiedAccount("ab", ONLINE));
        for (var invalid : new String[] {null, "", " ", id + "x", "x".repeat(129), "\uD800"}) {
            assertThatThrownBy(() -> new VerifiedAccount(invalid, ONLINE)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new VerifiedAccount(id, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void useANamedZoneForLocalDates() {
        assertThat(new Workspace(ZoneId.of("UTC"), true, true).zone().getId()).isEqualTo("UTC");
        assertThatThrownBy(() -> new Workspace(ZoneOffset.ofHours(10), true, true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
