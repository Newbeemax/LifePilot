package app.lifepilot.adapters.windows;

import app.lifepilot.diagnostics.Diagnostics;
import app.lifepilot.ports.activity.Foreground;
import com.sun.jna.*;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.nio.file.Path;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Native calls are lazy. Never request window text, key contents or screen pixels. */
@Component
@Profile("desktop")
public final class WindowsForeground implements Foreground {
    interface User extends StdCallLibrary {
        User API = Native.load("user32", User.class);

        Pointer GetForegroundWindow();

        int GetWindowThreadProcessId(Pointer window, IntByReference pid);

        boolean GetLastInputInfo(Pointer info);

        Pointer OpenInputDesktop(int flags, boolean inherit, int access);

        boolean CloseDesktop(Pointer desktop);
    }

    interface Kernel extends StdCallLibrary {
        Kernel API = Native.load("kernel32", Kernel.class);

        int GetTickCount();
    }

    private final java.util.concurrent.atomic.AtomicBoolean reported = new java.util.concurrent.atomic.AtomicBoolean();

    private boolean idle() {
        // LASTINPUTINFO contains only its size and the last input tick, both DWORDs.
        try (var info = new Memory(8)) {
            info.setInt(0, 8);
            return !User.API.GetLastInputInfo(info)
                    || Integer.toUnsignedLong(Kernel.API.GetTickCount() - info.getInt(4)) >= 60000;
        }
    }

    @Override
    public Optional<String> read(boolean detectIdle) {
        try {
            if (!Platform.isWindows()) return Optional.empty();
            var desktop = User.API.OpenInputDesktop(0, false, 0x0100);
            if (desktop == null) return Optional.empty();
            try {
                if (detectIdle && idle()) return Optional.empty();
                var window = User.API.GetForegroundWindow();
                var pid = new IntByReference();
                if (window == null || User.API.GetWindowThreadProcessId(window, pid) == 0) return Optional.empty();
                var observed = ProcessHandle.of(Integer.toUnsignedLong(pid.getValue()))
                        .flatMap(p -> p.info().command())
                        .map(path -> Path.of(path).getFileName().toString())
                        .filter(app -> !app.equalsIgnoreCase("LockApp.exe") && !app.equalsIgnoreCase("LogonUI.exe"));
                reported.set(false);
                return observed;
            } finally {
                User.API.CloseDesktop(desktop);
            }
        } catch (RuntimeException | LinkageError unavailable) {
            if (reported.compareAndSet(false, true)) Diagnostics.warning("activity.sample", "FOREGROUND_UNAVAILABLE");
            return Optional.empty();
        }
    }
}
