package app.lifepilot.desktop;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import org.flywaydb.core.Flyway;

/** Keep DDL, application writes and graceful shutdown on distinct, loopback-only identities. */
final class DesktopSchema {
    private DesktopSchema() {}

    private static final List<String> BUSINESS_TABLES = List.of(
            "local_profile",
            "consent",
            "excluded_app",
            "goal",
            "recurrence_rule",
            "skipped_day",
            "task",
            "task_dependency",
            "daily_plan",
            "plan_item",
            "task_session",
            "outcome",
            "intervention",
            "feedback",
            "task_app",
            "activity_event",
            "daily_activity");

    static String bootstrap(boolean fresh, String runtime, String migration, String stop) {
        return (fresh ? "CREATE DATABASE lifepilot CHARACTER SET utf8mb4;\n" : "")
                + "ALTER USER 'root'@'localhost' ACCOUNT LOCK;\n"
                + account("lp_migrator", migration, fresh)
                + account("lp_runtime", runtime, fresh)
                + account("lp_stop", stop, fresh)
                // The staging schema is disposable. The live schema still grants DML per table only.
                + "GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON lifepilotpreview.* TO 'lp_runtime'@'127.0.0.1';\n"
                + "GRANT SHUTDOWN ON *.* TO 'lp_stop'@'127.0.0.1';\n"
                + "GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP ON lifepilot.* TO 'lp_migrator'@'127.0.0.1' WITH GRANT OPTION;\n";
    }

    private static String account(String user, String key, boolean fresh) {
        if (!key.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid generated credential");
        return (fresh ? "CREATE" : "ALTER") + " USER '" + user + "'@'127.0.0.1' IDENTIFIED BY '" + key + "';\n";
    }

    static void migrate(Path scripts, String key, Connection connection, boolean fresh) throws Exception {
        var flyway = Flyway.configure()
                .dataSource(ManagedMySql.URL, "lp_migrator", key)
                .locations("filesystem:" + scripts)
                .cleanDisabled(true)
                .ignoreMigrationPatterns(new String[0])
                .validateMigrationNaming(true)
                .load();
        // Existing stores must not be re-baselined or upgraded without a verified rollback snapshot.
        if (fresh) flyway.migrate();
        flyway.validate();
        try (var statement = connection.createStatement()) {
            try (var tables = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='lifepilot'")) {
                if (!tables.next() || tables.getInt(1) != BUSINESS_TABLES.size() + 2)
                    throw new IOException("Unexpected schema");
            }
            for (String table : BUSINESS_TABLES) {
                statement.execute(
                        "GRANT SELECT, INSERT, UPDATE, DELETE ON lifepilot." + table + " TO 'lp_runtime'@'127.0.0.1'");
            }
        }
    }
}
