package app.lifepilot.desktop.companion;

import app.lifepilot.diagnostics.Diagnostics;
import java.awt.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.*;

/** One controller per desktop runtime. Only the Swing event thread owns windows and timers. */
public final class CompanionHost {
    private final Path preferences;
    private final BooleanSupplier allowed;
    private boolean suspended;
    private long lastPulse;
    private long fallbackUntil;
    private final BiConsumer<Boolean, Boolean> fallback;
    private final Runnable clearFallback;
    private final Consumer<String> reply;
    private final Timer animator = new Timer(110, e -> render());
    private final Timer maintenance = new Timer(1000, e -> pulse());
    private CompanionSurface surface;
    private Swallow bird;
    private JWindow panel;
    private String content;
    private String ticket;
    private long opened;
    private long lastClick;
    private boolean signedIn, visible, still, chinese, muted, focused, welcome, stopped;

    public CompanionHost(
            Path root,
            boolean fresh,
            BiConsumer<Boolean, Boolean> fallback,
            Runnable clearFallback,
            Consumer<String> reply) {
        this(root, fresh, fallback, clearFallback, reply, new NotificationGate());
    }

    CompanionHost(
            Path root,
            boolean fresh,
            BiConsumer<Boolean, Boolean> fallback,
            Runnable clearFallback,
            Consumer<String> reply,
            BooleanSupplier allowed) {
        this.allowed = allowed;
        preferences = root.resolve("companion.txt");
        this.fallback = fallback;
        this.clearFallback = clearFallback;
        this.reply = reply;
        visible = fresh;
        welcome = fresh;
        try {
            if (Files.isRegularFile(preferences, LinkOption.NOFOLLOW_LINKS) && Files.size(preferences) < 32) {
                var saved = Files.readString(preferences).strip();
                if (saved.matches("(show|hide) (still|animate)")) {
                    visible = saved.startsWith("show");
                    still = saved.endsWith("still");
                    welcome = false;
                }
            }
        } catch (IOException invalid) {
            Diagnostics.warning("companion.preferences", "READ_FAILED");
        }
    }

    private void save() {
        try {
            Files.writeString(
                    preferences,
                    (visible ? "show" : "hide") + (still ? " still" : " animate"),
                    LinkOption.NOFOLLOW_LINKS,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
        } catch (IOException failure) {
            Diagnostics.warning("companion.preferences", "SAVE_FAILED");
        }
    }

    public void accept(String command) {
        if (command.length() > 72 || GraphicsEnvironment.isHeadless()) return;
        SwingUtilities.invokeLater(() -> {
            if (stopped) return;
            try {
                handle(command);
            } catch (RuntimeException | AWTError error) {
                Diagnostics.warning("companion.window", "DISPLAY_FAILED");
                dispose();
                if (command.startsWith("offer ") && signedIn && !muted && allowed.getAsBoolean()) anonymous(command);
            }
        });
    }

    private void handle(String command) {
        if (command.equals("zh") || command.equals("en")) {
            chinese = command.equals("zh");
            if (content != null) layoutPanel();
            return;
        }
        if (command.equals("logout") || command.equals("login")) {
            signedIn = command.equals("login");
            focused = false;
            muted = false;
            lastClick = 0;
            clearFallback.run();
            dispose();
            if (signedIn) display();
            return;
        }
        if (!signedIn) return;
        switch (command) {
            case "toggle", "show", "hide", "recover", "motion" -> {
                if (command.equals("motion")) still = !still;
                else
                    visible = switch (command) {
                        case "toggle" -> !visible;
                        case "hide" -> false;
                        default -> true;
                    };
                save();
                welcome = false;
                display();
                if (command.equals("recover") && surface != null) surface.recover();
                if (content != null) layoutPanel();
            }
            case "mute", "live" -> {
                muted = command.equals("mute");
                if (muted) {
                    clearFallback.run();
                    close();
                }
                if (welcome) {
                    welcome = false;
                    save();
                    if (!muted && !suspended && surface != null && content == null && allowed.getAsBoolean())
                        open("welcome", null);
                }
                render();
            }
            case "focus", "idle" -> {
                focused = command.equals("focus");
                render();
            }
            case "withdraw" -> {
                clearFallback.run();
                if (ticket != null) close();
            }
            default -> {
                if (!muted
                        && !suspended
                        && command.matches("offer (plan|later|suggestion|check) [1-9][0-9]{0,19}")
                        && allowed.getAsBoolean()) {
                    clearFallback.run();
                    if (surface == null) anonymous(command);
                    else {
                        var parts = command.split(" ");
                        open(parts[1], parts[2]);
                    }
                }
            }
        }
    }

    private void display() {
        if (!visible) {
            dispose();
            return;
        }
        if (surface == null) {
            bird = new Swallow();
            surface = new CompanionSurface(preferences.getParent(), bird, this::click, this::position);
            suspended = !allowed.getAsBoolean();
            surface.visible(!suspended);
            lastPulse = System.currentTimeMillis();
            maintenance.start();
        }
        if (still || suspended) animator.stop();
        else animator.start();
        render();
    }

    private void render() {
        if (bird == null) return;
        bird.frame(
                muted
                        ? Swallow.Pose.REST
                        : ticket != null ? Swallow.Pose.REMINDER : focused ? Swallow.Pose.FOCUS : Swallow.Pose.IDLE,
                still ? 0 : System.nanoTime() / 520_000_000.0);
    }

    private void click() {
        long now = System.nanoTime();
        if (lastClick != 0 && now - lastClick < 400_000_000L) {
            lastClick = 0;
            close();
            reply.accept("open");
            return;
        }
        lastClick = now;
        if (content == null) open("menu", null);
        else close();
    }

    private void open(String kind, String key) {
        close();
        content = kind;
        ticket = key;
        opened = System.nanoTime();
        panel = new JWindow();
        panel.setFocusableWindowState(false);
        panel.setAutoRequestFocus(false);
        panel.setAlwaysOnTop(true);
        panel.setBackground(new Color(0, true));
        layoutPanel();
        panel.setVisible(true);
        render();
    }

    private void layoutPanel() {
        var owner = panel;
        panel.setContentPane(new Bubble(content, chinese, still, choice -> {
            if (owner != panel) return;
            if (!allowed.getAsBoolean() || stale()) {
                close();
                return;
            }
            var key = ticket;
            close();
            switch (choice) {
                case "motion", "hide" -> handle(choice);
                case "open" -> reply.accept("open");
                case "plan", "smaller", "later", "reject", "correct", "dismiss", "task" ->
                    reply.accept(choice + " " + key);
                default -> {} // Closing or timing out never records feedback.
            }
        }));
        panel.pack();
        position();
    }

    private void position() {
        if (panel == null) return;
        var b = surface.bounds();
        var area = CompanionSurface.screen(b.getLocation(), b.getSize(), CompanionSurface.areas());
        int x = b.x + (b.width - panel.getWidth()) / 2;
        int y = b.y - panel.getHeight();
        if (y < area.y) y = b.y + b.height;
        panel.setLocation(CompanionSurface.clamp(new Point(x, y), panel.getSize(), new Rectangle[] {area}));
    }

    private void anonymous(String command) {
        try {
            fallback.accept(chinese, command.startsWith("offer check "));
            fallbackUntil = System.currentTimeMillis() + 8100;
            lastPulse = System.currentTimeMillis();
            maintenance.start();
        } catch (RuntimeException | AWTError failure) {
            Diagnostics.warning("companion.fallback", "NOTICE_FAILED");
        }
    }

    // Timers can resume late after sleep. Discard old UI without generating a reply.
    private boolean stale() {
        long now = System.currentTimeMillis();
        return now < lastPulse || now - lastPulse > 3500;
    }

    private void pulse() {
        try {
            maintain();
        } catch (RuntimeException | AWTError problem) {
            Diagnostics.warning("companion.window", "MAINTENANCE_FAILED");
            dispose();
        }
    }

    private void maintain() {
        if (surface == null && System.currentTimeMillis() >= fallbackUntil) {
            maintenance.stop();
            return;
        }
        boolean blocked = !allowed.getAsBoolean();
        if (blocked || stale()) {
            clearFallback.run();
            if (panel != null) close();
        }
        lastPulse = System.currentTimeMillis();
        if (surface == null) return;
        if (suspended != blocked) {
            suspended = blocked;
            surface.visible(!blocked);
            if (blocked || still) animator.stop();
            else animator.start();
        }
        if (blocked) return;
        surface.keepVisible();
        if (panel == null) return;
        long elapsed = System.nanoTime() - opened;
        if (elapsed >= 300_000_000_000L || (elapsed >= 8_000_000_000L && panel.getMousePosition() == null)) close();
    }

    private void close() {
        if (panel != null) panel.dispose();
        panel = null;
        content = null;
        ticket = null;
        render();
    }

    private void dispose() {
        animator.stop();
        maintenance.stop();
        clearFallback.run();
        suspended = false;
        fallbackUntil = 0;
        close();
        if (surface != null) surface.dispose();
        surface = null;
        bird = null;
    }

    public void shutdown() throws Exception {
        if (!GraphicsEnvironment.isHeadless())
            SwingUtilities.invokeAndWait(() -> {
                stopped = true;
                dispose();
            });
    }
}
