package app.lifepilot.adapters.ai;

import app.lifepilot.domain.goal.GoalSpec.*;
import app.lifepilot.domain.plan.InterpretedNote;
import app.lifepilot.ports.goal.GoalGateway;
import app.lifepilot.ports.plan.TimeInterpretationGateway;
import app.lifepilot.ports.task.DraftModel;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Fixed loopback companion. Never send the desktop session, login or activity data. */
@Component
@Profile("desktop")
public class LocalDraftModel implements DraftModel, TimeInterpretationGateway, GoalGateway {
    private final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    public LocalDraftModel(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public Optional<Advice> suggest(String note) {
        return request("goals", Map.of("text", note), Advice.class, 16384);
    }

    @Override
    public Optional<Route> expand(String note, Choice choice) {
        return request("goals/route", Map.of("text", note, "choice", choice), Route.class, 16384);
    }

    record Output(List<String> titles) {}

    /** Share the authenticated loopback transport with title generation. */
    private <T> Optional<T> request(String path, Map<String, ?> body, Class<T> type, int maxBytes) {
        try {
            var token = Files.readString(Path.of(System.getenv("LOCALAPPDATA"), "LifePilot", "task-ai.token"))
                    .strip();
            if (!token.matches("[a-fA-F0-9]{64}")) return Optional.empty();
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:18082/internal/v1/" + path))
                    .timeout(Duration.ofSeconds(32))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                    .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200 || response.body().length > maxBytes) return Optional.empty();
            return Optional.ofNullable(json.readValue(response.body(), type));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            // Do not log prompts, tokens or provider responses.
        }
        return Optional.empty();
    }

    @Override
    public Optional<InterpretedNote> interpret(String note) {
        return request("interpret", Map.of("text", note), InterpretedNote.class, 65536);
    }

    @Override
    public List<String> propose(String text, String mode) {
        var titles = request("drafts", Map.of("mode", mode, "text", text), Output.class, 16384)
                .map(Output::titles)
                .orElse(List.of());
        if (titles.size() > 8
                || ("split".equals(mode) && titles.size() < 2)
                || titles.stream()
                        .anyMatch(s -> s == null
                                || s.isBlank()
                                || s.length() > 255
                                || s.codePoints().anyMatch(Character::isISOControl))) return List.of();
        return List.copyOf(titles);
    }
}
