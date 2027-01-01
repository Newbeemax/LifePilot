package app.lifepilot.adapters.ai.openai;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import app.lifepilot.domain.goal.GoalSpec.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class PlanAccessTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void onlyBoundCallbackCanProceed() {
        String uri = "/auth/callback?state=ok&code=abc&client_id=issued";
        assertThat(PlanLogin.callback(URI.create(uri), "ok", null)).containsEntry("client_id", "issued");
        for (String bad : List.of(
                uri + "&state=ok",
                uri.replace("ok", "bad"),
                uri + "&iss=invalid",
                uri.replace("issued", "dynamic_agent_client"),
                "/auth/callback?state=ok&code=abc",
                "/auth/callback?state=ok&error=access_denied")) {
            assertThatThrownBy(() -> PlanLogin.callback(URI.create(bad), "ok", null))
                    .isInstanceOf(OpenAiHttp.Failure.class);
        }
        assertThatThrownBy(() -> PlanLogin.callback(URI.create(uri), "ok", "different"))
                .isInstanceOf(OpenAiHttp.Failure.class);
    }

    @Test
    void planPermissionIsMandatoryAndRotatedCredentialsStayPrivate() {
        var reply = json.createObjectNode()
                .put("access_token", "example-access")
                .put("refresh_token", "example-refresh")
                .put("expires_in", 3600)
                .put("scope", "openid profile email");
        assertThatThrownBy(() -> PlanLogin.credentials(reply, "id", "sub", null))
                .hasMessage("denied");
        reply.put("scope", "resource.invoke chatgpt.tokens.use.direct");
        var first = PlanLogin.credentials(reply, "id", "sub", null);
        reply.remove("scope");
        reply.put("refresh_token", "rotated");
        var second = PlanLogin.credentials(reply, "id", "sub", first);
        assertThat(second.refresh()).isEqualTo("rotated");
        assertThat(second.toString()).doesNotContain("rotated", "example-access");
        assertThat(second.disconnected().refresh()).isEmpty();
    }

    @Test
    void onlyListedGptModelsAreSelectable() {
        var models = ChatGptAccount.catalog(
                json.readTree(
                        """
 {"models":[{"slug":"gpt-6-luna","display_name":"Luna","visibility":"list"},
 {"slug":"gpt-private","visibility":"hide"},{"slug":"other","visibility":"list"}]}
 """));
        assertThat(models).hasSize(1);
        assertThat(models.getFirst().label()).isEqualTo("Luna");
    }

    @Test
    void partialOrFailedStreamsCannotBeSaved() {
        var count = new AtomicLong();
        for (String body : List.of(
                "data: [DONE]",
                "data: {\"type\":\"response.incomplete\"}",
                "data: {\"type\":\"response.output_text.delta\",\"delta\":\"hello\"}")) {
            assertThatThrownBy(() -> ChatGptPreview.completed(json, body, count))
                    .isInstanceOf(OpenAiHttp.Failure.class);
        }
        assertThat(count.get()).isZero();
    }

    private String stream(Object output) {
        return "data: "
                + json.writeValueAsString(Map.of(
                        "type",
                        "response.completed",
                        "response",
                        Map.of(
                                "status",
                                "completed",
                                "usage",
                                Map.of("total_tokens", 150),
                                "output",
                                List.of(Map.of(
                                        "type",
                                        "message",
                                        "content",
                                        List.of(Map.of(
                                                "type", "output_text", "text", json.writeValueAsString(output))))))))
                + "\n\n";
    }

    @Test
    void exactlyTwoRequestsForAnApprovedPathAndNoRequestAfterCancel() throws Exception {
        var a = new Choice("Java", "Start", "Read", "Notes", 15, "Test");
        var b = new Choice("Data", "Start", "Try", "Proof", 10, "Review");
        var route = new Route(
                List.of("Java", "Test"), List.of(new Step("Read", "Notes", 15), new Step("Test", "Pass", 10)));
        var http = spy(new OpenAiHttp(json));
        doReturn(stream(Map.of("choices", List.of(a, b))), stream(route))
                .when(http)
                .send(any());
        var count = new AtomicLong();
        var preview = new ChatGptPreview(http, "gpt-example", () -> "sample", () -> true, count);
        assertThat(RecommendationValidator.checked(preview.suggest("Java").orElseThrow())
                        .choices())
                .hasSize(2);
        assertThat(RecommendationValidator.checked(preview.expand("Java", a).orElseThrow(), a))
                .isEqualTo(route);
        preview.cancel();
        assertThat(preview.suggest("Java")).isEmpty();
        verify(http, times(2)).send(any());
        assertThat(count.get()).isEqualTo(300);
    }

    @Test
    void noUnlistedModelOrSilentFallback() {
        var p = new ChatGptAccount(json).bind("gpt-unknown");
        assertThat(p.suggest("private")).isEmpty();
        assertThat(p.issue()).isEqualTo("models");
    }

    @Test
    void sevenDayExpansionAcceptsLongerSessionsWithoutEchoingStageNames() throws Exception {
        var http = spy(new OpenAiHttp(json));
        var choice = new Choice("Java", "Refresh", "Read", "Verify", 10, "Review");
        var steps = java.util.stream.IntStream.rangeClosed(1, 7)
                .mapToObj(i -> new Step("Exercise " + i, "Passing tests " + i, 60))
                .toList();
        doReturn(stream(Map.of("steps", steps)), stream(Map.of("steps", steps.subList(0, 5))))
                .when(http)
                .send(any());
        var p = new ChatGptPreview(http, "gpt-6-luna", () -> "sample", () -> true, new AtomicLong());
        assertThat(p.expand("我想复习java，帮我给出一个一周的方案", choice).orElseThrow())
                .isEqualTo(new Route(List.of("Java", "Review"), steps));
        assertThat(p.expand("one-week Java review", choice)).isEmpty();
        assertThat(p.issue()).isEqualTo("week");
        verify(http, times(2)).send(any());
    }

    @Test
    void fortnightNeedsFourteenConcreteSessions() throws Exception {
        for (String text : List.of("两周冲刺 PTE", "2个星期", "十四天", "14 days", "a two-week plan", "2 weeks"))
            assertThat(app.lifepilot.domain.goal.GoalPeriod.days(text)).isEqualTo(14);
        var http = spy(new OpenAiHttp(json));
        var choice = new Choice("PTE", "Practice", "Diagnostic", "Check", 20, "Mocks");
        var steps = java.util.stream.IntStream.rangeClosed(1, 14)
                .mapToObj(i -> new Step("Exercise " + i, "Score " + i, 45))
                .toList();
        doReturn(stream(Map.of("steps", steps.subList(0, 5))), stream(Map.of("steps", steps)))
                .when(http)
                .send(any());
        var preview = new ChatGptPreview(http, "gpt-6-luna", () -> "sample", () -> true, new AtomicLong());
        assertThat(preview.expand("两周冲刺 PTE", choice)).isEmpty();
        assertThat(preview.expand("PTE 14-day plan", choice).orElseThrow().steps())
                .hasSize(14);
    }

    @Test
    void invalidOrDuplicateContentIsNotAccepted() {
        var c = new Choice("Java", "Refresh", "Read", "Verify", 10, "Review");
        var step = new Step("Exercise", "Tests", 45);
        assertThatThrownBy(() -> RecommendationValidator.checkedPlan(
                        new Route(List.of("Java", "Review"), List.of(step, step)), c, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(app.lifepilot.domain.goal.GoalPeriod.days("两周后面试")).isEqualTo(14);
        assertThat(app.lifepilot.domain.goal.GoalPeriod.days("7-day plan")).isEqualTo(7);
    }
}
