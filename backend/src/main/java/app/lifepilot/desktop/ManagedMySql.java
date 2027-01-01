package app.lifepilot.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** One private MySQL child per workspace. Never install a system service or attach to an existing server. */
final class ManagedMySql implements AutoCloseable {
    static final int PORT = 13307;
    static final String URL = "jdbc:mysql://127.0.0.1:" + PORT
            + "/lifepilot?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=1500&socketTimeout=5000&sslMode=REQUIRED";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Path root;
    private final Path home;
    private final Path data;
    private final String shutdownKey = randomKey();
    private Process server;
    private boolean ready;

    ManagedMySql(Path root, Path home) {
        this.root = root;
        this.home = home;
        data = root.resolve("mysql");
    }

    private static String randomKey() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private Process launch(String... options) throws IOException {
        var args = new ArrayList<>(List.of(
                home.resolve("bin/mysqld.exe").toString(),
                "--no-defaults",
                "--console",
                "--basedir=" + home,
                "--datadir=" + data,
                "--skip-log-bin",
                "--mysqlx=OFF",
                "--local-infile=OFF",
                "--secure-file-priv=NULL",
                "--bind-address=127.0.0.1",
                "--port=" + PORT,
                "--max-connections=20",
                // The private, single-device instance does not use Performance Schema instrumentation.
                "--performance-schema=OFF",
                "--table-open-cache=256",
                "--table-definition-cache=400",
                "--innodb-buffer-pool-size=64M"));
        args.addAll(List.of(options));
        var process = new ProcessBuilder(args)
                .directory(home.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        process.getOutputStream().close();
        return process;
    }

    String start(Path migrations) throws Exception {
        var identity = root.resolve("store.id");
        boolean fresh = Files.notExists(data) && Files.notExists(identity);
        if (fresh) {
            Files.createDirectory(data);
            server = launch("--initialize");
            if (!server.waitFor(90, TimeUnit.SECONDS) || server.exitValue() != 0) {
                throw new IOException("MySQL initialization failed");
            }
        } else if (!Files.isRegularFile(identity)
                || !Files.isRegularFile(data.resolve("mysql.ibd"))
                || Files.isSymbolicLink(data)
                || !data.toRealPath().equals(data)) {
            throw new IOException("Incomplete MySQL workspace");
        }

        // Check ownership before MySQL can execute any bootstrap statements.
        if (!fresh) verifyStoreId(identity, data.resolve("auto.cnf"));
        String runtimeKey = randomKey();
        String migrationKey = randomKey();
        // Per-start keys stay out of arguments, environment and application logs.
        Path init = root.resolve("bootstrap.sql");
        Files.createFile(init);
        try {
            // Do not inherit broad read access to temporary bootstrap credentials.
            var acl = Files.getFileAttributeView(init, java.nio.file.attribute.AclFileAttributeView.class);
            var ownerOnly = java.nio.file.attribute.AclEntry.newBuilder()
                    .setType(java.nio.file.attribute.AclEntryType.ALLOW)
                    .setPrincipal(acl.getOwner())
                    .setPermissions(java.nio.file.attribute.AclEntryPermission.values())
                    .build();
            acl.setAcl(List.of(ownerOnly));
            Files.writeString(init, DesktopSchema.bootstrap(fresh, runtimeKey, migrationKey, shutdownKey));
            server = launch("--upgrade=NONE", "--init-file=" + init);
            try (var connection = awaitConnection(migrationKey)) {
                ready = true;
                Files.delete(init);
                String id = verifyInstance(connection);
                if (!fresh && !Files.readString(identity).equals(id))
                    throw new IOException("Unexpected MySQL identity");
                DesktopSchema.migrate(migrations, migrationKey, connection, fresh);
                if (fresh) Files.writeString(identity, id, StandardOpenOption.CREATE_NEW);
            }
            return runtimeKey;
        } finally {
            Files.deleteIfExists(init);
        }
    }

    static void verifyStoreId(Path marker, Path config) throws IOException {
        var properties = new Properties();
        try (var input = Files.newInputStream(config)) {
            properties.load(input);
        }
        String id = Files.readString(marker);
        if (!id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                || !id.equals(properties.getProperty("server-uuid"))) {
            throw new IOException("Unexpected MySQL identity");
        }
    }

    private Connection awaitConnection(String key) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (server.isAlive() && System.nanoTime() < deadline) {
            try {
                return DriverManager.getConnection(URL, "lp_migrator", key);
            } catch (SQLException e) {
                if (!"08S01".equals(e.getSQLState()) && !"08001".equals(e.getSQLState())) throw e;
                Thread.sleep(200);
            }
        }
        throw new IOException("MySQL startup failed");
    }

    private String verifyInstance(Connection connection) throws Exception {
        try (var stmt = connection.createStatement();
                var rows = stmt.executeQuery("SELECT @@datadir, @@server_uuid, VERSION()")) {
            if (!rows.next()
                    || !Files.isSameFile(data, Path.of(rows.getString(1)))
                    || !rows.getString(3).startsWith("8.4.")) {
                throw new IOException("Unexpected MySQL instance");
            }
            return rows.getString(2);
        }
    }

    CompletableFuture<Process> onExit() {
        return server.onExit();
    }

    @Override
    public void close() {
        if (server == null || !server.isAlive()) return;
        if (ready) {
            try (var connection =
                            DriverManager.getConnection(URL.replace("/lifepilot?", "/?"), "lp_stop", shutdownKey);
                    var statement = connection.createStatement()) {
                statement.execute("SHUTDOWN");
            } catch (SQLException ignored) {
                // The server can close the socket before JDBC receives a reply.
            }
        }
        try {
            if (!ready || !server.waitFor(30, TimeUnit.SECONDS)) {
                server.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            server.destroyForcibly();
        }
    }
}
