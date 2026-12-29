package app.lifepilot.adapters.mysql;

import app.lifepilot.domain.activity.ActivityTimeline.Interval;
import app.lifepilot.ports.activity.ActivityRepository;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** All writes are serialised under the owner's profile lock. Timestamps are UTC. */
@Repository
public class MySqlActivity implements ActivityRepository {
    private final JdbcTemplate db;

    public MySqlActivity(JdbcTemplate db) {
        this.db = db;
    }

    public Permissions permissions() {
        var scopes = db.queryForList("SELECT scope FROM consent WHERE enabled=TRUE", String.class);
        return new Permissions(
                scopes.contains("foreground"),
                scopes.contains("active"),
                scopes.contains("idle"),
                !Boolean.FALSE.equals(
                        db.queryForObject("SELECT sensing_paused FROM local_profile WHERE id=1", Boolean.class)));
    }

    public void save(Permissions value, Instant now) {
        Map.of("foreground", value.foreground(), "active", value.active(), "idle", value.idle())
                .forEach((scope, on) -> db.update(
                        "INSERT INTO consent(scope,enabled,changed_at) VALUES(?,?,?) ON DUPLICATE KEY UPDATE enabled=?,changed_at=?",
                        scope,
                        on,
                        utc(now),
                        on,
                        utc(now)));
        db.update("UPDATE local_profile SET sensing_paused=? WHERE id=1", value.paused());
    }

    public void pause() {
        db.update("UPDATE local_profile SET sensing_paused=TRUE WHERE id=1");
    }

    public Set<String> exclusions() {
        return new LinkedHashSet<>(db.queryForList(
                "SELECT CONVERT(app_key USING utf8mb4) FROM excluded_app ORDER BY app_key", String.class));
    }

    public void exclude(String app, boolean add) {
        if (add) db.update("INSERT INTO excluded_app(app_key) VALUES(?)", app);
        else db.update("DELETE FROM excluded_app WHERE app_key=?", app);
    }

    private LocalDateTime utc(Instant t) {
        return LocalDateTime.ofInstant(t, ZoneOffset.UTC);
    }

    public void record(Interval i, Long session) {
        // A replay or clock rollback must not double count time, even for another app.
        var last = db.queryForObject(
                "SELECT MAX(end_at) FROM activity_event WHERE local_day=?", LocalDateTime.class, i.day());
        var start = utc(i.start());
        var end = utc(i.end());
        if (last != null && last.isAfter(start)) start = last;
        if (!start.isBefore(end)) return;
        int extended = db.update(
                "UPDATE activity_event SET end_at=? WHERE local_day=? AND app_key=? AND end_at=? AND session_id <=> ?",
                end,
                i.day(),
                i.app(),
                start,
                session);
        if (extended == 0)
            db.update(
                    "INSERT INTO activity_event(event_key,local_day,app_key,start_at,end_at,session_id) VALUES(UUID_TO_BIN(UUID()),?,?,?,?,?)",
                    i.day(),
                    i.app(),
                    start,
                    end,
                    session);
        long ms = Duration.between(start, end).toMillis();
        db.update(
                "INSERT INTO daily_activity(local_day,app_key,active_ms) VALUES(?,?,?) ON DUPLICATE KEY UPDATE active_ms=active_ms+?",
                i.day(),
                i.app(),
                ms,
                ms);
    }

    public List<Total> totals(LocalDate day) {
        return db.query(
                "SELECT CONVERT(app_key USING utf8mb4),active_ms FROM daily_activity WHERE local_day=? ORDER BY active_ms DESC, app_key",
                (rs, n) -> new Total(rs.getString(1), rs.getLong(2)),
                day);
    }

    public void purge(LocalDate today) {
        db.update("DELETE FROM activity_event WHERE local_day<?", today.minusDays(13));
        db.update("DELETE FROM daily_activity WHERE local_day<?", today.minusDays(89));
    }

    public void clear() {
        db.update("DELETE FROM activity_event");
        db.update("DELETE FROM daily_activity");
    }
}
