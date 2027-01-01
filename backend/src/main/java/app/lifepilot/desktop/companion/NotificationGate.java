package app.lifepilot.desktop.companion;

import app.lifepilot.diagnostics.Diagnostics;
import com.sun.jna.*;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.util.function.BooleanSupplier;

/** Queries desktop availability and screen geometry only. No app identity, content or usage history. */
final class NotificationGate implements BooleanSupplier {
    private interface User extends StdCallLibrary {
        User API = Native.load("user32", User.class);

        Pointer OpenInputDesktop(int flags, boolean inherit, int access);

        boolean CloseDesktop(Pointer desktop);

        Pointer GetForegroundWindow();

        Pointer GetShellWindow();

        Pointer GetDesktopWindow();

        Pointer MonitorFromWindow(Pointer window, int flags);

        boolean GetMonitorInfoW(Pointer monitor, Pointer info);

        boolean GetWindowRect(Pointer window, Pointer bounds);
    }

    private interface Shell extends StdCallLibrary {
        Shell API = Native.load("shell32", Shell.class);

        int SHQueryUserNotificationState(IntByReference state);
    }

    private boolean reported;

    @Override
    public boolean getAsBoolean() {
        if (!Platform.isWindows()) return false;
        try {
            var desktop = User.API.OpenInputDesktop(0, false, 0x0100);
            if (desktop == null) return false;
            try {
                var state = new IntByReference();
                // QUNS_ACCEPTS_NOTIFICATIONS excludes presentation mode, quiet time and locked sessions.
                if (Shell.API.SHQueryUserNotificationState(state) != 0 || state.getValue() != 5) return false;
                var window = User.API.GetForegroundWindow();
                if (window == null
                        || window.equals(User.API.GetShellWindow())
                        || window.equals(User.API.GetDesktopWindow())) return true;
                try (var bounds = new Memory(16);
                        var info = new Memory(40)) {
                    info.setInt(0, 40);
                    var monitor = User.API.MonitorFromWindow(window, 2);
                    if (monitor == null
                            || !User.API.GetMonitorInfoW(monitor, info)
                            || !User.API.GetWindowRect(window, bounds)) return false;
                    reported = false;
                    return !covers(bounds.getIntArray(0, 4), info.getIntArray(4, 4));
                }
            } finally {
                User.API.CloseDesktop(desktop);
            }
        } catch (LinkageError | RuntimeException problem) {
            if (!reported) Diagnostics.warning("companion.visibility", "DESKTOP_STATE_UNAVAILABLE");
            reported = true;
            return false;
        }
    }

    static boolean covers(int[] window, int[] screen) {
        return window[0] <= screen[0] && window[1] <= screen[1] && window[2] >= screen[2] && window[3] >= screen[3];
    }
}
