package app.lifepilot.desktop;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesktopSchemaTest {
    @Test
    void mismatchedIdentityStopsBeforeRotatingCredentials(@TempDir Path dir) throws Exception {
        var identity = dir.resolve("store.id");
        var config = dir.resolve("auto.cnf");
        var id = UUID.randomUUID().toString();
        Files.writeString(identity, id);
        Files.writeString(config, "[auto]\nserver-uuid=" + id + "\n");
        ManagedMySql.verifyStoreId(identity, config);
        Files.writeString(identity, UUID.randomUUID().toString());
        assertThatIOException().isThrownBy(() -> ManagedMySql.verifyStoreId(identity, config));
    }

    @Test
    void restartNeverCreatesOrDropsDatabases() {
        var key = "a".repeat(64);
        var sql = DesktopSchema.bootstrap(false, key, key, key);
        assertThat(sql).doesNotContain("CREATE DATABASE", "DROP DATABASE", "CREATE USER", "GRANT ALL", "@'%'");
        assertThat(sql).contains("ALTER USER 'lp_runtime'@'127.0.0.1'");
        assertThatIllegalArgumentException().isThrownBy(() -> DesktopSchema.bootstrap(true, "bad", key, key));
    }
}
