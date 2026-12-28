package app.lifepilot;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.support.GenericApplicationContext;

class RuntimeProfileTest {
    // Load Spring's actual profile and config tree without opening a database or a port.
    private GenericApplicationContext load(Path root) {
        var context = new GenericApplicationContext();
        TestPropertyValues.of("spring.profiles.active=desktop", "LIFEPILOT_RUNTIME_DIR=" + root)
                .applyTo(context);
        new ConfigDataApplicationContextInitializer().initialize(context);
        return context;
    }

    @Test
    void desktopUsesOnlyLocalServicesAndItsOwnSecrets(@TempDir Path dir) throws Exception {
        var root = dir.resolve("test data");
        var secrets = Files.createDirectories(root.resolve("secrets"));
        Files.writeString(secrets.resolve("spring.datasource.password"), "test-only");
        try (var context = load(root)) {
            var env = context.getEnvironment();
            assertThat(env.getProperty("server.address")).isEqualTo("127.0.0.1");
            var wire = new tools.jackson.databind.json.JsonMapper()
                    .readTree(Files.readString(Path.of("../contracts/v1/transport.json")));
            var origin = "http://" + env.getRequiredProperty("server.address") + ":"
                    + env.getRequiredProperty("server.port");
            assertThat(origin).isEqualTo(wire.get("java").get("desktopOrigin").asString());
            assertThat(env.getProperty("spring.datasource.url")).startsWith("jdbc:mysql://127.0.0.1:13307/lifepilot?");
            assertThat(env.getProperty("spring.datasource.password")).isEqualTo("test-only");
            assertThat(env.containsProperty("lifepilot.ai.base-url")).isFalse();
            assertThat(env.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
        }
    }

    @Test
    void missingSecretsNeverFallBackToDevelopment(@TempDir Path dir) {
        assertThatThrownBy(() -> load(dir))
                .isInstanceOf(org.springframework.boot.context.config.ConfigDataResourceNotFoundException.class);
    }
}
