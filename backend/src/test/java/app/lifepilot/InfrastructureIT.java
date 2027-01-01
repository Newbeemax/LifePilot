package app.lifepilot;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(InfrastructureIT.Probe.class)
@ExtendWith(OutputCaptureExtension.class)
class InfrastructureIT {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4");

    static final String TOKEN = UUID.randomUUID().toString();
    static final String AUTH = "Bearer " + TOKEN;
    static final Path DB = Path.of("../db").toAbsolutePath().normalize();

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry props) throws Exception {
        String hash =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(TOKEN.getBytes()));
        props.add("lifepilot.token-sha256", () -> hash);
        props.add("spring.datasource.url", mysql::getJdbcUrl);
        props.add("spring.datasource.username", mysql::getUsername);
        props.add("spring.datasource.password", mysql::getPassword);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @RestController
    static class Probe {
        record Input(@NotBlank String value) {}

        @PostMapping("/api/v1/_probe")
        void check(@Valid @RequestBody Input input) {}

        @GetMapping("/api/v1/_probe/duplicate")
        void duplicate() {
            throw new org.springframework.dao.DuplicateKeyException("PRIVATE_FIXTURE");
        }

        @GetMapping("/api/v1/_probe/unavailable")
        void unavailable() {
            throw new org.springframework.dao.DataAccessResourceFailureException("PRIVATE_FIXTURE");
        }

        @GetMapping("/api/v1/_probe")
        void fail() {
            throw new IllegalStateException("PRIVATE_FIXTURE");
        }
    }

    @Autowired
    MockMvc http;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    SqlSessionFactory sessions;

    @Test
    void boundary(CapturedOutput logs) throws Exception {
        http.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
        http.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
        http.perform(get("/v3/api-docs").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.traceId")
                        .exists());
        http.perform(get("/api/v1/_probe").header("Authorization", "Bearer PRIVATE_FIXTURE"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        http.perform(get("/actuator/env").header("Authorization", AUTH))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        http.perform(get("/api/v1/missing").header("Authorization", AUTH)).andExpect(status().isNotFound());
        http.perform(post("/api/v1/_probe")
                        .header("Authorization", AUTH)
                        .contentType("application/json")
                        .content("PRIVATE_FIXTURE"))
                .andExpect(status().isBadRequest());
        http.perform(post("/api/v1/_probe")
                        .header("Authorization", AUTH)
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.violations[0].field").value("value"));
        var result = http.perform(get("/api/v1/_probe?secret=PRIVATE_FIXTURE").header("Authorization", AUTH))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("INTERNAL"))
                .andReturn()
                .getResponse();
        assertThat(result.getContentAsString())
                .contains(result.getHeader("X-Trace-Id"))
                .doesNotContain("PRIVATE_FIXTURE");
        assertThat(logs.getAll())
                .contains(result.getHeader("X-Trace-Id"), "ERROR", "WARN", "INTERNAL", "operation", "failure")
                .doesNotContain(TOKEN, "PRIVATE_FIXTURE");
    }

    @Test
    void conflictAndDependencyFailures() throws Exception {
        for (String path : java.util.List.of("duplicate", "unavailable")) {
            http.perform(get("/api/v1/_probe/" + path).header("Authorization", AUTH))
                    .andExpect(status().is(path.equals("duplicate") ? 409 : 503))
                    .andExpect(jsonPath("$.code").value(path.equals("duplicate") ? "CONFLICT" : "UNAVAILABLE"));
        }
    }

    private static final Path CONTRACTS = Path.of("../contracts/v1");

    @Autowired
    tools.jackson.databind.ObjectMapper mapper;

    @Test
    void publishedApiMatchesCheckedInSnapshot() throws Exception {
        var expected = mapper.readTree(java.nio.file.Files.readString(Path.of("openapi.json")));
        var response = http.perform(get("/v3/api-docs").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        var actual = mapper.readTree(response.getContentAsByteArray());
        // The MockMvc server address differs from the workstation address.
        for (String field : java.util.List.of("openapi", "info", "security", "paths", "components")) {
            assertThat(actual.get(field)).as("OpenAPI %s", field).isEqualTo(expected.get(field));
        }
    }

    @Test
    void transportExamplesMatchJavaSerializationAndTraceHeaders() throws Exception {
        var transport = mapper.readTree(java.nio.file.Files.readString(CONTRACTS.resolve("transport.json")));
        var javaApi = transport.get("java");
        var examples = mapper.readTree(java.nio.file.Files.readString(CONTRACTS.resolve("examples.json")));
        var example = examples.get("javaProblem");
        var result = http.perform(post(javaApi.get("prefix").asString() + "_probe")
                        .header("Authorization", javaApi.get("auth").asString() + " " + TOKEN)
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content()
                        .contentTypeCompatibleWith(
                                javaApi.get("problemMediaType").asString()))
                .andReturn()
                .getResponse();
        var problem = mapper.readTree(result.getContentAsByteArray());
        for (String field : java.util.List.of("type", "code", "status", "title", "detail", "violations")) {
            assertThat(problem.get(field)).as("ProblemDetail %s", field).isEqualTo(example.get(field));
        }
        String trace = result.getHeader(javaApi.get("traceHeader").asString());
        assertThat(UUID.fromString(trace).toString())
                .isEqualTo(problem.get("traceId").asString());
        assertThat(problem.get("instance").asString()).isEqualTo("urn:uuid:" + trace);
        var scalars = examples.get("scalars");
        assertThat(scalars.get("id").asString()).isEqualTo(Long.toString(Long.MAX_VALUE));
        assertThat(java.time.Instant.parse(scalars.get("instant").asString()).toString())
                .isEqualTo(scalars.get("instant").asString());
        assertThat(java.time.LocalDate.parse(scalars.get("date").asString()).toString())
                .isEqualTo(scalars.get("date").asString());
        java.time.ZoneId.of(scalars.get("zone").asString());
        UUID.fromString(scalars.get("key").asString());
    }

    @Test
    void stableCodesAndInternalOriginMatchTransport() throws Exception {
        var compose = org.springframework.core.io.support.PropertiesLoaderUtils.loadAllProperties(
                "application-compose.properties");
        var origin = compose.getProperty("lifepilot.ai.base-url");
        var wire = mapper.readTree(java.nio.file.Files.readString(CONTRACTS.resolve("transport.json")));
        assertThat(origin).isEqualTo(wire.get("ai").get("origin").asString());
        try {
            org.slf4j.MDC.put("traceId", UUID.randomUUID().toString());
            for (var entry : wire.get("java").get("errors").properties()) {
                var problem = app.lifepilot.api.Failures.problem(Integer.parseInt(entry.getKey()), java.util.List.of());
                assertThat(problem.getProperties().get("code"))
                        .isEqualTo(entry.getValue().asString());
            }
        } finally {
            org.slf4j.MDC.remove("traceId");
            org.slf4j.MDC.remove("code");
        }
    }

    @Test
    void migrationAndRollback() throws Exception {
        var fly = Flyway.configure()
                .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
                .locations("filesystem:" + DB)
                .cleanDisabled(true)
                .load();
        assertThat(fly.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(fly.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject(
                        "select count(*) from information_schema.tables where table_schema=database()", Integer.class))
                .isEqualTo(19);
        try (var session = sessions.openSession()) {
            assertThat(session.getMapper(app.lifepilot.adapters.mysql.SchemaProbe.class)
                            .version())
                    .isEqualTo(1);
        }
        assertThat(sessions.getConfiguration().isMapUnderscoreToCamelCase()).isTrue();
        tx.executeWithoutResult(s -> {
            jdbc.update("insert into goal(title) values (?)", "fixture");
            s.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("select count(*) from goal", Integer.class))
                .isZero();
        assertThatThrownBy(() -> jdbc.update("insert into task_dependency(prior_id,next_id) values (1,1)"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        var gate = new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.Callable<Integer> write = () -> {
            gate.await(5, java.util.concurrent.TimeUnit.SECONDS);
            try {
                return jdbc.update("insert into daily_plan(local_day,revision,is_current) values ('2026-12-01',1,1)");
            } catch (org.springframework.dao.DuplicateKeyException conflict) {
                return 0;
            }
        };
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = workers.submit(write);
            var b = workers.submit(write);
            assertThat(a.get() + b.get()).isEqualTo(1);
        }
        try (var old = new MySQLContainer("mysql:8.4")) {
            old.start();
            try (var conn = old.createConnection("")) {
                ScriptUtils.executeSqlScript(conn, new FileSystemResource(DB.resolve("V001__initial.sql")));
            }
            var baseline = Flyway.configure()
                    .dataSource(old.getJdbcUrl(), old.getUsername(), old.getPassword())
                    .locations("filesystem:" + DB)
                    .baselineVersion("1")
                    .load();
            baseline.baseline();
            assertThat(baseline.migrate().migrationsExecuted).isZero();
            baseline.validate();
            try (var conn = old.createConnection("");
                    var st = conn.createStatement();
                    var rs = st.executeQuery(
                            "select count(*) from information_schema.tables where table_schema=database()")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(19);
            }
        }
    }
}
