package app.lifepilot.desktop.transfer;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@Testcontainers
class TransferIT {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("lifepilot");

    @Test
    void roundTripAndRollback(@TempDir Path dir) throws Exception {
        String url = MYSQL.getJdbcUrl();
        url += (url.contains("?") ? "&" : "?") + "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
        var source = new DriverManagerDataSource(url, MYSQL.getUsername(), MYSQL.getPassword());
        var db = new JdbcTemplate(source);
        var scripts = Path.of("../db").toAbsolutePath().normalize();
        try (var c = source.getConnection()) {
            ScriptUtils.executeSqlScript(c, new FileSystemResource(scripts.resolve("V001__initial.sql")));
        }
        var root = new JdbcTemplate(new DriverManagerDataSource(url, "root", MYSQL.getPassword()));
        root.execute(
                "GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON lifepilotpreview.* TO 'test'@'%'");
        var stage = new PreviewStore(url, MYSQL.getUsername(), MYSQL.getPassword(), scripts);
        var store = new TransferStore(source);
        var owner = "local:test";
        db.update(
                "INSERT INTO local_profile(id,subject_id,zone_name,preferences) VALUES(1,?,'Australia/Melbourne',JSON_OBJECT('initiative','L1'))",
                owner);
        db.update("INSERT INTO goal(id,title) VALUES(7,'Learning')");
        db.update(
                "INSERT INTO task(id,goal_id,request_key,title,due_at) VALUES(2,7,UUID_TO_BIN(UUID()),'父任务','2026-12-28 11:33:12.123')");
        db.update(
                "INSERT INTO task(id,request_key,title,parent_id,state) VALUES(1,UUID_TO_BIN(UUID()),'Test','2','completed')");
        db.update(
                "INSERT INTO daily_plan(id,local_day,revision,is_current) VALUES(1,'2026-12-28',1,0),(2,'2026-12-28',2,1)");
        db.update("INSERT INTO plan_item(plan_id,task_id,position_no,start_at) VALUES(2,1,2,NOW(3)),(2,2,1,NULL)");
        db.update("INSERT INTO task_session(task_id,start_at,end_at) VALUES(1,NOW(3),NOW(3))");
        db.update("INSERT INTO outcome(task_id,decision,note,decided_at) VALUES(1,'completed','已完成 🎯',NOW(3))");
        // Exercise existing V001 fixed slots alongside an untimed child and a millisecond deadline.
        db.update(
                "UPDATE task SET fixed_start='2026-12-28 09:00:00.000',fixed_end='2026-12-28 10:00:00.000' WHERE id=2");
        var original = store.capture(owner);
        var file = dir.resolve("export.lpb");
        var key = UUID.randomUUID().toString().toCharArray();
        Archive.publish(file, original.encode(), key);
        byte[] raw = Archive.open(file, key);
        assertThatIOException().isThrownBy(() -> PortableData.decode(raw, "local:other"));
        var data = PortableData.decode(raw, owner);
        assertThat(stage.inspect(data))
                .containsEntry("task", 2)
                .containsEntry("goal", 1)
                .containsEntry("daily_plan", 2)
                .containsEntry("outcome", 1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM lifepilotpreview.task", Integer.class))
                .isZero();
        var before = store.before(data);
        db.update("UPDATE task SET title='new' WHERE id=1");
        assertThatIOException().isThrownBy(() -> store.replace(data, before));
        db.update("INSERT INTO consent VALUES('foreground',1,NOW(3))");
        var after = store.before(data);
        var invalid = new PortableData(
                owner,
                data.origin(),
                data.created(),
                data.zone(),
                data.initiative(),
                java.util.Arrays.copyOf(data.rows(), data.rows().length - 2));
        assertThatIOException().isThrownBy(() -> store.replace(invalid, after));
        assertThat(store.capture(owner).rows()).isEqualTo(after.rows());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM consent", Integer.class))
                .isOne();
        store.replace(data, after);
        assertThat(store.capture(owner).rows()).isEqualTo(original.rows());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM consent", Integer.class))
                .isZero();
        db.update("UPDATE local_profile SET preferences=JSON_SET(preferences,'$.transferId',UUID())");
        assertThatIOException().isThrownBy(() -> store.before(data));
        db.update("UPDATE local_profile SET preferences=JSON_OBJECT('initiative','L1')");
        assertThatIOException().isThrownBy(() -> store.before(data));
        try (var c = source.getConnection()) {
            PortableData.clear(c);
        }
        store.replace(data, store.before(data));
        assertThat(store.capture(owner).origin()).isEqualTo(original.origin());
        assertThat(store.capture(owner).rows()).isEqualTo(original.rows());
        assertThat(db.queryForObject(
                        "SELECT COUNT(*) FROM task WHERE id=2 AND fixed_start='2026-12-28 09:00:00' AND fixed_end='2026-12-28 10:00:00' AND due_at='2026-12-28 11:33:12.123'",
                        Integer.class))
                .isOne();
        assertThat(db.queryForObject(
                        "SELECT COUNT(*) FROM task WHERE id=1 AND fixed_start IS NULL AND fixed_end IS NULL AND due_at IS NULL",
                        Integer.class))
                .isOne();
        raw[3] = 2;
        assertThatIOException().isThrownBy(() -> PortableData.decode(raw, owner));
    }
}
