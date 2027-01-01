package app.lifepilot.adapters.ai.openai;

import static app.lifepilot.adapters.ai.openai.OpenAiHttp.*;

import app.lifepilot.adapters.ai.openai.CredentialVault.Session;
import app.lifepilot.diagnostics.Diagnostics;
import app.lifepilot.ports.goal.GoalCloud;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("desktop")
public final class ChatGptAccount implements GoalCloud {
    private final CredentialVault vault;
    private final OpenAiHttp http;
    private final PlanLogin login;
    private final AtomicLong tokens = new AtomicLong();
    private Session session;
    private boolean loaded;
    private volatile boolean busy;
    private volatile String issue = "";
    private volatile List<Model> models = List.of();
    private volatile boolean connected;
    private volatile long epoch;
    private Thread operation;

    public ChatGptAccount(ObjectMapper json) {
        vault = new CredentialVault(json);
        http = new OpenAiHttp(json);
        login = new PlanLogin(http);
    }

    @Override
    public synchronized String preference(String value) {
        try {
            var file = java.nio.file.Path.of(System.getenv("LIFEPILOT_RUNTIME_DIR"), "goal-model.txt");
            if (value == null)
                value = java.nio.file.Files.exists(file) ? java.nio.file.Files.readString(file) : "local";
            else if (valid(value)) java.nio.file.Files.writeString(file, value);
            return valid(value) ? value : "local";
        } catch (Exception e) {
            Diagnostics.warning("goal.preference", "PREFERENCE_FAILED");
            return "local";
        }
    }

    private static boolean valid(String value) {
        return value.matches("local|Auto|Fast|Standard|Deep|Expert|gpt-[a-zA-Z0-9._-]{1,90}");
    }

    // Account operations never block the desktop session lock while waiting for browser consent.
    @Override
    public synchronized Connection manage(String action) {
        if (action.equals("gptAbort") && operation != null) operation.interrupt();
        if (!busy && !action.equals("gptAbort") && (!action.equals("gptStatus") || !loaded)) {
            busy = true;
            issue = "";
            if (!action.equals("gptStatus")) {
                epoch++;
                models = List.of();
            }
            operation = Thread.ofVirtual().start(() -> {
                try {
                    perform(action);
                } catch (Exception e) {
                    issue = reason(e);
                    Diagnostics.warning("goal.connection", "GPT_" + issue.toUpperCase(Locale.ROOT));
                } finally {
                    synchronized (this) {
                        operation = null;
                        busy = false;
                    }
                }
            });
        }
        return new Connection(busy ? "connecting" : "connection", connected, models, issue, tokens.get());
    }

    static String reason(Exception e) {
        return e instanceof Failure ? e.getMessage() : e instanceof InterruptedException ? "denied" : "offline";
    }

    private synchronized void save(Session next) throws Exception {
        vault.save(next);
        session = next;
        connected = !next.refresh().isBlank();
    }

    private void perform(String action) throws Exception {
        synchronized (this) {
            if (!loaded) {
                session = vault.load();
                connected = session != null && !session.refresh().isBlank();
                loaded = true;
            }
        }
        if (action.equals("gptStatus")) return;
        if (action.equals("gptDisconnect")) {
            if (connected) {
                try {
                    http.revoke(session.client(), session.refresh());
                } catch (Exception e) {
                    issue = "revoke";
                }
                save(session.disconnected());
                preference("local");
                tokens.set(0);
            }
            return;
        }
        if (action.equals("gptLogin")) {
            Session next = login.connect(vault.host(), session);
            if (Thread.interrupted()) throw new InterruptedException();
            save(next);
        }
        String access = bearer(epoch);
        var raw = http.send(
                HttpRequest.newBuilder(URI.create(API + "/models")).header("Authorization", "Bearer " + access));
        models = catalog(http.json.readTree(raw));
        if (models.isEmpty()) throw new Failure("models");
    }

    static List<Model> catalog(JsonNode body) {
        var result = new LinkedHashMap<String, Model>();
        for (var row : body.path("models")) {
            String slug = row.path("slug").asString("");
            if (!row.path("visibility").asString("").equals("list") || !slug.matches("gpt-[a-zA-Z0-9._-]{1,90}"))
                continue;
            String label = row.path("display_name").asString(slug);
            result.putIfAbsent(slug, new Model(slug, label.isBlank() || label.length() > 100 ? slug : label));
            if (result.size() == 64) break;
        }
        return List.copyOf(result.values());
    }

    private final Object refreshLock = new Object();

    private String bearer(long generation) throws Exception {
        synchronized (refreshLock) {
            if (generation != epoch || !connected) throw new Failure("reauth");
            Session current = session;
            if (current.expires() <= Instant.now().getEpochSecond() + 60) {
                try {
                    current = login.refresh(current);
                } catch (Failure e) {
                    throw new Failure("reauth");
                }
                synchronized (this) {
                    if (generation != epoch) throw new Failure("reauth");
                    save(current);
                }
            }
            if (generation != epoch) throw new Failure("reauth");
            return current.access();
        }
    }

    @Override
    public synchronized Preview bind(String model) {
        long generation = epoch;
        return new ChatGptPreview(
                http,
                model,
                () -> {
                    if (busy
                            || generation != epoch
                            || models.stream().noneMatch(m -> m.slug().equals(model))) throw new Failure("models");
                    return bearer(generation);
                },
                () -> generation == epoch,
                tokens);
    }
}
