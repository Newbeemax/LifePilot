package app.lifepilot.desktop.transfer;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.diagnostics.Diagnostics;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/** Installed desktop only. Accept a fixed operation and locale, never arbitrary files or SQL. */
@RestController
@Profile("desktop")
final class TransferController {
    private final TransferStore store;
    private final PreviewStore preview;
    private final AtomicBoolean busy = new AtomicBoolean();

    TransferController(
            DataSource db,
            @Value("${spring.datasource.url}") String url,
            @Value("${spring.datasource.username}") String user,
            @Value("${spring.datasource.password}") String password,
            @Value("${LIFEPILOT_MIGRATIONS_DIR:}") String scripts) {
        store = new TransferStore(db);
        preview = new PreviewStore(url, user, password, Path.of(scripts));
    }

    record Result(String status) {}

    @PostMapping("/api/v1/transfer/{mode}/{locale}")
    Result run(HttpServletRequest request, @PathVariable String mode, @PathVariable String locale) {
        var session = request.getSession(false);
        Diagnostics.action(mode);
        var actor = SessionAccess.actor(session);
        boolean save = mode.equals("export");
        if ((!save && !mode.equals("restore"))
                || !Set.of("en-AU", "zh-CN").contains(locale)
                || java.awt.GraphicsEnvironment.isHeadless()
                || !busy.compareAndSet(false, true)) return new Result("unavailable");
        long start = System.nanoTime();
        try {
            var dialog = new TransferDialog(locale.equals("zh-CN"));
            var file = dialog.choose(save);
            if (file == null) return new Result("cancelled");
            if (save && Files.exists(file)) return new Result("exists");
            var key = dialog.phrase(save);
            if (key == null) return new Result("cancelled");
            try {
                var owner = actor.account().subject();
                if (expired(start) || !actor.account().equals(session.getAttribute(SessionAccess.ACCOUNT)))
                    return new Result("cancelled");
                if (save) {

                    var data = store.capture(owner);
                    var bytes = data.encode();
                    PortableData.decode(bytes, owner);
                    Archive.publish(file, bytes, key);
                    return new Result("saved");
                }
                var data = PortableData.decode(Archive.open(file, key), owner);
                var before = store.before(data);
                var counts = preview.inspect(data);
                if (!dialog.confirm(data, counts) || expired(start)) return new Result("cancelled");
                if (!actor.account().equals(session.getAttribute(SessionAccess.ACCOUNT)))
                    return new Result("cancelled");
                store.replace(data, before);
                return new Result("restored");
            } finally {
                Arrays.fill(key, '\0');
            }
        } catch (TransferStore.WrongWorkspace mismatch) {
            Diagnostics.warning("transfer.restore", "WORKSPACE_MISMATCH");
            return new Result("conflict");
        } catch (Exception invalid) {
            Diagnostics.error(save ? "transfer.export" : "transfer.restore", save ? "WRITE_FAILED" : "RESTORE_FAILED");
            return new Result(save ? "write_failed" : "restore_failed");
        } finally {
            busy.set(false);
        }
    }

    private boolean expired(long start) {
        return System.nanoTime() - start > java.util.concurrent.TimeUnit.MINUTES.toNanos(10);
    }
}
