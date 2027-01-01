package app.lifepilot.adapters.ai.openai;

import static app.lifepilot.adapters.ai.openai.OpenAiHttp.*;

import app.lifepilot.adapters.ai.openai.CredentialVault.Session;
import com.sun.net.httpserver.HttpServer;
import java.awt.Desktop;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.security.oauth2.jwt.*;
import tools.jackson.databind.JsonNode;

/** Public native client. A new one-use loopback listener is created for every login. */
final class PlanLogin {
    private final OpenAiHttp http;

    PlanLogin(OpenAiHttp http) {
        this.http = http;
    }

    static String random() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static Map<String, String> callback(URI uri, String state, String client) {
        if (!uri.getPath().equals("/auth/callback") || uri.getRawQuery() == null) throw new Failure("invalid");
        var map = new HashMap<String, String>();
        for (String part : uri.getRawQuery().split("&")) {
            var pair = part.split("=", 2);
            if (pair.length != 2 || map.put(pair[0], URLDecoder.decode(pair[1], StandardCharsets.UTF_8)) != null)
                throw new Failure("invalid");
        }
        if (!state.equals(map.get("state")) || !AUTH.equals(map.getOrDefault("iss", AUTH)))
            throw new Failure("invalid");
        if (map.containsKey("error")) throw new Failure("denied");
        String issued = map.getOrDefault("client_id", client);
        if (issued == null
                || issued.isBlank()
                || issued.equals("dynamic_agent_client")
                || (client != null && !client.equals(issued))
                || map.getOrDefault("code", "").isBlank()) throw new Failure("invalid");
        return Map.of("client_id", issued, "code", map.get("code"));
    }

    Session connect(String host, Session old) throws Exception {
        String state = random(), nonce = random(), verifier = random();
        String challenge = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                        MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        var listener = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 4);
        var result = new CompletableFuture<Map<String, String>>();
        String redirect = "http://127.0.0.1:" + listener.getAddress().getPort() + "/auth/callback";
        listener.createContext("/auth/callback", exchange -> {
            boolean ok = false;
            try {
                if ("GET".equals(exchange.getRequestMethod()))
                    ok = result.complete(callback(exchange.getRequestURI(), state, old == null ? null : old.client()));
            } catch (Failure ex) {
                if ("denied".equals(ex.getMessage())) result.completeExceptionally(ex);
            } catch (IllegalArgumentException ignored) {
            }
            byte[] msg = (ok
                            ? "Return to LifePilot to finish connecting."
                            : "Sign-in not completed. Return to LifePilot.")
                    .getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Cache-Control", "no-store");
                exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
                exchange.sendResponseHeaders(ok ? 200 : 400, msg.length);
                exchange.getResponseBody().write(msg);
            }
        });
        listener.start();
        Map<String, String> answer;
        try {
            var params = new LinkedHashMap<String, String>();
            params.put("client_id", old == null ? "dynamic_agent_client" : old.client());
            if (old == null) params.put("agent_name_hint", "LifePilot");
            params.put("ext_agent_host_id", host);
            params.put("response_type", "code");
            params.put("redirect_uri", redirect);
            params.put("scope", "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct");
            params.put("resource", API);
            params.put("state", state);
            params.put("nonce", nonce);
            params.put("code_challenge_method", "S256");
            params.put("code_challenge", challenge);
            Desktop.getDesktop().browse(URI.create(AUTH + "/api/accounts/authorize?" + encode(params)));
            try {
                answer = result.get(180, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                throw new Failure("denied");
            }
        } finally {
            listener.stop(0);
        }
        String id = answer.get("client_id");
        var data = http.grant(Map.of(
                "grant_type",
                "authorization_code",
                "code",
                answer.get("code"),
                "client_id",
                id,
                "redirect_uri",
                redirect,
                "code_verifier",
                verifier,
                "resource",
                API));
        var decoder =
                NimbusJwtDecoder.withJwkSetUri(AUTH + "/.well-known/jwks.json").build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(AUTH));
        Jwt jwt = decoder.decode(required(data, "id_token"));
        if (jwt.getExpiresAt() == null
                || !jwt.getExpiresAt().isAfter(Instant.now())
                || jwt.getAudience() == null
                || !jwt.getAudience().contains(id)
                || !nonce.equals(jwt.getClaimAsString("nonce"))
                || jwt.getSubject() == null
                || jwt.getSubject().isBlank()
                || (old != null && !old.subject().equals(jwt.getSubject()))
                || (jwt.getAudience().size() > 1 && !id.equals(jwt.getClaimAsString("azp"))))
            throw new Failure("invalid");
        return credentials(data, id, jwt.getSubject(), null);
    }

    Session refresh(Session s) throws Exception {
        var data = http.grant(Map.of(
                "grant_type", "refresh_token", "refresh_token", s.refresh(), "client_id", s.client(), "resource", API));
        return credentials(data, s.client(), s.subject(), s);
    }

    static Session credentials(JsonNode data, String id, String subject, Session prior) {
        String scope = data.path("scope").asString(prior == null ? "" : prior.scope());
        if (!Arrays.asList(scope.split(" ")).containsAll(List.of("chatgpt.tokens.use.direct", "resource.invoke")))
            throw new Failure("denied");
        long seconds = data.path("expires_in").asLong(0);
        if (seconds <= 0) throw new Failure("invalid");
        return new Session(
                id,
                subject,
                required(data, "access_token"),
                prior != null && !data.has("refresh_token") ? prior.refresh() : required(data, "refresh_token"),
                Instant.now().getEpochSecond() + seconds,
                scope);
    }
}
