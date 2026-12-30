package app.lifepilot.desktop;

import app.lifepilot.application.reminder.ReminderUseCase;
import java.awt.*;
import javax.swing.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Background alerts show no task content, take no focus and never activate the WebView. */
@Component
@Profile("desktop")
final class TrayNotice {
    private static JWindow active;
    private static boolean stopping;

    @TransactionalEventListener
    public void show(ReminderUseCase.Notice notice) {
        display(
                notice.chinese()
                        ? "LifePilot   ·   有一项计划到了预定时间，方便时可查看。"
                        : "LifePilot   ·   A planned task is ready when you are.");
    }

    @TransactionalEventListener
    public void checkIn(app.lifepilot.application.activity.FocusUseCase.Notice notice) {
        display(
                notice.chinese()
                        ? "LifePilot   ·   想回到刚才的任务吗？也可以先休息。"
                        : "LifePilot   ·   Return to your task or take a break?");
    }

    private void display(String message) {
        if (GraphicsEnvironment.isHeadless()) return;
        SwingUtilities.invokeLater(() -> {
            if (stopping) return;
            clear();
            var window = new JWindow();
            window.setFocusableWindowState(false);
            window.setAutoRequestFocus(false);
            window.setAlwaysOnTop(true);
            var label = new JLabel(message);
            label.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
            label.setForeground(Color.WHITE);
            label.setBackground(new Color(14, 89, 81));
            label.setOpaque(true);
            window.add(label);
            window.pack();
            var area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            window.setLocation(
                    area.x + area.width - window.getWidth() - 18, area.y + area.height - window.getHeight() - 18);
            active = window;
            window.setVisible(true);
            var timer = new Timer(8000, e -> {
                if (active == window) clear();
            });
            timer.setRepeats(false);
            timer.start();
        });
    }

    private static void clear() {
        if (active != null) {
            active.dispose();
            active = null;
        }
    }

    static void shutdown() throws Exception {
        if (!GraphicsEnvironment.isHeadless())
            SwingUtilities.invokeAndWait(() -> {
                stopping = true;
                clear();
            });
    }
}
