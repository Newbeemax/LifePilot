package app.lifepilot.adapters.mysql;

import app.lifepilot.ports.focus.FocusRepository;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Device-only task links. A separate, explicit check-in preference never grants access to activity. */
@Repository
public class MySqlFocus implements FocusRepository {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public MySqlFocus(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public Optional<Running> singleRunning() {
        var rows = db.query(
                """
        SELECT t.id,s.id,t.title,s.start_at FROM task_session s JOIN task t ON s.running_id=t.id
        WHERE t.state='active' LIMIT 2
        """,
                (r, n) -> new Running(
                        r.getLong(1),
                        r.getLong(2),
                        r.getString(3),
                        r.getObject(4, LocalDateTime.class).toInstant(ZoneOffset.UTC)));
        return rows.size() == 1 ? Optional.of(rows.getFirst()) : Optional.empty();
    }

    public Optional<String> state(long task) {
        return db.queryForList("SELECT state FROM task WHERE id=?", String.class, task).stream()
                .findFirst();
    }

    public List<String> links(long task) {
        return db.queryForList(
                "SELECT CONVERT(app_key USING utf8mb4) FROM task_app WHERE task_id=? ORDER BY app_key",
                String.class,
                task);
    }

    public void link(long task, String app, boolean add) {
        if (add) db.update("INSERT INTO task_app(task_id,app_key) VALUES(?,?)", task, app);
        else db.update("DELETE FROM task_app WHERE task_id=? AND app_key=?", task, app);
    }

    public String trigger(long task) {
        return db.queryForObject(
                "SELECT JSON_UNQUOTE(JSON_EXTRACT(preferences,?)) FROM local_profile WHERE id=1",
                String.class,
                "$.checkIns.\"" + task + "\"");
    }

    private Map<String, String> triggers() {
        return json.readValue(
                db.queryForObject(
                        "SELECT COALESCE(JSON_EXTRACT(preferences,'$.checkIns'),JSON_OBJECT()) FROM local_profile WHERE id=1",
                        String.class),
                new TypeReference<Map<String, String>>() {});
    }

    private void save(Map<String, String> values) {
        db.update(
                "UPDATE local_profile SET preferences=JSON_SET(preferences,'$.checkIns',CAST(? AS JSON)) WHERE id=1",
                json.writeValueAsString(values));
    }

    public void watch(long task, String app) {
        var values = triggers();
        if (app == null) values.remove(Long.toString(task));
        else values.put(Long.toString(task), app);
        save(values);
    }

    public void forget(String app) {
        db.update("DELETE FROM task_app WHERE app_key=?", app);
        var values = triggers();
        var linked = db.queryForList("SELECT DISTINCT task_id FROM task_app", String.class);
        if (values.entrySet().removeIf(e -> e.getValue().equals(app) || !linked.contains(e.getKey()))) save(values);
    }

    public long linkedMs(long task) {
        return db.queryForObject(
                """
        SELECT COALESCE(SUM(TIMESTAMPDIFF(MICROSECOND,a.start_at,a.end_at)) DIV 1000,0)
        FROM activity_event a JOIN task_session s ON a.session_id=s.id WHERE s.task_id=?
        """,
                Long.class,
                task);
    }

    public boolean eligible(long session, Instant now) {
        return Boolean.TRUE.equals(db.queryForObject(
                """
        SELECT NOT EXISTS(SELECT 1 FROM intervention WHERE kind=? OR
         (kind LIKE 'focus1:%' AND shown_at>?) OR
         (status='shown' AND shown_at>?))
        """,
                Boolean.class,
                "focus1:" + session,
                LocalDateTime.ofInstant(now.minusSeconds(1800), ZoneOffset.UTC),
                LocalDateTime.ofInstant(now.minusSeconds(300), ZoneOffset.UTC)));
    }

    public boolean current(long id) {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM intervention i LEFT JOIN feedback f ON f.prompt_id=i.id WHERE i.id=? AND i.status='shown' AND i.kind LIKE 'focus1:%' AND f.prompt_id IS NULL)",
                Boolean.class, id));
    }
}
