package app.lifepilot.api;

import app.lifepilot.application.task.TaskUseCase.Actor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.function.Supplier;

/** Never create a session to satisfy an authenticated operation. */
public final class SessionAccess {
    public static final String ACCOUNT = "verifiedAccount";

    private SessionAccess() {}

    public static Actor actor(HttpServletRequest request) {
        return actor(request.getSession(false));
    }

    public static Actor actor(HttpSession session) {
        return Actor.require(session == null ? null : session.getAttribute(ACCOUNT));
    }

    // Serialise creation only within the owning session, never across accounts or during inference.
    public static <T> T preview(HttpSession session, String key, Class<T> type, Supplier<T> factory) {
        synchronized (org.springframework.web.util.WebUtils.getSessionMutex(session)) {
            var preview = session.getAttribute(key);
            if (type.isInstance(preview)) return type.cast(preview);
            var created = factory.get();
            session.setAttribute(key, created);
            return created;
        }
    }
}
