package app.lifepilot.desktop.companion;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.*;
import org.junit.jupiter.api.Test;

class CompanionSurfaceTest {
    @Test
    void staysReachableAfterDisplayRemovalOrDpiChange() {
        var main = new Rectangle(0, 0, 1366, 728);
        var second = new Rectangle(-1600, -100, 1600, 860);
        for (var side : new int[] {100, 150}) {
            var size = new Dimension(side, side);
            var start = new Point(-900, 220);
            assertThat(CompanionSurface.clamp(start, size, new Rectangle[] {main, second}))
                    .isEqualTo(start);
            for (var point : new Point[] {start, new Point(1300, 690), new Point(3000, -500)}) {
                var safe = CompanionSurface.clamp(point, size, new Rectangle[] {main});
                assertThat(main.contains(new Rectangle(safe, size))).isTrue();
            }
        }
    }
}
