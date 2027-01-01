package app.lifepilot.application.goal;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import app.lifepilot.application.goal.GoalPreviewSession.*;
import app.lifepilot.application.task.TaskUseCase.Actor;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.goal.GoalSpec.*;
import app.lifepilot.ports.goal.GoalGateway;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class GoalPreviewSessionTest {
    private final Actor actor = mock(Actor.class);
    private final GoalCommitService store = mock(GoalCommitService.class);
    private final GoalGateway gateway = mock(GoalGateway.class);
    private final UUID id = UUID.randomUUID();
    private final Clock clock = mock(Clock.class);
    private final GoalPreviewSession session = new GoalPreviewSession(actor, store, gateway, clock, null);
    private final Draft draft = new Draft("goal", "Name", "", List.of(), List.of());

    private Command cmd(String action, String token) {
        return new Command(
                action,
                id,
                token == null ? null : UUID.fromString(token),
                "Name",
                "",
                0,
                draft,
                null,
                null,
                null,
                null);
    }

    @Test
    void expiryAndCancellation() {
        when(clock.instant()).thenReturn(Instant.EPOCH);
        var view = session.handle(actor, cmd("manual", null));
        assertThatThrownBy(() -> session.handle(mock(Actor.class), cmd("poll", null)))
                .isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        session.handle(actor, cmd("cancel", null));
        assertThat(session.handle(actor, cmd("save", view.token())).status()).isEqualTo("expired");
        session.handle(actor, cmd("manual", null));
        when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(600));
        assertThat(session.handle(actor, cmd("poll", null)).status()).isEqualTo("expired");
        verifyNoInteractions(store, gateway);
    }

    @Test
    void reviewTokenIsSingleUseAndReceiptIsReplayable() {
        when(clock.instant()).thenReturn(Instant.EPOCH);
        var offer = new GoalCommitService.Offer(actor, null, null, draft, List.of(), Map.of(), 0);
        when(store.review(actor, null, draft)).thenReturn(offer);
        when(store.save(actor, offer)).thenReturn(new Saved("12", "", List.of()));
        var initial = session.handle(actor, cmd("manual", null));
        var first = session.handle(actor, cmd("review", initial.token()));
        var second = session.handle(actor, cmd("review", first.token()));
        assertThat(session.handle(actor, cmd("save", first.token())).status()).isEqualTo("expired");
        verify(store, never()).save(any(), any());
        assertThat(session.handle(actor, cmd("save", second.token())).status()).isEqualTo("saved");
        assertThat(session.handle(actor, cmd("save", second.token())).status()).isEqualTo("saved");
        verify(store).save(actor, offer);
    }

    @Test
    void selectedDirectionOnlyAndNoWrites() throws Exception {
        when(clock.instant()).thenReturn(Instant.EPOCH);
        var choice = new Choice("Word counts", "Count text", "Count words", "Two words", 10, "Build");
        when(gateway.suggest("Name")).thenReturn(Optional.of(new Advice("goal", "model", List.of(choice))));
        when(gateway.expand("Name", choice)).thenReturn(Optional.empty());
        var choices = await(session.handle(actor, cmd("start", null)));
        var route = await(session.handle(actor, cmd("choose", choices.token())));
        assertThat(route.steps()).extracting(Step::title).containsExactly("Count words");
        assertThat(session.handle(actor, cmd("review", choices.token())).status())
                .isEqualTo("expired");
        verifyNoInteractions(store);
    }

    private View await(View view) throws Exception {
        for (int i = 0; i < 200 && view.status().equals("pending"); i++) {
            Thread.sleep(10);
            view = session.handle(actor, cmd("poll", null));
        }
        return view;
    }

    @Test
    void weeklyPreviewKeepsDaysDistinctAndNeverInventsTime() {
        var workspaces = mock(app.lifepilot.ports.workspace.WorkspaceRepository.class);
        var plans = mock(app.lifepilot.ports.plan.PlanRepository.class);
        var zone = ZoneId.of("UTC");
        var today = LocalDate.of(2027, 1, 1);
        when(workspaces.lockOwned(actor.account()))
                .thenReturn(Optional.of(new app.lifepilot.domain.workspace.Workspace(zone, false, false)));
        when(plans.current(any()))
                .thenAnswer(a -> new app.lifepilot.domain.plan.DailyPlan(a.getArgument(0), 0, List.of()));
        var service = new GoalCommitService(
                workspaces,
                null,
                null,
                null,
                plans,
                null,
                Clock.fixed(today.atStartOfDay(zone).toInstant(), zone));
        var hours = java.util.stream.IntStream.range(0, 7)
                .mapToObj(i -> new Hours(today.plusDays(i).toString(), "09:00", "18:00"))
                .toList();
        var steps = java.util.stream.IntStream.range(0, 7)
                .mapToObj(i -> new Step("Practice " + i, "Demo", 60))
                .toList();
        var offer = service.reviewWeek(actor, null, new Draft("actions", "Java", "Review", steps, hours));
        assertThat(offer.slots())
                .extracting(Slot::day)
                .containsExactlyElementsOf(hours.stream().map(Hours::day).toList());
        assertThat(service.reviewWeek(actor, null, new Draft("actions", "Java", "Review", steps, hours.subList(0, 2)))
                        .slots())
                .hasSize(2);
        assertThat(service.reviewWeek(actor, null, new Draft("actions", "Java", "Review", steps, List.of()))
                        .slots())
                .isEmpty();
    }
}
