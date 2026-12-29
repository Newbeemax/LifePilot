package app.lifepilot.desktop.transfer;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.Map;
import org.flywaydb.core.Flyway;

/** Separate, constraint-checked V001 schema. Preview rows are never committed. */
record PreviewStore(String url, String user, String password, Path scripts) {
    @Override
    public String toString() {
        return "PreviewStore";
    }

    Map<String, Integer> inspect(PortableData data) throws Exception {
        try (var c = DriverManager.getConnection(url, user, password);
                var s = c.createStatement()) {
            s.execute("CREATE DATABASE IF NOT EXISTS lifepilotpreview CHARACTER SET utf8mb4");
        }
        String target = url.replace("/lifepilot?", "/lifepilotpreview?");
        if (target.equals(url)) throw new IllegalStateException();
        Flyway.configure()
                .dataSource(target, user, password)
                .locations("filesystem:" + scripts)
                .cleanDisabled(true)
                .validateMigrationNaming(true)
                .load()
                .migrate();
        try (var c = DriverManager.getConnection(target, user, password)) {
            if (!"lifepilotpreview".equals(c.getCatalog())) throw new IllegalStateException();
            c.setAutoCommit(false);
            try {
                return data.load(c);
            } finally {
                c.rollback();
            }
        }
    }
}
