package app.lifepilot.desktop.companion;

import app.lifepilot.diagnostics.Diagnostics;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.Arrays;
import javax.swing.*;

/** A non-activating native surface. It has no web content, session or database access. */
final class CompanionSurface {
    private final JWindow window = new JWindow();
    private final Path file;
    private final Runnable moved;

    CompanionSurface(Path root, JComponent bird, Runnable clicked, Runnable moved) {
        this.moved = moved;
        file = root.resolve("companion-position.txt");
        window.setFocusableWindowState(false);
        window.setAutoRequestFocus(false);
        window.setAlwaysOnTop(true);
        window.setBackground(new Color(0, true));
        window.setContentPane(bird);
        window.pack();
        window.setLocation(restore());
        var drag = new MouseAdapter() {
            private Point anchor;
            private boolean moving;

            @Override
            public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                anchor = e.getPoint();
                moving = false;
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (anchor == null) return;
                if (!moving && anchor.distance(e.getPoint()) < 4) return;
                moving = true;
                var target = new Point(e.getXOnScreen() - anchor.x, e.getYOnScreen() - anchor.y);
                window.setLocation(clamp(target, window.getSize(), areas()));
                moved.run();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (anchor == null) return;
                anchor = null;
                if (moving) persist();
                else clicked.run();
            }
        };
        bird.addMouseListener(drag);
        bird.addMouseMotionListener(drag);
    }

    static Rectangle[] areas() {
        return Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
                .map(GraphicsDevice::getDefaultConfiguration)
                .map(config -> {
                    var insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
                    var b = config.getBounds();
                    return new Rectangle(
                            b.x + insets.left,
                            b.y + insets.top,
                            b.width - insets.left - insets.right,
                            b.height - insets.top - insets.bottom);
                })
                .toArray(Rectangle[]::new);
    }

    static Rectangle screen(Point top, Dimension size, Rectangle[] screens) {
        return Arrays.stream(screens)
                .filter(b -> b.contains(top.x + size.width / 2, top.y + size.height / 2))
                .findFirst()
                .orElse(screens[0]);
    }

    static Point clamp(Point target, Dimension size, Rectangle[] screens) {
        var b = screen(target, size, screens);
        return new Point(
                Math.max(b.x, Math.min(target.x, b.x + b.width - size.width)),
                Math.max(b.y, Math.min(target.y, b.y + b.height - size.height)));
    }

    private Point initial() {
        var b = areas()[0];
        return new Point(b.x + b.width - window.getWidth() - 32, b.y + b.height - window.getHeight() - 42);
    }

    private Point restore() {
        var screens = areas();
        try {
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) < 100) {
                String[] parts = Files.readString(file).strip().split(" ");
                if (parts.length == 4) {
                    var origin = new Point(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
                    for (var area : screens)
                        if (area.getLocation().equals(origin)) {
                            int right = Integer.parseInt(parts[2]), bottom = Integer.parseInt(parts[3]);
                            return clamp(
                                    new Point(
                                            area.x + area.width - window.getWidth() - right,
                                            area.y + area.height - window.getHeight() - bottom),
                                    window.getSize(),
                                    screens);
                        }
                }
            }
        } catch (IOException | NumberFormatException invalid) {
            Diagnostics.warning("companion.position", "POSITION_INVALID");
        }
        return clamp(initial(), window.getSize(), screens);
    }

    private void persist() {
        Rectangle b = window.getBounds();
        Rectangle a = screen(b.getLocation(), b.getSize(), areas());
        try {
            Files.writeString(
                    file,
                    a.x + " " + a.y + " " + (a.x + a.width - b.x - b.width) + " " + (a.y + a.height - b.y - b.height),
                    LinkOption.NOFOLLOW_LINKS,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
        } catch (IOException failed) {
            Diagnostics.warning("companion.position", "POSITION_SAVE_FAILED");
        }
    }

    void recover() {
        window.setLocation(clamp(initial(), window.getSize(), areas()));
        persist();
        moved.run();
    }

    void keepVisible() {
        var p = clamp(window.getLocation(), window.getSize(), areas());
        if (!p.equals(window.getLocation())) {
            window.setLocation(p);
            moved.run();
        }
    }

    void visible(boolean enabled) {
        if (enabled) keepVisible();
        window.setVisible(enabled);
    }

    Rectangle bounds() {
        return window.getBounds();
    }

    void dispose() {
        window.dispose();
    }
}
