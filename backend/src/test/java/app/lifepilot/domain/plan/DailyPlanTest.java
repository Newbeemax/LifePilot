package app.lifepilot.domain.plan;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class DailyPlanTest {
    final ZoneId zone = ZoneId.of("Australia/Melbourne");

    @Test
    void rejectsMissingAndRepeatedWallTimes() {
        for (var day : List.of(LocalDate.of(2026, 10, 4), LocalDate.of(2026, 4, 5))) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> DailyPlan.Entry.at(1, day, "02:10", "03:10", false, zone));
        }
    }

    @Test
    void allowsBackToBackSlotsAndRejectsHalfDefinedSlots() {
        var day = LocalDate.of(2027, 1, 15);
        var a = DailyPlan.Entry.at(1, day, "09:00", "10:00", false, zone);
        var b = DailyPlan.Entry.at(2, day, "10:00", "10:30", true, zone);
        assertThat(new DailyPlan(day, 1, List.of(b, a)).items()).containsExactly(b, a);
        assertThatIllegalArgumentException().isThrownBy(() -> DailyPlan.Entry.at(1, day, "11:00", null, false, zone));
    }
}
