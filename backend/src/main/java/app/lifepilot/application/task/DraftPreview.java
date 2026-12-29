package app.lifepilot.application.task;

import app.lifepilot.ports.task.DraftModel;
import java.util.List;
import java.util.concurrent.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Do inference off the session request path, without a database transaction. */
@Service
@Profile("desktop")
public class DraftPreview {
    private final DraftModel model;

    public DraftPreview(DraftModel model) {
        this.model = model;
    }

    public record View(String status, List<String> titles) {
        public View(String status) {
            this(status, List.of());
        }
    }

    public record Job(String id, CompletableFuture<List<String>> result) {
        public View poll(String requested) {
            if (!id.equals(requested)) return new View("unavailable");
            var titles = result.getNow(null);
            if (titles == null) return new View("pending");
            return titles.isEmpty() ? new View("unavailable") : new View("ready", titles);
        }
    }

    public Job start(String id, String text, String mode) {
        var future = CompletableFuture.supplyAsync(() -> model.propose(text, mode))
                .completeOnTimeout(List.of(), 35, TimeUnit.SECONDS)
                .exceptionally(error -> List.of());
        // Expire abandoned results even if the login remains active.
        CompletableFuture.delayedExecutor(60, TimeUnit.SECONDS).execute(() -> future.obtrudeValue(List.of()));
        return new Job(id, future);
    }
}
