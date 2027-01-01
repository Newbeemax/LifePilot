package app.lifepilot.api.task;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.application.task.DraftPreview;
import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.diagnostics.Diagnostics;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/** The model only produces titles. Only a separate, explicit submission creates tasks. */
@RestController
@Profile("desktop")
public class DraftController {
    private final DraftPreview previews;
    private final TaskUseCase tasks;

    public DraftController(DraftPreview previews, TaskUseCase tasks) {
        this.previews = previews;
        this.tasks = tasks;
    }

    public record Request(
            @NotNull @Pattern(regexp = "generate|poll|confirm") String action,
            @Pattern(regexp = "extract|split") String mode,
            @Pattern(regexp = "[0-9a-f-]{36}") String id,
            @Size(max = 1000) String text,
            @Size(min = 1, max = 8) List<TaskUseCase.@NotNull Entry> items) {
        @com.fasterxml.jackson.annotation.JsonIgnore
        @AssertTrue
        public boolean isValidShape() {
            return action != null
                    && action.equals("confirm") == (items != null)
                    && action.equals("confirm") == (id == null)
                    && action.equals("poll") == (mode == null)
                    && action.equals("generate") == (text != null)
                    && (text == null || !text.isBlank());
        }
    }

    @PostMapping("/api/v1/drafts")
    public DraftPreview.View handle(HttpServletRequest http, @Valid @RequestBody Request cmd) {
        var session = http.getSession(false);
        Diagnostics.action(cmd.action());
        var actor = SessionAccess.actor(session);
        if ("confirm".equals(cmd.action())) {
            tasks.confirm(actor, cmd.items(), "split".equals(cmd.mode()));
            return new DraftPreview.View("saved");
        }
        tasks.checkAccess(actor);
        var job = (DraftPreview.Job) session.getAttribute("draftPreview");
        if ("generate".equals(cmd.action())) {
            if (job != null && !job.result().isDone()) return new DraftPreview.View("busy");
            job = previews.start(cmd.id(), cmd.text(), cmd.mode());
            session.setAttribute("draftPreview", job);
        }
        return job == null ? new DraftPreview.View("unavailable") : job.poll(cmd.id());
    }
}
