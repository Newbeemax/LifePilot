package app.lifepilot.adapters.ai;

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
public class LocalDraftModel implements DraftModel {
    private final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    public LocalDraftModel(ObjectMapper json) {
        this.json = json;
    }

    record Output(List<String> titles) {}

    @Override
    public List<String> propose(String text, String mode) {
        try {
            var token = Files.readString(Path.of(System.getenv("LOCALAPPDATA"), "LifePilot", "task-ai.token"))
                    .strip();
            if (!token.matches("[a-fA-F0-9]{64}")) return List.of();
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:18082/internal/v1/drafts"))
                    .timeout(Duration.ofSeconds(32))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            json.writeValueAsString(Map.of("mode", mode, "text", text))))
                    .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200 || response.body().length > 16384) return List.of();
            var titles = json.readValue(response.body(), Output.class).titles();
            if (titles.size() > 8
                    || ("split".equals(mode) && titles.size() < 2)
                    || titles.stream()
                            .anyMatch(s -> s.isBlank()
                                    || s.length() > 255
                                    || s.codePoints().anyMatch(Character::isISOControl))) return List.of();
            return List.copyOf(titles);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            // Do not log prompts, tokens or provider responses.
        }
        return List.of();
    }
}
