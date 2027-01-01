package app.lifepilot.api.task;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.application.task.TaskUseCase;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Validates external task IDs and UTC deadlines before invoking the authenticated use case. */
@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {
    private static final String STATE = "pending|active|paused|partial|completed|cancelled";
    private static final String ID = "[1-9][0-9]{0,18}";
    private static final String KEY = "[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}";
    private static final String UTC = "[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,3})?Z";
    private static final DateTimeFormatter MILLIS =
            new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    private final TaskUseCase tasks;

    public TaskController(TaskUseCase tasks) {
        this.tasks = tasks;
    }

    public record CreateTaskRequest(
            @NotBlank @Size(max = 255) String title,
            @NotNull @Pattern(regexp = KEY) String requestKey,
            @Min(1) @Max(3) @Schema(types = {"integer", "null"}) Integer priority,
            @Pattern(regexp = UTC) @Schema(types = {"string", "null"}) String dueAt) {}

    public record EditTaskRequest(
            @NotBlank @Size(max = 255) String title,
            @NotNull @Pattern(regexp = STATE) String expectedState,
            @Min(1) @Max(3) @Schema(types = {"integer", "null"}) Integer priority,
            @Pattern(regexp = UTC) @Schema(types = {"string", "null"}) String dueAt) {}

    public record ChangeTaskStateRequest(
            @NotNull @Pattern(regexp = STATE) String state,
            @NotNull @Pattern(regexp = STATE) String expectedState,
            @Size(max = 2000) @Schema(types = {"string", "null"}) String note) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(requiredProperties = {"id", "title", "state", "priority", "suggested", "dueAt", "parentId"})
    public record TaskResponse(
            String id,
            String title,
            String state,
            @Schema(types = {"integer", "null"}) Integer priority,
            int suggested,
            @Schema(types = {"string", "null"}) String dueAt,
            @Schema(types = {"string", "null"}) String parentId) {
        static TaskResponse from(TaskUseCase.Result result) {
            return new TaskResponse(
                    result.id(),
                    result.title(),
                    result.state(),
                    result.priority(),
                    result.suggested(),
                    result.dueAt() == null ? null : MILLIS.format(result.dueAt()),
                    result.parentId());
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(requiredProperties = {"items", "nextCursor", "hasMore"})
    public record TaskPageResponse(
            List<TaskResponse> items, @Schema(types = {"string", "null"}) String nextCursor, boolean hasMore) {}

    @GetMapping
    public TaskPageResponse list(
            HttpServletRequest http, @RequestParam(required = false) @Pattern(regexp = ID) String before) {
        var page = tasks.list(SessionAccess.actor(http), before == null ? null : id(before));
        return new TaskPageResponse(
                page.items().stream().map(TaskResponse::from).toList(), page.nextCursor(), page.nextCursor() != null);
    }

    @PostMapping
    @ApiResponse(responseCode = "201", description = "Task created", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "200", description = "Existing task for the same request", useReturnTypeSchema = true)
    public ResponseEntity<TaskResponse> create(HttpServletRequest http, @Valid @RequestBody CreateTaskRequest body) {
        var result = tasks.create(
                SessionAccess.actor(http),
                UUID.fromString(body.requestKey()),
                body.title(),
                body.priority(),
                deadline(body.dueAt()));
        var response = TaskResponse.from(result.task());
        return result.created()
                ? ResponseEntity.created(URI.create("/api/v1/tasks/" + response.id()))
                        .body(response)
                : ResponseEntity.ok(response);
    }

    @PutMapping("/{id}")
    public TaskResponse edit(
            HttpServletRequest http,
            @PathVariable @Pattern(regexp = ID) String id,
            @Valid @RequestBody EditTaskRequest body) {
        return TaskResponse.from(tasks.edit(
                SessionAccess.actor(http),
                id(id),
                body.expectedState(),
                body.title(),
                body.priority(),
                deadline(body.dueAt())));
    }

    @PatchMapping("/{id}/state")
    public TaskResponse changeState(
            HttpServletRequest http,
            @PathVariable @Pattern(regexp = ID) String id,
            @Valid @RequestBody ChangeTaskStateRequest body) {
        return TaskResponse.from(
                tasks.transition(SessionAccess.actor(http), id(id), body.expectedState(), body.state(), body.note()));
    }

    private static long id(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException invalid) {
            throw new ResponseStatusException(HttpStatus.valueOf(422));
        }
    }

    private static Instant deadline(String raw) {
        if (raw == null) return null;
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (DateTimeException invalid) {
            throw new ResponseStatusException(HttpStatus.valueOf(422));
        }
    }
}
