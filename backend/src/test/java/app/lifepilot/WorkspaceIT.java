package app.lifepilot;

import static app.lifepilot.domain.workspace.VerifiedAccount.Verification.*;
import static org.assertj.core.api.Assertions.*;

import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.workspace.VerifiedAccount;
import app.lifepilot.domain.workspace.Workspace;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class WorkspaceIT {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4").withDatabaseName("workspace_fixture");

    static final VerifiedAccount OWNER = new VerifiedAccount("PRIVATE_FIXTURE_甲", ONLINE);
    static final VerifiedAccount RETURNING = new VerifiedAccount(OWNER.subject(), OFFLINE);
    static final VerifiedAccount OTHER = new VerifiedAccount("private_fixture_甲", ONLINE);
    static final ZoneId MELBOURNE = ZoneId.of("Australia/Melbourne");
    static final ZoneId UTC = ZoneId.of("UTC");

    @TestConfiguration
    static class FixedTime {
        @Bean
        @Primary
        Clock testClock() {
            // Already the next day in Melbourne, during daylight saving.
            return Clock.fixed(Instant.parse("2026-12-01T13:05:00Z"), ZoneOffset.UTC);
        }
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry props) {
        props.add(
                "lifepilot.token-sha256",
                () -> UUID.randomUUID().toString().replace("-", "").repeat(2));
        props.add("spring.datasource.url", mysql::getJdbcUrl);
        props.add("spring.datasource.username", mysql::getUsername);
        props.add("spring.datasource.password", mysql::getPassword);
    }

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
                .locations("filesystem:" + Path.of("../db").toAbsolutePath().normalize())
                .cleanDisabled(true)
                .load()
                .migrate();
    }

    @Autowired
    WorkspaceUseCase workspaces;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void emptyFixture() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("workspace_fixture");
        jdbc.update("DELETE FROM consent");
        jdbc.update("DELETE FROM goal");
        jdbc.update("DELETE FROM local_profile");
    }

    @Test
    void onlineFirstOpenAndOfflineReopenPreserveExistingSettings() {
        assertThat(workspaces.open(OWNER, MELBOURNE)).isEqualTo(new Workspace(MELBOURNE, true, true));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM consent", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM activity_event", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT last_prompt_day FROM local_profile", LocalDate.class))
                .isNull();
        jdbc.update("UPDATE local_profile SET preferences = JSON_OBJECT('initiative','L0','custom',42)");
        assertThat(workspaces.open(RETURNING, UTC)).isEqualTo(new Workspace(MELBOURNE, true, false));
        assertThat(workspaces.open(OWNER, UTC)).isEqualTo(new Workspace(MELBOURNE, true, false));
        assertThat(workspaces.claimDailyPrompt(OWNER)).isFalse();
        assertThat(jdbc.queryForObject("SELECT preferences ->> '$.custom' FROM local_profile", String.class))
                .isEqualTo("42");
        assertThat(jdbc.queryForObject("SELECT last_prompt_day FROM local_profile", LocalDate.class))
                .isNull();
    }

    @Test
    void cannotProvisionOfflineOrConsumePromptBeforeBinding() {
        assertThatThrownBy(() -> workspaces.open(RETURNING, UTC)).isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        assertThatThrownBy(() -> workspaces.claimDailyPrompt(OWNER)).isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM local_profile", Integer.class))
                .isZero();
    }

    @Test
    void differentAccountCannotReadReplaceOrPrompt(CapturedOutput logs) {
        workspaces.open(OWNER, MELBOURNE);
        for (var other : new VerifiedAccount[] {OTHER, new VerifiedAccount(OTHER.subject(), OFFLINE)}) {
            assertThatThrownBy(() -> workspaces.open(other, UTC))
                    .isInstanceOf(WorkspaceUseCase.AccessDenied.class)
                    .hasNoCause()
                    .hasMessageNotContaining(OWNER.subject())
                    .hasMessageNotContaining(other.subject());
            assertThatThrownBy(() -> workspaces.claimDailyPrompt(other))
                    .isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        }
        assertThat(workspaces.open(RETURNING, UTC).zone()).isEqualTo(MELBOURNE);
        assertThat(workspaces.claimDailyPrompt(RETURNING)).isTrue();
        assertThat(logs.getAll()).doesNotContain(OWNER.subject(), OTHER.subject());
    }

    @Test
    void orphanedDataRollsBackTheNewProfile() {
        jdbc.update("INSERT INTO goal(title) VALUES (?)", "original");
        assertThatThrownBy(() -> workspaces.open(OWNER, UTC)).isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM local_profile", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT title FROM goal", String.class)).isEqualTo("original");
    }

    @Test
    void dailyClaimUsesSavedZoneAndNeverMovesBackwards() {
        workspaces.open(OWNER, MELBOURNE);
        jdbc.update("UPDATE local_profile SET last_prompt_day='2026-12-01'");
        assertThat(workspaces.claimDailyPrompt(OWNER)).isTrue();
        assertThat(jdbc.queryForObject("SELECT last_prompt_day FROM local_profile", LocalDate.class))
                .isEqualTo(LocalDate.of(2026, 12, 2));
        workspaces.open(RETURNING, UTC);
        assertThat(workspaces.claimDailyPrompt(RETURNING)).isFalse();
        jdbc.update("UPDATE local_profile SET last_prompt_day='2026-12-03'");
        assertThat(workspaces.claimDailyPrompt(OWNER)).isFalse();
        assertThat(jdbc.queryForObject("SELECT last_prompt_day FROM local_profile", LocalDate.class))
                .isEqualTo(LocalDate.of(2026, 12, 3));
    }

    @Test
    void concurrentFirstOpenForSameAccountIsIdempotent() throws Exception {
        assertThat(race(() -> attemptOpen(OWNER), () -> attemptOpen(OWNER))).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM local_profile", Integer.class))
                .isOne();
        assertThat(race(() -> workspaces.claimDailyPrompt(OWNER), () -> workspaces.claimDailyPrompt(RETURNING)))
                .isOne();
    }

    @Test
    void competingAccountsCannotBothBindTheSameSchema() throws Exception {
        assertThat(race(() -> attemptOpen(OWNER), () -> attemptOpen(OTHER))).isOne();
        assertThat(attemptOpen(OWNER)).isNotEqualTo(attemptOpen(OTHER));
    }

    @Test
    void reconnectKeepsTheBindingAndDoesNotResetTodaysPrompt() throws Exception {
        workspaces.open(OWNER, MELBOURNE);
        assertThat(workspaces.claimDailyPrompt(OWNER)).isTrue();
        Long firstConnection = jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);
        jdbc.getDataSource()
                .unwrap(com.zaxxer.hikari.HikariDataSource.class)
                .getHikariPoolMXBean()
                .softEvictConnections();
        assertThat(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class)).isNotEqualTo(firstConnection);
        assertThat(workspaces.open(RETURNING, UTC).zone()).isEqualTo(MELBOURNE);
        assertThat(workspaces.claimDailyPrompt(RETURNING)).isFalse();
        assertThatThrownBy(() -> workspaces.open(OTHER, UTC)).isInstanceOf(WorkspaceUseCase.AccessDenied.class);
    }

    @Test
    void missingOrUnsupportedPreferencesNeverTriggerAPrompt() {
        workspaces.open(OWNER, UTC);
        for (String json : new String[] {"{}", "{\"initiative\":true}", "{\"initiative\":\"unknown\"}"}) {
            jdbc.update("UPDATE local_profile SET preferences = ?", json);
            assertThat(workspaces.open(RETURNING, MELBOURNE).dailyPromptEnabled())
                    .isFalse();
            assertThat(workspaces.claimDailyPrompt(RETURNING)).isFalse();
        }
        assertThat(jdbc.queryForObject("SELECT last_prompt_day FROM local_profile", LocalDate.class))
                .isNull();
    }

    @Test
    void savedConsentWithoutAnOwnerIsNeverAssignedToANewIdentity() {
        jdbc.update("INSERT INTO consent(scope,enabled,changed_at) VALUES ('foreground',TRUE,UTC_TIMESTAMP(3))");
        assertThatThrownBy(() -> workspaces.open(OWNER, UTC)).isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM local_profile", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT enabled FROM consent WHERE scope='foreground'", Boolean.class))
                .isTrue();
    }

    private boolean attemptOpen(VerifiedAccount account) {
        try {
            workspaces.open(account, UTC);
            return true;
        } catch (WorkspaceUseCase.AccessDenied denied) {
            return false;
        }
    }

    private static int race(Callable<Boolean> left, Callable<Boolean> right) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return left.call();
            });
            var b = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return right.call();
            });
            return (a.get(15, TimeUnit.SECONDS) ? 1 : 0) + (b.get(15, TimeUnit.SECONDS) ? 1 : 0);
        }
    }
}
