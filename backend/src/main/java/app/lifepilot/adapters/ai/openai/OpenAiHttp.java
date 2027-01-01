package app.lifepilot.adapters.ai.openai;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import tools.jackson.databind.*;

class OpenAiHttp {
    static final String AUTH = "https://auth.openai.com";
    static final String API = "https://api.openai.com/v1";

    static final class Failure extends RuntimeException {
        Failure(String code) {
            super(code);
        }
    }

    final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    OpenAiHttp(ObjectMapper json) {
        this.json = json;
    }

    static String encode(Map<String, String> values) {
        return values.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    static String required(JsonNode n, String name) {
        String v = n.path(name).asString("");
        if (v.isBlank()) throw new Failure("invalid");
        return v;
    }

    JsonNode grant(Map<String, String> form) throws Exception {
        return json.readTree(send(HttpRequest.newBuilder(URI.create(AUTH + "/api/accounts/oauth/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encode(form)))));
    }

    void revoke(String clientId, String refresh) throws Exception {
        String endpoint = required(
                json.readTree(send(HttpRequest.newBuilder(URI.create(AUTH + "/.well-known/openid-configuration")))),
                "revocation_endpoint");
        if (!endpoint.equals(AUTH + "/api/accounts/oauth/revoke")) throw new Failure("invalid");
        send(HttpRequest.newBuilder(URI.create(endpoint))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(
                        encode(Map.of("token", refresh, "token_type_hint", "refresh_token", "client_id", clientId)))));
    }

    String send(HttpRequest.Builder builder) throws Exception {
        var response =
                client.send(builder.timeout(Duration.ofSeconds(28)).build(), HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
            int code = response.statusCode();
            if (code != 200)
                throw new Failure(
                        switch (code) {
                            case 401, 403 -> "reauth";
                            case 429 -> "limit";
                            case 400 -> "rejected";
                            default -> "offline";
                        });
            // Cap both stalled SSE streams and oversized responses. Never log event bodies.
            var deadline = CompletableFuture.runAsync(
                    () -> {
                        try {
                            body.close();
                        } catch (IOException ignored) {
                        }
                    },
                    CompletableFuture.delayedExecutor(30, java.util.concurrent.TimeUnit.SECONDS));
            try {
                byte[] bytes = body.readNBytes(2097153);
                if (bytes.length > 2097152) throw new Failure("invalid");
                return new String(bytes, StandardCharsets.UTF_8);
            } finally {
                deadline.cancel(false);
            }
        }
    }
}
