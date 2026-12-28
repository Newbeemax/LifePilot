package app.lifepilot.api.plan;

import app.lifepilot.application.plan.PlanUseCase;
import app.lifepilot.application.task.TaskUseCase;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** The desktop previews edits locally and submits one explicit confirmation. */
@RestController
@RequestMapping("/api/v1/plans")
public class PlanController {
    private final PlanUseCase plans;

    public PlanController(PlanUseCase plans) {
        this.plans = plans;
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(requiredProperties = {"taskId", "start", "end", "estimated"})
    public record PlanItem(
            @NotNull @Pattern(regexp = "[1-9][0-9]{0,18}") String taskId,
            @Schema(types = {"string", "null"}) @Size(max = 5) String start,
            @Schema(types = {"string", "null"}) @Size(max = 5) String end,
            @NotNull Boolean estimated) {}

    public record PlanDay(
            @NotNull @Size(min = 10, max = 10) String day,
            @NotNull @Min(0) @Max(4294967295L) Long revision,
            @NotNull @Size(max = 100) List<@NotNull @Valid PlanItem> items) {
        PlanUseCase.Day input() {
            return new PlanUseCase.Day(
                    day,
                    revision,
                    items.stream()
                            .map(i -> new PlanUseCase.Item(i.taskId(), i.start(), i.end(), i.estimated()))
                            .toList());
        }

        static PlanDay from(PlanUseCase.Day day) {
            return new PlanDay(
                    day.day(),
                    day.revision(),
                    day.items().stream()
                            .map(i -> new PlanItem(i.taskId(), i.start(), i.end(), i.estimated()))
                            .toList());
        }
    }

    public record PlanBatch(@NotNull @Size(min = 1, max = 2) List<@NotNull @Valid PlanDay> days) {}

    @GetMapping("/{day}")
    public PlanBatch getPlan(HttpServletRequest request, @PathVariable String day) {
        return new PlanBatch(List.of(PlanDay.from(plans.load(actor(request), day))));
    }

    @PutMapping
    public PlanBatch confirmPlan(HttpServletRequest request, @Valid @RequestBody PlanBatch input) {
        var saved = plans.confirm(
                actor(request), input.days().stream().map(PlanDay::input).toList());
        return new PlanBatch(saved.stream().map(PlanDay::from).toList());
    }

    private static TaskUseCase.Actor actor(HttpServletRequest http) {
        var session = http.getSession(false);
        return TaskUseCase.Actor.require(session == null ? null : session.getAttribute("verifiedAccount"));
    }
}
