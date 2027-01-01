package app.lifepilot.desktop.companion;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;

/** An original folded-paper swallow. No image downloads, threads or timers of its own. */
final class Swallow extends JComponent {
    enum Pose {
        IDLE,
        FOCUS,
        REMINDER,
        REST
    }

    private Pose pose = Pose.IDLE;
    private double phase;

    Swallow() {
        setPreferredSize(new Dimension(100, 92));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    void frame(Pose next, double time) {
        pose = next;
        phase = time;
        repaint();
    }

    private static void fold(Graphics2D g, int colour, int... coords) {
        Path2D p = new Path2D.Double();
        p.moveTo(coords[0], coords[1]);
        for (int i = 2; i < coords.length; i += 2) p.lineTo(coords[i], coords[i + 1]);
        p.closePath();
        g.setColor(new Color(colour));
        g.fill(p);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        var g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(12, 56, 65, 42));
            g.fillOval(20, 78, 60, 7);
            double lift = Math.sin(phase);
            g.translate(0, pose == Pose.REST ? 6 : 2 * lift);
            if (pose == Pose.FOCUS) g.rotate(-.16, 48, 48);
            if (pose == Pose.REMINDER) g.rotate(.09 + .04 * lift, 46, 56);
            // Forked tail, far wing, belly and near wing.
            fold(g, 0x105363, 54, 52, 96, 39, 79, 54, 94, 67, 54, 60);
            fold(g, 0x148A89, 54, 53, 96, 39, 72, 55);
            fold(g, 0x186677, 28, 39, 30, 9, 59, 44);
            fold(g, 0x113E50, 12, 46, 19, 30, 34, 24, 52, 34, 78, 55, 57, 69, 36, 71, 20, 62);
            fold(g, 0x168589, 12, 46, 19, 30, 34, 24, 45, 30, 32, 42);
            fold(g, 0xFFB458, 4, 51, 16, 43, 21, 52);
            fold(g, 0xF6FFFB, 14, 50, 31, 42, 42, 45, 55, 62, 36, 70, 20, 61);
            fold(g, 0xC2EBE1, 36, 70, 42, 45, 65, 60);
            int tip = pose == Pose.REST ? 34 : pose == Pose.FOCUS ? 23 : 10 + (int) (3 * lift);
            fold(g, 0x0B606E, 37, 47, 77, tip, 66, 55, 50, 64);
            fold(g, 0x28B5A6, 37, 47, 77, tip, 51, 56);
            fold(g, 0x8BE5CE, 37, 47, 77, tip, 54, 41);
            fold(g, 0x178888, 51, 56, 77, tip, 65, 49);
            g.setColor(new Color(0x0D3442));
            if (pose == Pose.REST) {
                g.setStroke(new BasicStroke(2.2f));
                g.drawArc(21, 44, 9, 7, 197, 145);
            } else {
                g.fillOval(22, 44, 7, 8);
                g.setColor(Color.WHITE);
                g.fillOval(24, 45, 3, 3);
            }
            g.setColor(new Color(0xFFAB82));
            g.fillOval(28, 53, 7, 3);
            if (pose == Pose.REMINDER) {
                fold(g, 0xFFB143, 11, 10, 14, 17, 20, 19, 14, 22, 11, 29, 8, 22, 2, 19, 8, 17);
            } else if (pose == Pose.FOCUS) {
                g.setStroke(new BasicStroke(2f));
                g.setColor(new Color(0x0E716C));
                g.drawLine(71, 70, 80, 70);
                g.drawLine(77, 75, 89, 75);
            }
        } finally {
            g.dispose();
        }
    }
}
