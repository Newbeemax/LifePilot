package app.lifepilot.application.plan;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.plan.*;
import app.lifepilot.domain.plan.SchedulePreview.*;
import app.lifepilot.domain.plan.ScheduleRequest.Availability;
import app.lifepilot.domain.task.Task;
import app.lifepilot.domain.workspace.*;
import app.lifepilot.ports.plan.PlanRepository;
import app.lifepilot.ports.task.TaskRepository;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ScheduleUseCaseTest {
    private static final ZoneId ZONE = ZoneId.of("Australia/Melbourne");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 31);
    private static final PlanningContext CLOCK = new PlanningContext(at(8), ZONE);
    private static final TaskUseCase.Actor ACTOR =
            new TaskUseCase.Actor(new VerifiedAccount("fixture", VerifiedAccount.Verification.LOCAL));
    private final WorkspaceRepository workspaces = mock(WorkspaceRepository.class);
    private final TaskRepository tasks = mock(TaskRepository.class);
    private final PlanRepository plans = mock(PlanRepository.class);
    private final ScheduleUseCase service = new ScheduleUseCase(plans, tasks, workspaces, Clock.fixed(at(8), ZONE));

    private static Instant at(int hour) {
        return DAY.atTime(hour, 0).atZone(ZONE).toInstant();
    }

    private static TimeConstraint.Window hours(int a, int b) {
        return new TimeConstraint.Window(DAY.atTime(a, 0), DAY.atTime(b, 0));
    }

    private static final Availability HOURS = new Availability(true, List.of(hours(9, 12), hours(14, 17)), List.of());
    private static final TimeNormalizer.Preview NONE = new TimeNormalizer.Preview(List.of(), false);

    private void authorise() {
        when(workspaces.lockOwned(ACTOR.account())).thenReturn(Optional.of(new Workspace(ZONE, false, false)));
        when(plans.current(DAY))
                .thenReturn(new DailyPlan(DAY, 9, List.of(new DailyPlan.Entry(1, at(15), at(16), false))));
    }

    @Test
    void designExampleReplaysActualQwenEvidenceAndNeverWrites() throws IOException {
        authorise();
        try (var input = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(getClass().getResourceAsStream("/plan/interpret.jsonl")),
                StandardCharsets.UTF_8))) {
            String line = input.lines()
                    .filter(s -> s.contains("上午准备汇报两小时"))
                    .findFirst()
                    .orElseThrow();
            var sample = JsonMapper.builder().build().readValue(line, InterpretTimeUseCaseTest.Sample.class);
            var interpreted = new InterpretTimeUseCase(note -> Optional.of(sample.result()))
                    .preview(sample.note(), CLOCK, DAY, DayParts.defaults())
                    .orElseThrow();
            var preview = service.preview(ACTOR, CLOCK, DAY, HOURS, List.of(), interpreted);
            assertThat(preview.baseline().revision()).isEqualTo(9);
            assertThat(preview.capacity().orElseThrow()).isEqualTo(new Capacity(300, 180, 30, 90));
            assertThat(preview.decisions().stream()
                            .filter(x -> x.status() == Status.SCHEDULED)
                            .map(Decision::slot))
                    .containsExactly(
                            new TimeSlot(at(9), at(11)),
                            new TimeSlot(at(11), at(12)),
                            new TimeSlot(at(14), at(14).plusSeconds(1800)));
            assertThat(preview.decisions())
                    .filteredOn(d -> d.status() == Status.REVIEW)
                    .extracting(Decision::issue)
                    .containsExactly(TimeConstraint.Issue.TENTATIVE);
        }
        verify(plans).current(DAY);
        verifyNoMoreInteractions(plans);
        verifyNoInteractions(tasks);
    }

    @Test
    void readsPersistedStatePriorityAndParentWithoutAddingParent() {
        authorise();
        when(tasks.lock(3L))
                .thenReturn(Optional.of(new Task(3, new Task.Fields("Done", 3, null), Task.State.COMPLETED, 11L)));
        when(tasks.lock(4L))
                .thenReturn(Optional.of(new Task(4, new Task.Fields("Remaining", 1, at(10)), Task.State.PENDING, 11L)));
        var result = service.preview(
                ACTOR,
                CLOCK,
                DAY,
                HOURS,
                List.of(
                        new ScheduleUseCase.Selection(3, null, false, false),
                        new ScheduleUseCase.Selection(4, null, false, false)),
                NONE);
        assertThat(result.decisions()).extracting(Decision::status).containsExactly(Status.CLOSED, Status.SCHEDULED);
        assertThat(result.decisions().getLast().candidate().priority()).isOne();
        assertThat(result.decisions().getLast().slot().start()).isEqualTo(at(9));
        verify(tasks, never()).lock(11L);
        verify(plans, never()).append(any());
    }

    @Test
    void workspaceOwnershipAndClockMustStillMatchBeforeReadingPlans() {
        assertThatThrownBy(() -> service.preview(ACTOR, CLOCK, DAY, HOURS, List.of(), NONE))
                .isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        authorise();
        var yesterday = new PlanningContext(at(8).minus(Duration.ofDays(1)), ZONE);
        assertThatThrownBy(() -> service.preview(ACTOR, yesterday, DAY, HOURS, List.of(), NONE))
                .isInstanceOf(PlanUseCase.StalePlan.class);
        verifyNoInteractions(plans, tasks);
    }
}
