package app.lifepilot.desktop;

import app.lifepilot.desktop.transfer.TransferDialog;
import app.lifepilot.diagnostics.Diagnostics;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;

/** The native host owns stdin. Closing its pipe releases Spring before stopping MySQL. */
public final class DesktopRuntime {
    private DesktopRuntime() {}

    public static void run(Class<?> entry, boolean installed) throws Exception {
        Path root = directory("LIFEPILOT_RUNTIME_DIR");
        Path mysql = directory("LIFEPILOT_MYSQL_HOME");
        Path migrations = directory("LIFEPILOT_MIGRATIONS_DIR");
        try (var channel = FileChannel.open(
                        root.resolve("desktop.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                var lock = channel.tryLock();
                var startup = new StartupWindow()) {
            if (lock == null) throw new IOException("Desktop already running");
            checkPort(18081);
            checkPort(ManagedMySql.PORT);
            if (installed && !startup.prepare(root)) {
                System.out.println("LIFEPILOT_CANCELLED");
                return;
            }
            Path secrets = root.resolve("secrets");
            if (!Files.isRegularFile(secrets.resolve("lifepilot.local-login"))
                    || !Files.isRegularFile(secrets.resolve("lifepilot.token-sha256"))
                    || !Files.isRegularFile(migrations.resolve("V001__initial.sql"))) {
                throw new IOException("Desktop resources unavailable");
            }
            try (var database = new ManagedMySql(root, mysql)) {
                String password;
                try {
                    password = database.start(migrations);
                } catch (Exception failure) {
                    // Spring logging is not running yet. The native host recognises this fixed marker.
                    System.out.println("LIFEPILOT_MYSQL_START_FAILED");
                    throw failure;
                }
                var app = new SpringApplication(entry);
                app.setRegisterShutdownHook(false);
                app.addInitializers(ctx -> ctx.getEnvironment()
                        .getPropertySources()
                        .addFirst(new MapPropertySource(
                                "privateRuntime",
                                Map.of(
                                        "spring.datasource.password",
                                        password,
                                        "spring.datasource.url",
                                        ManagedMySql.URL,
                                        "spring.datasource.username",
                                        "lp_runtime",
                                        "server.address",
                                        "127.0.0.1",
                                        "server.port",
                                        18081))));
                try (var context =
                        app.run("--spring.profiles.active=desktop", "--spring.config.location=classpath:/")) {
                    var stop = java.util.concurrent.CompletableFuture.runAsync(() -> {
                        try {
                            System.in.read();
                        } catch (IOException ignored) {
                            // The parent closed the control pipe.
                        }
                    });
                    startup.close();
                    System.out.println("LIFEPILOT_DESKTOP_READY");
                    java.util.concurrent.CompletableFuture.anyOf(stop, database.onExit())
                            .join();
                    TrayNotice.shutdown();
                    TransferDialog.shutdown();
                    if (!stop.isDone()) {
                        Diagnostics.error("mysql.runtime", "DATABASE_EXITED");
                        throw new IOException("Database stopped unexpectedly");
                    }
                }
            }
        }
    }

    private static Path directory(String key) throws IOException {
        var raw = System.getenv(key);
        if (raw == null || !Path.of(raw).isAbsolute() || !Files.isDirectory(Path.of(raw))) {
            throw new IOException("Missing desktop directory");
        }
        return Path.of(raw).toRealPath();
    }

    private static void checkPort(int port) throws IOException {
        try (var socket = new ServerSocket()) {
            socket.setReuseAddress(false);
            socket.bind(new InetSocketAddress("127.0.0.1", port));
        }
    }
}
