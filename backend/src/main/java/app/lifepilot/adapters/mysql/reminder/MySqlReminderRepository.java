package app.lifepilot.adapters.mysql.reminder;

import app.lifepilot.ports.reminder.ReminderRepository;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Caller holds the workspace row lock. All persisted times are UTC DATETIME(3). */
@Repository
class MySqlReminderRepository implements ReminderRepository {
    private final JdbcTemplate db;

    MySqlReminderRepository(JdbcTemplate db) {
        this.db = db;
    }

    private static LocalDateTime utc(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant time(ResultSet row, int column) throws SQLException {
        var value = row.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    public boolean muted() {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT COALESCE(preferences->>'$.quiet','0')='1' FROM local_profile WHERE id=1", Boolean.class));
    }

    public void mute(boolean value) {
        db.update("UPDATE local_profile SET preferences=JSON_SET(preferences,'$.quiet',?) WHERE id=1", value ? 1 : 0);
    }

    public void initiative(boolean enabled) {
        if (enabled)
            db.update(
                    "UPDATE local_profile SET preferences=JSON_SET(preferences,'$.manualAfter',(SELECT COALESCE(MAX(id),0) FROM intervention)) WHERE id=1");
        db.update(
                "UPDATE local_profile SET preferences=JSON_SET(preferences,'$.initiative',?) WHERE id=1",
                enabled ? "L1" : "L0");
    }

    public List<Slot> slots(Instant from, Instant now) {
        return db.query(
                """
            SELECT t.id,t.title,t.state,i.start_at,i.end_at,i.estimated
            FROM daily_plan p JOIN plan_item i ON i.plan_id=p.id JOIN task t ON i.task_id=t.id
            WHERE p.is_current=1 AND i.start_at>=? AND i.start_at<=?
              AND t.state IN ('pending','paused','partial')
            ORDER BY i.estimated, i.start_at DESC, t.id
            """,
                (r, n) ->
                        new Slot(r.getLong(1), r.getString(2), r.getString(3), time(r, 4), time(r, 5), r.getBoolean(6)),
                utc(from),
                utc(now));
    }

    public List<Prompt> pending() {
        return db.query(
                """
            SELECT i.id,i.task_id,i.kind,i.due_at,i.shown_at FROM intervention i
            LEFT JOIN feedback f ON f.prompt_id=i.id
            WHERE i.status IN ('queued','shown') AND f.prompt_id IS NULL
            AND SUBSTRING_INDEX(i.kind,':',1) IN ('plan1','auto1','later1')
            ORDER BY i.shown_at IS NULL,i.due_at
            """,
                (r, n) -> new Prompt(r.getLong(1), r.getLong(2), r.getString(3), time(r, 4), time(r, 5)));
    }

    public boolean sent(Slot s) {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM intervention WHERE task_id=? AND kind IN (?,?))",
                Boolean.class,
                s.task(),
                "auto1:" + s.key(),
                "plan1:" + s.key()));
    }

    public long add(long task, String kind, Instant due, Instant shown) {
        db.update(
                "INSERT INTO intervention(task_id,kind,status,due_at,shown_at) VALUES (?,?,?,?,?)",
                task,
                kind,
                shown == null ? "queued" : "shown",
                utc(due),
                utc(shown));
        return Objects.requireNonNull(db.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
    }

    public void show(long id, Instant now) {
        db.update("UPDATE intervention SET status='shown',shown_at=? WHERE id=?", utc(now), id);
    }

    public void finish(long id, String status) {
        db.update("UPDATE intervention SET status=? WHERE id=?", status, id);
    }

    public void respond(long id, String response, Instant now) {
        db.update("INSERT INTO feedback(prompt_id,response,replied_at) VALUES (?,?,?)", id, response, utc(now));
    }

    public Instant lastSuggested() {
        return db.query(
                "SELECT MAX(shown_at) FROM intervention WHERE kind LIKE 'auto1:%'",
                r -> {
                    r.next();
                    return time(r, 1);
                });
    }

    public List<String> recentReplies() {
        return db.queryForList(
                """
            SELECT f.response FROM feedback f JOIN intervention i ON i.id=f.prompt_id
            WHERE i.kind LIKE 'auto1:%' AND i.id > COALESCE((SELECT preferences->>'$.manualAfter' FROM local_profile WHERE id=1),0) ORDER BY f.replied_at DESC,i.id DESC LIMIT 5
            """,
                String.class);
    }

    public List<String> recentToday(Instant midnight) {
        return db.queryForList(
                """
            SELECT i.status FROM intervention i WHERE i.kind LIKE 'auto1:%' AND i.shown_at>=?
            ORDER BY i.shown_at DESC,i.id DESC LIMIT 3
            """,
                String.class, utc(midnight));
    }
}
