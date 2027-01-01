package app.lifepilot.desktop.companion;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.*;
import java.util.*;
import javax.swing.*;
import org.junit.jupiter.api.Test;

class BubbleTest {
    private static void buttons(Container panel, Set<String> names) {
        for (var component : panel.getComponents()) {
            if (component instanceof JButton button) names.add(button.getName());
            else if (component instanceof Container nested) buttons(nested, names);
        }
    }

    @Test
    void fullscreenExcludesMaximisedWorkAreas() {
        int[] screen = {-1920, 0, 0, 1080};
        assertThat(NotificationGate.covers(new int[] {-1920, 0, 0, 1080}, screen))
                .isTrue();
        assertThat(NotificationGate.covers(new int[] {-1928, -8, 8, 1048}, screen))
                .isFalse();
    }

    @Test
    void actionsAreScopedByReminderTypeInBothLanguages() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (boolean chinese : new boolean[] {false, true}) {
                for (String kind : new String[] {"plan", "later", "suggestion", "menu", "welcome", "check"}) {
                    var panel = new Bubble(kind, chinese, false, ignored -> {});
                    var actual = new HashSet<String>();
                    buttons(panel, actual);
                    if (kind.equals("menu") || kind.equals("welcome"))
                        assertThat(actual).containsExactlyInAnyOrder("open", "motion", "hide", "close");
                    else if (kind.equals("check"))
                        assertThat(actual).containsExactlyInAnyOrder("task", "correct", "dismiss", "close");
                    else
                        assertThat(actual)
                                .containsExactlyInAnyOrder(
                                        "smaller", "plan", "close", kind.equals("suggestion") ? "reject" : "later");
                }
            }
        });
    }
}
