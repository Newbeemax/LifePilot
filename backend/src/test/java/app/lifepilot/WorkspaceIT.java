package app.lifepilot;

import static app.lifepilot.domain.workspace.VerifiedAccount.Verification.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import app.lifepilot.application.goal.*;
import app.lifepilot.application.plan.*;
import app.lifepilot.application.plan.AiPlanSession.Command;
import app.lifepilot.application.plan.AiPlanUseCase.*;
import app.lifepilot.application.task.TaskUseCase;
import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.goal.GoalSpec;
import app.lifepilot.domain.workspace.VerifiedAccount;
import app.lifepilot.domain.workspace.Workspace;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class WorkspaceIT {
    @Autowired
    GoalCommitService goalStore;

    @Test
    void goalReviewIsReadOnlyAndBindsExistingStepsByDay() {
        workspaces.open(OWNER, UTC);
        var actor = new TaskUseCase.Actor(OWNER);
        var draft = new GoalSpec.Draft(
                "actions",
                "Learn",
                "Try",
                List.of(new GoalSpec.Step("Check", "A", 20), new GoalSpec.Step("Compare", "B", 25)),
                List.of(
                        new GoalSpec.Hours("2026-12-02", "09:00", "09:30"),
                        new GoalSpec.Hours("2026-12-03", "09:00", "09:30")));
        var offer = goalStore.review(actor, null, draft);
        assertThat(offer.slots()).extracting(GoalSpec.Slot::day).containsExactly("2026-12-02", "2026-12-03");
        assertThat(goalStore.catalog(actor, null)).isEmpty();
        var saved = goalStore.save(actor, offer);
        var summary = goalStore.catalog(actor, null).getFirst();
        assertThat(summary.actions()).isEqualTo(2);
        assertThat(summary.id()).isEqualTo(saved.goalId());
        assertThat(summary.stageId()).isEqualTo(saved.stageId());
        assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM task WHERE goal_id IS NOT NULL AND parent_id IS NULL", Integer.class))
                .isOne();
        var day = LocalDate.parse("2026-12-02");
        goalStore.confirmDay(actor, offer, saved, day);
        assertThatThrownBy(() -> goalStore.confirmDay(actor, offer, saved, day))
                .isInstanceOf(PlanUseCase.StalePlan.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plan_item", Integer.class))
                .isOne();
        assertThat(draftTasks.list(actor, null).items()).hasSize(3);
        var stale = goalStore.review(actor, Long.valueOf(saved.goalId()), draft);
        assertThat(stale.slots()).hasSize(1);
        assertThat(stale.gap()).isEqualTo(5);
        draftTasks.transition(actor, Long.parseLong(saved.ids().getLast()), "pending", "active", null);
        assertThatThrownBy(() -> goalStore.confirmDay(actor, offer, saved, day.plusDays(1)))
                .isInstanceOf(PlanUseCase.StalePlan.class);
    }

    @Autowired
    TaskUseCase draftTasks;

    @Test
    void stepsStayWithTheirParentAcrossPagesAndNeverCloseIt() {
        workspaces.open(OWNER, UTC);
        var actor = new TaskUseCase.Actor(OWNER);
        draftTasks.confirm(
                actor,
                List.of(
                        new TaskUseCase.Entry(UUID.randomUUID(), "Demo", null),
                        new TaskUseCase.Entry(UUID.randomUUID(), "Draft", null),
                        new TaskUseCase.Entry(UUID.randomUUID(), "Rehearse", null)),
                true);
        for (int i = 0; i < 49; i++) draftTasks.create(actor, UUID.randomUUID(), "Other " + i, null, null);
        var first = draftTasks.list(actor, null);
        assertThat(first.items()).hasSize(49);
        var next = draftTasks.list(actor, Long.valueOf(first.nextCursor()));
        assertThat(next.nextCursor()).isNull();
        assertThat(next.items()).extracting(TaskUseCase.Result::title).containsExactly("Rehearse", "Draft", "Demo");
        var root = next.items().getLast();
        assertThat(root.parentId()).isNull();
        for (var step : next.items().subList(0, 2)) {
            long id = Long.parseLong(step.id());
            assertThat(step.parentId()).isEqualTo(root.id());
            assertThat(draftTasks
                            .edit(actor, id, "pending", step.title() + "!", null, null)
                            .parentId())
                    .isEqualTo(root.id());
            assertThat(draftTasks
                            .transition(actor, id, "pending", "completed", null)
                            .parentId())
                    .isEqualTo(root.id());
        }
        assertThat(draftTasks
                        .list(actor, Long.valueOf(first.nextCursor()))
                        .items()
                        .getLast()
                        .state())
                .isEqualTo("pending");
    }

    @Test
    void confirmIsAtomicAndNeverReparentsOnRetry() {
        workspaces.open(OWNER, UTC);
        var actor = new TaskUseCase.Actor(OWNER);
        var root = new TaskUseCase.Entry(UUID.randomUUID(), "Project", null);
        var step = new TaskUseCase.Entry(UUID.randomUUID(), "Plan", Instant.parse("2027-01-02T03:04:00Z"));
        var batch = List.of(root, step);
        draftTasks.confirm(actor, batch, true);
        draftTasks.confirm(actor, batch, true);
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM task c JOIN task p ON c.parent_id=p.id WHERE p.title='Project' AND c.title='Plan' AND c.state='pending'",
                        Integer.class))
                .isOne();
        assertThatThrownBy(() -> draftTasks.confirm(actor, batch, false)).isInstanceOf(TaskUseCase.Conflict.class);
        assertThatThrownBy(() -> draftTasks.confirm(
                        actor, List.of(new TaskUseCase.Entry(UUID.randomUUID(), "Rollback", null), step), true))
                .isInstanceOf(TaskUseCase.Conflict.class);
        assertThatThrownBy(() -> draftTasks.confirm(actor, List.of(root, root), true))
                .isInstanceOf(TaskUseCase.Conflict.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Integer.class))
                .isEqualTo(2);
    }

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

    static final String DEVICE = UUID.randomUUID().toString();
    static final String PASSWORD = UUID.randomUUID().toString();

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry props) throws Exception {
        var digest =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(DEVICE.getBytes()));
        var encoder = new Pbkdf2PasswordEncoder(
                "", 16, 600000, Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
        String config = "fixture|Australia/Melbourne|" + encoder.encode(PASSWORD);
        props.add("lifepilot.local-login", () -> config);
        props.add("lifepilot.token-sha256", () -> digest);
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
        jdbc.update("DELETE FROM activity_event");
        jdbc.update("DELETE FROM daily_activity");
        jdbc.update("DELETE FROM excluded_app");
        jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM intervention");
        jdbc.update("DELETE FROM outcome");
        jdbc.update("DELETE FROM task_app");
        jdbc.update("DELETE FROM task_session");
        jdbc.update("DELETE FROM plan_item");
        jdbc.update("DELETE FROM daily_plan");
        jdbc.update("UPDATE task SET parent_id=NULL WHERE parent_id IS NOT NULL");
        jdbc.update("DELETE FROM task");
        jdbc.update("DELETE FROM consent");
        jdbc.update("DELETE FROM goal");
        jdbc.update("DELETE FROM local_profile");
    }

    @Autowired
    app.lifepilot.ports.activity.ActivityRepository activity;

    @Autowired
    app.lifepilot.ports.focus.FocusRepository links;

    private app.lifepilot.application.activity.FocusUseCase focus(Clock clock) {
        return new app.lifepilot.application.activity.FocusUseCase(links, activity, reminders, owners, clock);
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void explicitCheckInNeverAssignsAnOutcome() {
        workspaces.open(OWNER, UTC);
        jdbc.update("INSERT INTO task(request_key,title,state) VALUES(UUID_TO_BIN(UUID()),'Report','active')");
        var task = jdbc.queryForObject("SELECT id FROM task", String.class);
        jdbc.update("INSERT INTO task_session(task_id,start_at) VALUES(?,'2026-11-01 12:30:00')", task);
        var actor = new TaskUseCase.Actor(OWNER);
        var time = new java.util.concurrent.atomic.AtomicReference<>(Instant.parse("2026-11-01T13:00:00Z"));
        var clock = org.mockito.Mockito.mock(Clock.class);
        org.mockito.Mockito.when(clock.instant()).thenAnswer(call -> time.get());
        var focus = focus(clock);
        var current = new java.util.concurrent.atomic.AtomicReference<>("editor.exe");
        var samples = new app.lifepilot.application.activity.ActivityUseCase(
                activity, owners, idle -> java.util.Optional.ofNullable(current.get()), clock, focus);
        java.util.function.Consumer<String> run = action -> samples.handle(
                actor,
                1,
                new app.lifepilot.application.activity.ActivityUseCase.Command(
                        action, action.equals("exclude") ? "editor.exe" : null, null, true));
        java.util.function.IntConsumer ticks = count -> {
            for (int i = 0; i < count; i++) {
                time.set(time.get().plusSeconds(10));
                run.accept("tick");
            }
        };
        focus.handle(actor, "link", task, "Editor.EXE");
        assertThatThrownBy(() -> focus.handle(actor, "watch", task, "editor.exe"))
                .isInstanceOf(TaskUseCase.Conflict.class);
        focus.handle(actor, "watch", task, "games.exe");
        assertThat(activity.permissions().running()).isFalse();
        run.accept("start");
        ticks.accept(2);
        assertThat(focus.handle(actor, "get", task, null).linkedMs()).isEqualTo(10000);
        current.set("unknown-browser.exe");
        ticks.accept(32);
        assertThat(focus.handle(actor, "poll", null, null).card()).isNull();
        current.set("editor.exe");
        ticks.accept(2);
        current.set("games.exe");
        ticks.accept(24);
        current.set(null);
        ticks.accept(1);
        current.set("games.exe");
        ticks.accept(10);
        assertThat(focus.handle(actor, "poll", null, null).card()).isNull();
        current.set("editor.exe");
        ticks.accept(2);
        current.set("games.exe");
        ticks.accept(30);
        assertThat(focus.handle(actor, "poll", null, null).card()).isNull();
        ticks.accept(1);
        var card = focus.handle(actor, "poll", null, null).card();
        assertThat(card.title()).isEqualTo("Report");
        var tick = new app.lifepilot.application.activity.ActivityUseCase.Command("tick", null, null, null);
        assertThat(samples.snapshot(actor, 1, tick).prompt()).isEqualTo(card.id());
        focus.handle(actor, "correct", card.id(), null);
        assertThat(samples.snapshot(actor, 1, tick).prompt()).isNull();
        assertThatThrownBy(() -> focus.handle(actor, "dismiss", card.id(), null))
                .isInstanceOf(TaskUseCase.Conflict.class);
        current.set("editor.exe");
        ticks.accept(2);
        current.set("games.exe");
        ticks.accept(32);
        assertThat(focus.handle(actor, "poll", null, null).card()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM intervention", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT response FROM feedback", String.class))
                .isEqualTo("correct");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outcome", Integer.class))
                .isZero();
        assertThat(links.state(Long.parseLong(task))).contains("active");
        run.accept("exclude");
        assertThat(focus.handle(actor, "get", task, null).apps()).isEmpty();
        assertThat(focus.handle(actor, "get", task, null).trigger()).isNull();
        assertThatThrownBy(() -> focus.handle(actor, "link", task, "editor.exe"))
                .isInstanceOf(TaskUseCase.Conflict.class);
    }

    @Autowired
    app.lifepilot.ports.workspace.WorkspaceRepository owners;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void activityIsOptInAndNeverFillsGaps(CapturedOutput logs) {
        workspaces.open(OWNER, MELBOURNE);
        var now = new java.util.concurrent.atomic.AtomicReference<>(Instant.parse("2026-12-01T12:59:55Z"));
        var clock = org.mockito.Mockito.mock(Clock.class);
        org.mockito.Mockito.when(clock.instant()).thenAnswer(call -> now.get());
        var currentApp = new java.util.concurrent.atomic.AtomicReference<>("editor.exe");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var service = new app.lifepilot.application.activity.ActivityUseCase(
                activity,
                owners,
                idle -> {
                    assertThat(idle).isTrue();
                    calls.incrementAndGet();
                    return java.util.Optional.ofNullable(currentApp.get());
                },
                clock,
                focus(clock));
        var controller = new app.lifepilot.api.activity.ActivityController(service);
        var http = new org.springframework.mock.web.MockHttpServletRequest();
        var session = new MockHttpSession();
        session.setAttribute("verifiedAccount", OWNER);
        http.setSession(session);
        java.util.function.Consumer<String> run = action -> {
            session.changeSessionId();
            Boolean permit = action.equals("start") ? Boolean.TRUE : null;
            controller.handle(
                    http,
                    new org.springframework.mock.web.MockHttpServletResponse(),
                    new app.lifepilot.api.activity.ActivityController.Request(
                            action,
                            action.equals("exclude") ? "PRIVATE-FIXTURE.EXE" : null,
                            null,
                            permit,
                            permit,
                            permit));
        };
        run.accept("tick");
        assertThat(calls.get()).isZero();
        run.accept("exclude");
        run.accept("start");
        run.accept("tick");
        now.set(now.get().plusSeconds(10));
        run.accept("tick");
        run.accept("tick");
        var today = LocalDate.of(2026, 12, 2);
        currentApp.set("private-fixture.exe");
        now.set(now.get().plusSeconds(5));
        run.accept("tick");
        now.set(now.get().plusSeconds(5));
        run.accept("tick");
        currentApp.set("editor.exe");
        now.set(now.get().plusSeconds(5));
        run.accept("tick");
        now.set(now.get().plusSeconds(50));
        run.accept("tick");
        currentApp.set(null);
        now.set(now.get().plusSeconds(5));
        run.accept("tick");
        currentApp.set("editor.exe");
        now.set(now.get().plusSeconds(5));
        run.accept("tick");
        now.set(now.get().plusSeconds(5));
        service.handle(
                new TaskUseCase.Actor(OWNER),
                session.getCreationTime() + 1,
                new app.lifepilot.application.activity.ActivityUseCase.Command("tick", null, null, null));
        run.accept("pause");
        var before = calls.get();
        run.accept("tick");
        assertThat(calls.get()).isEqualTo(before);
        assertThat(activity.totals(today)).singleElement().satisfies(row -> assertThat(row.ms())
                .isEqualTo(5000));
        assertThat(activity.totals(today.minusDays(1))).singleElement().satisfies(row -> assertThat(row.ms())
                .isEqualTo(5000));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM activity_event", Integer.class))
                .isEqualTo(2);
        assertThat(logs.getAll()).doesNotContain("private-fixture.exe");
        run.accept("clear");
        var midnight = Instant.parse("2026-12-01T13:00:00Z");
        for (int i = 0; i < 2; i++)
            app.lifepilot.domain.activity.ActivityTimeline.split(
                            "editor.exe", midnight.minusSeconds(600), midnight.plusSeconds(600), MELBOURNE)
                    .forEach(activity::record);
        for (var day : List.of(today, today.minusDays(1)))
            assertThat(activity.totals(day).getFirst().ms()).isEqualTo(600000);
        activity.purge(today.plusDays(14));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM activity_event", Integer.class))
                .isZero();
        assertThat(activity.totals(today)).hasSize(1);
        activity.purge(today.plusDays(90));
        assertThat(activity.totals(today)).isEmpty();
        run.accept("revoke");
        assertThat(activity.permissions().foreground()).isFalse();
        assertThat(activity.exclusions()).containsExactly("private-fixture.exe");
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

    @Autowired
    MockMvc http;

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder login(
            String name, String password) {
        return post("/api/v1/sessions")
                .header("Authorization", "Bearer " + DEVICE)
                .contentType("application/json")
                .content("{\"username\":\"" + name + "\",\"password\":\"" + password + "\"}");
    }

    @Test
    void loginRequiresBothCredentialsAndKeepsPrivateDetailsOutOfResponses(CapturedOutput logs) throws Exception {
        http.perform(post("/api/v1/sessions")).andExpect(status().isUnauthorized());
        http.perform(login("fixture", "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        http.perform(login("other", PASSWORD)).andExpect(status().isUnauthorized());
        http.perform(login("fixture", " ")).andExpect(status().isUnprocessableEntity());
        http.perform(login("fixture", PASSWORD)
                        .content("{\"username\":\"fixture\",\"password\":\"test\",\"subject\":\"other\"}"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM local_profile", Integer.class))
                .isZero();
        var result = http.perform(login("fixture", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("fixture"))
                .andExpect(jsonPath("$.zone").value("Australia/Melbourne"))
                .andExpect(jsonPath("$.account").doesNotExist())
                .andReturn();
        var session = result.getRequest().getSession(false);
        assertThat(session).isNotNull();
        assertThat(session.getAttribute("verifiedAccount")).isEqualTo(new VerifiedAccount("local:fixture", LOCAL));
        assertThat(result.getResponse().getContentAsString()).doesNotContain(DEVICE, PASSWORD, session.getId());
        assertThat(logs.getAll()).doesNotContain(DEVICE, PASSWORD);
    }

    @Test
    void loginCannotTakeOverExistingProfile() throws Exception {
        workspaces.open(OWNER, UTC);
        http.perform(login("fixture", PASSWORD)).andExpect(status().isForbidden());
        assertThat(workspaces.open(RETURNING, MELBOURNE).zone()).isEqualTo(UTC);
    }

    @Autowired
    app.lifepilot.application.reminder.ReminderUseCase service;

    @Autowired
    Clock reminderClock;

    @Autowired
    app.lifepilot.ports.reminder.ReminderRepository reminders;

    @Nested
    @org.springframework.context.annotation.Import(WorkspaceIT.FixedTime.class)
    class ReminderOperations {

        @Autowired
        PlanUseCase plans;

        @Autowired
        TaskUseCase tasks;

        final TaskUseCase.Actor actor = new TaskUseCase.Actor(OWNER);
        String task;

        @BeforeEach
        void schedule() {
            workspaces.open(OWNER, UTC);
            task = tasks.create(actor, UUID.randomUUID(), "Read", null, null)
                    .task()
                    .id();
            plan(0, "13:04", false);
            assertThat(reminderClock.instant()).isEqualTo(Instant.parse("2026-12-01T13:05:00Z"));
            assertThat(reminders.muted()).isFalse();
            assertThat(reminders.slots(reminderClock.instant().minusSeconds(86400), reminderClock.instant()))
                    .hasSize(1);
        }

        void plan(long revision, String start, boolean estimate) {
            plans.confirm(
                    actor,
                    List.of(new PlanUseCase.Day(
                            "2026-12-01", revision, List.of(new PlanUseCase.Item(task, start, "13:55", estimate)))));
        }

        @Test
        void httpRejectsUnpairedFeedbackAndMissingSession() throws Exception {
            var route = "/api/v1/reminders";
            var body = "{\"action\":\"poll\"}";
            http.perform(post(route)
                            .header("Authorization", "Bearer " + DEVICE)
                            .contentType("application/json")
                            .content(body))
                    .andExpect(status().isUnauthorized());
            var session = new MockHttpSession();
            session.setAttribute("verifiedAccount", OWNER);
            http.perform(post(route)
                            .header("Authorization", "Bearer " + DEVICE)
                            .session(session)
                            .contentType("application/json")
                            .content("{\"action\":\"later\"}"))
                    .andExpect(status().isUnprocessableEntity());
            http.perform(post(route)
                            .header("Authorization", "Bearer " + DEVICE)
                            .session(session)
                            .contentType("application/json")
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.card.taskId").value(task));
        }

        @Test
        void desktopDeliveryIsOneShotAcrossForegroundAndBackground() throws Exception {
            var session = new MockHttpSession();
            session.setAttribute("verifiedAccount", OWNER);
            for (var action : List.of("tray_en", "poll", "tray_zh")) {
                var reply = http.perform(post("/api/v1/reminders")
                                .header("Authorization", "Bearer " + DEVICE)
                                .session(session)
                                .contentType("application/json")
                                .content("{\"action\":\"" + action + "\"}"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.delivery").doesNotExist())
                        .andExpect(jsonPath("$.card.taskId").value(task))
                        .andReturn()
                        .getResponse();
                assertThat(reply.getHeader("X-LifePilot-Notice")).isEqualTo(action.equals("tray_en") ? "plan" : null);
            }
        }

        @Test
        void foregroundFirstNeverPopsUpAndFollowupHasItsOwnDelivery() {
            var first = service.handle(actor, "poll", null);
            assertThat(service.handle(actor, "tray_en", null).delivery()).isNull();
            service.handle(actor, "later", first.card().id());
            jdbc.update("UPDATE intervention SET due_at=DATE_SUB(due_at,INTERVAL 10 MINUTE) WHERE status='queued'");
            var again = service.handle(actor, "tray_zh", null);
            assertThat(again.delivery()).isEqualTo("later");
            assertThat(service.handle(actor, "tray_en", null).delivery()).isNull();
            service.handle(actor, "smaller", again.card().id());
            assertThatThrownBy(
                            () -> service.handle(actor, "smaller", again.card().id()))
                    .isInstanceOf(TaskUseCase.Conflict.class);
            assertThat(jdbc.queryForObject("SELECT state FROM task", String.class))
                    .isEqualTo("active");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outcome", Integer.class))
                    .isZero();
        }

        @Test
        void queuedFollowupIsDeliveredOnlyOnceAndCompletingWithdrawsIt() {
            var id = service.handle(actor, "poll", null).card().id();
            service.handle(actor, "later", id);
            jdbc.update("UPDATE intervention SET due_at=DATE_SUB(due_at,INTERVAL 10 MINUTE) WHERE status='queued'");
            var second = service.handle(actor, "poll", null).card();
            assertThat(second.id()).isNotEqualTo(id);
            assertThat(service.handle(actor, "poll", null).card()).isEqualTo(second);
            tasks.transition(actor, Long.parseLong(task), "pending", "completed", null);
            assertThat(service.handle(actor, "poll", null).card()).isNull();
            assertThat(jdbc.queryForObject("SELECT status FROM intervention WHERE id=?", String.class, second.id()))
                    .isEqualTo("withdrawn");
        }

        @Test
        void oneCardOneResponseAndNoOutcome() {
            var card = service.handle(actor, "poll", null).card();
            assertThat(card.title()).isEqualTo("Read");
            assertThat(service.handle(actor, "poll", null).card()).isEqualTo(card);
            service.handle(actor, "dismiss", card.id());
            assertThat(service.handle(actor, "poll", null).card()).isNull();
            assertThatThrownBy(() -> service.handle(actor, "dismiss", card.id()))
                    .isInstanceOf(TaskUseCase.Conflict.class);
            assertThat(jdbc.queryForObject("SELECT state FROM task", String.class))
                    .isEqualTo("pending");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outcome", Integer.class))
                    .isZero();
            assertThatThrownBy(() -> service.handle(new TaskUseCase.Actor(OTHER), "poll", null))
                    .isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        }

        @Test
        void requestedSnoozeOutlivesShortSlotButNotItsOwnExpiry() {
            var card = service.handle(actor, "tray_en", null).card();
            service.handle(actor, "later", card.id());
            jdbc.update("UPDATE plan_item SET end_at='2026-12-01 13:05:00' WHERE task_id=?", task);
            jdbc.update("UPDATE intervention SET due_at=DATE_SUB(due_at,INTERVAL 10 MINUTE) WHERE status='queued'");
            var followup = service.handle(actor, "tray_en", null);
            assertThat(followup.delivery()).isEqualTo("later");
            jdbc.update("UPDATE intervention SET shown_at=DATE_SUB(shown_at,INTERVAL 5 MINUTE) WHERE status='shown'");
            assertThatThrownBy(() ->
                            service.handle(actor, "smaller", followup.card().id()))
                    .isInstanceOf(TaskUseCase.Conflict.class);
            assertThat(jdbc.queryForObject("SELECT state FROM task", String.class))
                    .isEqualTo("pending");
        }

        @Test
        void snoozeAndReschedule() {
            var card = service.handle(actor, "poll", null).card();
            service.handle(actor, "later", card.id());
            assertThat(service.handle(actor, "poll", null).card()).isNull();
            assertThat(jdbc.queryForObject(
                            "SELECT TIME_FORMAT(due_at,'%H:%i') FROM intervention WHERE status='queued'", String.class))
                    .isEqualTo("13:15");
            plan(1, "13:20", false);
            assertThat(service.handle(actor, "poll", null).card()).isNull();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM intervention WHERE status='withdrawn'", Integer.class))
                    .isOne();
        }

        @Test
        void quietAndFiveMinutes() {
            service.handle(actor, "mute", null);
            assertThat(service.handle(actor, "poll", null).card()).isNull();
            service.handle(actor, "unmute", null);
            service.handle(actor, "disable", null);
            var card = service.handle(actor, "poll", null).card();
            service.handle(actor, "smaller", card.id());
            assertThat(jdbc.queryForObject("SELECT state FROM task", String.class))
                    .isEqualTo("active");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM task_session", Integer.class))
                    .isOne();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outcome", Integer.class))
                    .isZero();
        }

        @Test
        void expiredDoesNotCountAsRejection() {
            var prompt = service.handle(actor, "poll", null).card();
            jdbc.update("UPDATE intervention SET shown_at=DATE_SUB(shown_at,INTERVAL 5 MINUTE)");
            assertThat(service.handle(actor, "poll", null).card()).isNull();
            assertThat(jdbc.queryForObject("SELECT status FROM intervention WHERE id=?", String.class, prompt.id()))
                    .isEqualTo("expired");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback", Integer.class))
                    .isZero();
        }

        @Test
        void reduceOnlySuggestionsAndAllowManualReset() {
            plan(1, "13:04", true);
            for (int i = 0; i < 2; i++) {
                jdbc.update(
                        "INSERT INTO intervention(task_id,kind,status,due_at,shown_at) VALUES(?,?,'shown','2026-11-30 10:00','2026-11-30 10:00')",
                        task,
                        "auto1:" + i);
                jdbc.update("INSERT INTO feedback SELECT MAX(id),'reject','2026-11-30 10:01' FROM intervention");
            }
            var card = service.handle(actor, "poll", null).card();
            assertThat(card.suggested()).isTrue();
            assertThat(service.handle(actor, "reject", card.id()).suggestions()).isFalse();
            assertThat(service.handle(actor, "poll", null).suggestions()).isFalse();
            assertThat(service.handle(actor, "enable", null).suggestions()).isTrue();
        }
    }

    // Reuse the authenticated MySQL fixture so ownership and task writes exercise the same transaction boundary.
    @Nested
    class TaskOperations {
        static final String PATH = "/api/v1/tasks";

        @Autowired
        TaskUseCase tasks;

        final TaskUseCase.Actor owner = new TaskUseCase.Actor(OWNER);

        @Test
        void requiresBothSessionAndDeviceAndRejectsAnUnrelatedOwner() throws Exception {
            http.perform(get(PATH).header("Authorization", "Bearer " + DEVICE)).andExpect(status().isUnauthorized());
            var session = (MockHttpSession) http.perform(login("fixture", PASSWORD))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getRequest()
                    .getSession(false);
            http.perform(get(PATH).session(session)).andExpect(status().isUnauthorized());
            String body = "{\"title\":\"draft\",\"requestKey\":\"" + UUID.randomUUID() + "\"}";
            http.perform(post(PATH)
                            .session(session)
                            .header("Authorization", "Bearer " + DEVICE)
                            .contentType("application/json")
                            .content(body))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").isString())
                    .andExpect(jsonPath("$.state").value("pending"));
            http.perform(post(PATH)
                            .session(session)
                            .header("Authorization", "Bearer " + DEVICE)
                            .contentType("application/json")
                            .content(body))
                    .andExpect(status().isOk());
            http.perform(get(PATH).session(session).header("Authorization", "Bearer " + DEVICE))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(1));
            session.setAttribute("verifiedAccount", OTHER);
            http.perform(get(PATH).session(session).header("Authorization", "Bearer " + DEVICE))
                    .andExpect(status().isForbidden());
        }

        @Test
        void concurrentRetriesOnlyInsertOnceAndCannotOverwriteAnEdit() throws Exception {
            workspaces.open(OWNER, MELBOURNE);
            var key = UUID.randomUUID();
            Callable<Boolean> create =
                    () -> tasks.create(owner, key, "draft", null, null).created();
            assertThat(race(create, create)).isEqualTo(1);
            var page = tasks.list(owner, null);
            assertThat(page.items()).hasSize(1);
            var id = Long.parseLong(page.items().getFirst().id());
            var due = Instant.parse("2026-12-02T11:00:00.123Z");
            var updated = tasks.edit(owner, id, "pending", " revised ", 1, due);
            assertThat(updated.suggested()).isEqualTo(3);
            assertThat(updated.title()).isEqualTo("revised");
            assertThatThrownBy(create::call).isInstanceOf(TaskUseCase.Conflict.class);
            assertThat(tasks.list(owner, null).items()).containsExactly(updated);
        }

        @Test
        void serializesCompetingStartsAndRecordsOnlyExplicitResults() throws Exception {
            workspaces.open(OWNER, UTC);
            var id = Long.parseLong(tasks.create(owner, UUID.randomUUID(), "draft", null, null)
                    .task()
                    .id());
            jdbc.update(
                    "INSERT INTO intervention(task_id,kind,status,due_at) VALUES (?, 'check', 'queued', UTC_TIMESTAMP(3))",
                    id);
            Callable<Boolean> start = () -> {
                try {
                    tasks.transition(owner, id, "pending", "active", null);
                    return true;
                } catch (TaskUseCase.Conflict conflict) {
                    return false;
                }
            };
            assertThat(race(start, start)).isEqualTo(1);
            tasks.transition(owner, id, "active", "paused", null);
            tasks.transition(owner, id, "paused", "active", null);
            tasks.transition(owner, id, "active", "partial", " progress ");
            tasks.transition(owner, id, "partial", "completed", null);
            assertThatThrownBy(() -> tasks.edit(owner, id, "completed", "changed", null, null))
                    .isInstanceOf(TaskUseCase.Conflict.class);
            tasks.transition(owner, id, "completed", "pending", null);
            tasks.transition(owner, id, "pending", "cancelled", null);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM task_session WHERE end_at IS NOT NULL", Integer.class))
                    .isEqualTo(2);
            assertThat(jdbc.queryForList("SELECT decision FROM outcome ORDER BY id", String.class))
                    .containsExactly("partial", "completed", "reopened", "cancelled");
            assertThat(jdbc.queryForObject("SELECT note FROM outcome WHERE decision='partial'", String.class))
                    .isEqualTo("progress");
            assertThat(jdbc.queryForObject("SELECT status FROM intervention", String.class))
                    .isEqualTo("withdrawn");
        }

        @Test
        void failedTimerWriteRollsBackTheStateChange() {
            workspaces.open(OWNER, UTC);
            var id = Long.parseLong(tasks.create(owner, UUID.randomUUID(), "draft", null, null)
                    .task()
                    .id());
            // An existing open timer violates the unique running_id constraint on the second write.
            jdbc.update("INSERT INTO task_session(task_id,start_at) VALUES (?,UTC_TIMESTAMP(3))", id);
            assertThatThrownBy(() -> tasks.transition(owner, id, "pending", "active", null))
                    .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
            assertThat(tasks.list(owner, null).items().getFirst().state()).isEqualTo("pending");
        }

        @Test
        void cursorIsExclusiveEvenAfterAnotherInsert() {
            workspaces.open(OWNER, UTC);
            for (int i = 0; i < 51; i++)
                jdbc.update("INSERT INTO task(request_key,title) VALUES (UUID_TO_BIN(UUID()),?)", "entry" + i);
            var first = tasks.list(owner, null);
            assertThat(first.items()).hasSize(50);
            assertThat(first.nextCursor()).isEqualTo(first.items().getLast().id());
            tasks.create(owner, UUID.randomUUID(), "newest", null, null);
            var rest = tasks.list(owner, Long.valueOf(first.nextCursor()));
            assertThat(rest.items()).extracting(TaskUseCase.Result::title).containsExactly("entry0");
            assertThat(rest.nextCursor()).isNull();
        }
    }

    @Nested
    @org.springframework.context.annotation.Import(WorkspaceIT.FixedTime.class)
    class PlanOperations {
        @Autowired
        AiPlanUseCase previews;

        final LocalDate selected = LocalDate.parse("2026-12-03");
        final UUID request = UUID.randomUUID();
        final List<Hours> hours = List.of(new Hours("09:00", "12:00"));

        private Command manual() {
            return new Command("manual", request, "Write report\nReview report", selected, 0L, hours, null, null, null);
        }

        private Command action(String name, PlanReview preview) {
            return new Command(name, request, null, null, null, null, null, null, UUID.fromString(preview.token()));
        }

        @Test
        void actualAiCommandUsesTheReviewedServerSlots() throws Exception {
            var json = tools.jackson.databind.json.JsonMapper.builder().build();
            var note = "明天下午五点前完成项目报告，大概需要两个小时。";
            try (var input = getClass().getResourceAsStream("/plan/interpret.jsonl")) {
                var line = new String(
                                java.util.Objects.requireNonNull(input).readAllBytes(),
                                java.nio.charset.StandardCharsets.UTF_8)
                        .lines()
                        .findFirst()
                        .orElseThrow();
                var parsed = json.readTree(line);
                var evidence = json.treeToValue(parsed.get("result"), app.lifepilot.domain.plan.InterpretedNote.class);
                var interpreter = new InterpretTimeUseCase(
                        text -> text.equals(note) ? java.util.Optional.of(evidence) : java.util.Optional.empty());
                var controller = new app.lifepilot.api.plan.AiPlanController(previews, interpreter, tasks);
                var http = new org.springframework.mock.web.MockHttpServletRequest();
                http.getSession().setAttribute("verifiedAccount", OWNER);
                var cmd = json.readValue(
                        """
                    {"action":"generate","id":"%s","day":"2026-12-03","revision":0,"hours":[{"start":"09:00","end":"12:00"}],"text":"%s"}
                    """
                                .formatted(request, note),
                        Command.class);
                var view = controller.preview(http, cmd);
                for (int i = 0; i < 100 && view.status().equals("pending"); i++) {
                    Thread.sleep(10);
                    view = controller.preview(
                            http, new Command("poll", request, null, null, null, null, null, null, null));
                }
                assertThat(view.status()).isEqualTo("ready");
                assertThat(view.rows().getFirst().end()).isEqualTo("11:00");
                assertThat(view.rows().getFirst().due()).isEqualTo("2026-12-03T17:00");
                assertThat(json.valueToTree(view).size()).isEqualTo(9);
                assertThat(json.valueToTree(view.rows().getFirst()).size()).isEqualTo(15);
                var confirm = json.readValue(
                        """
                    {"action":"confirm","id":"%s","token":"%s"}
                    """
                                .formatted(request, view.token()),
                        Command.class);
                assertThat(controller.preview(http, confirm).status()).isEqualTo("saved");
                assertThat(plans.load(owner, selected.toString())
                                .items()
                                .getFirst()
                                .end())
                        .isEqualTo("11:00");
            }
        }

        @Test
        void replanInvalidatesPriorVersionAndConfirmationIsIdempotent() {
            var session = new AiPlanSession(previews, null, owner);
            var first = session.handle(owner, manual());
            assertThat(first.canSave()).isTrue();
            assertThat(first.rows().getFirst().start()).isEqualTo("09:00");
            assertThat(plans.load(owner, selected.toString()).revision()).isZero();
            var changes = List.of(
                    new Edit("p1", "Draft", "manual", 60, "09:30", "11:00"),
                    new Edit("p2", "Review", "auto", 0, "", ""));
            var revised = session.handle(
                    owner,
                    new Command(
                            "replan",
                            request,
                            null,
                            null,
                            null,
                            hours,
                            "Publish",
                            changes,
                            UUID.fromString(first.token())));
            assertThat(revised.rows().getLast().start()).isEqualTo("10:30");
            assertThatThrownBy(() -> session.handle(owner, action("confirm", first)))
                    .isInstanceOf(PlanUseCase.StalePlan.class);
            assertThat(tasks.list(owner, null).items()).hasSize(1);
            var confirm = action("confirm", revised);
            assertThat(session.handle(owner, confirm).status()).isEqualTo("saved");
            assertThat(session.handle(owner, confirm).status()).isEqualTo("saved");
            var day = plans.load(owner, selected.toString());
            assertThat(day.revision()).isOne();
            assertThat(day.items()).hasSize(2);
            assertThat(day.items().getFirst().estimated()).isFalse();
            assertThat(day.items().getLast().estimated()).isTrue();
            var saved = tasks.list(owner, null).items();
            assertThat(saved).hasSize(4);
            assertThat(saved.get(2).title()).isEqualTo("Publish");
            assertThat(saved.get(0).parentId()).isEqualTo(saved.get(2).id());
            assertThat(saved.get(1).parentId()).isEqualTo(saved.get(2).id());
            assertThat(saved.get(1).dueAt()).isEqualTo(Instant.parse("2026-12-03T00:00:00Z"));
        }

        @Test
        void cancelledForeignAndStalePreviewsWriteNothing() {
            var session = new AiPlanSession(previews, null, owner);
            var first = session.handle(owner, manual());
            var confirm = action("confirm", first);
            assertThat(new AiPlanSession(previews, null, owner)
                            .handle(owner, confirm)
                            .status())
                    .isEqualTo("expired");
            assertThatThrownBy(() -> session.handle(new TaskUseCase.Actor(OTHER), confirm))
                    .isInstanceOf(WorkspaceUseCase.AccessDenied.class);
            assertThat(session.handle(owner, action("cancel", first)).status()).isEqualTo("cancelled");
            assertThat(session.handle(owner, confirm).status()).isEqualTo("expired");
            var pending = session.handle(owner, manual());
            var current = plans.confirm(owner, List.of(new PlanUseCase.Day(selected.toString(), 0, List.of(entry))))
                    .getFirst();
            assertThatThrownBy(() -> session.handle(owner, action("confirm", pending)))
                    .isInstanceOf(PlanUseCase.StalePlan.class);
            assertThat(plans.load(owner, selected.toString())).isEqualTo(current);
            assertThat(tasks.list(owner, null).items()).hasSize(1);
        }

        @Test
        void aLateConflictRollsBackGoalStepsAndRevision() {
            var base = previews.begin(owner, selected, 0);
            var saved = new PlanReview(
                    "ready", UUID.randomUUID().toString(), "Goal", List.of(), 0, 0, false, true, List.of());
            var key = UUID.randomUUID();
            var duplicate = new Line(key, "Step", null, null, false);
            var invalid = new Offer(base, UUID.randomUUID(), List.of(duplicate, duplicate), saved);
            assertThatThrownBy(() -> previews.confirm(owner, invalid)).isInstanceOf(PlanUseCase.StalePlan.class);
            assertThat(tasks.list(owner, null).items()).hasSize(1);
            assertThat(plans.load(owner, selected.toString()).revision()).isZero();
        }

        @Test
        void conflictsBlockWritesUntilExcludedAndUntimedPreviewsDoNotReserveSlots() {
            var session = new AiPlanSession(previews, null, owner);
            var first = session.handle(owner, manual());
            var changes = List.of(
                    new Edit("p1", "Draft", "manual", 60, "09:00", ""),
                    new Edit("p2", "Review", "manual", 60, "09:15", ""));
            var invalid = session.handle(
                    owner,
                    new Command(
                            "replan", request, null, null, null, hours, "", changes, UUID.fromString(first.token())));
            assertThat(invalid.canSave()).isFalse();
            assertThatThrownBy(() -> session.handle(owner, action("confirm", invalid)))
                    .isInstanceOf(PlanUseCase.InvalidPlan.class);
            var list = session.handle(
                    owner,
                    new Command(
                            "replan",
                            request,
                            null,
                            null,
                            null,
                            List.of(),
                            "",
                            List.of(
                                    new Edit("p1", "Draft", "auto", 0, "", ""),
                                    new Edit("p2", "Review", "skip", 0, "", "")),
                            UUID.fromString(invalid.token())));
            assertThat(list.canSave()).isTrue();
            assertThat(list.remaining()).isEqualTo(-1);
            session.handle(owner, action("confirm", list));
            var items = plans.load(owner, selected.toString()).items();
            assertThat(items).hasSize(1);
            assertThat(items.getFirst().start()).isNull();
            assertThat(tasks.list(owner, null).items()).hasSize(2);
        }

        @Autowired
        PlanUseCase plans;

        @Autowired
        TaskUseCase tasks;

        final TaskUseCase.Actor owner = new TaskUseCase.Actor(OWNER);
        final String monday = "2027-01-04", tuesday = "2027-01-05";
        PlanUseCase.Item entry;
        PlanUseCase.Item anytime;

        @BeforeEach
        void prepare() {
            workspaces.open(OWNER, MELBOURNE);
            var id = tasks.create(owner, UUID.randomUUID(), "draft", null, null)
                    .task()
                    .id();
            entry = new PlanUseCase.Item(id, "09:00", "10:00", false);
            anytime = new PlanUseCase.Item(id, null, null, false);
        }

        @Test
        void rejectsUnverifiedAndUnrelatedRequests() throws Exception {
            http.perform(get("/api/v1/plans/" + monday).header("Authorization", "Bearer " + DEVICE))
                    .andExpect(status().isUnauthorized());
            assertThatThrownBy(() -> plans.load(new TaskUseCase.Actor(OTHER), monday))
                    .isInstanceOf(WorkspaceUseCase.AccessDenied.class);
        }

        @Test
        void storesUtcWhileKeepingOrderedAndRepeatedOccurrences() {
            var input = new PlanUseCase.Day(monday, 0, List.of(entry, anytime));
            var result = plans.confirm(owner, List.of(input)).getFirst();
            assertThat(result.revision()).isEqualTo(1);
            assertThat(plans.load(owner, monday)).isEqualTo(result);
            assertThat(result.items()).containsExactly(entry, anytime);
            assertThat(jdbc.queryForObject(
                            "SELECT start_at FROM plan_item WHERE position_no=1", java.time.LocalDateTime.class))
                    .isEqualTo(java.time.LocalDateTime.parse("2027-01-03T22:00:00"));
            assertThat(plans.confirm(owner, List.of(result)).getFirst().revision())
                    .isEqualTo(1);
            assertThatThrownBy(() -> plans.confirm(owner, List.of(input))).isInstanceOf(PlanUseCase.StalePlan.class);
        }

        @Test
        void checksBothVersionsBeforeMovingAndKeepsHistory() {
            plans.confirm(owner, List.of(new PlanUseCase.Day(monday, 0, List.of(entry))));
            var clear = new PlanUseCase.Day(monday, 1, List.of());
            var stale = new PlanUseCase.Day(tuesday, 1, List.of(anytime));
            assertThatThrownBy(() -> plans.confirm(owner, List.of(clear, stale)))
                    .isInstanceOf(PlanUseCase.StalePlan.class);
            assertThat(plans.load(owner, monday).items()).containsExactly(entry);
            plans.confirm(owner, List.of(clear, new PlanUseCase.Day(tuesday, 0, List.of(anytime))));
            assertThat(plans.load(owner, monday).items()).isEmpty();
            assertThat(plans.load(owner, tuesday).items()).containsExactly(anytime);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM daily_plan", Integer.class))
                    .isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plan_item", Integer.class))
                    .isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT state FROM task", String.class))
                    .isEqualTo("pending");
        }

        @Test
        void rejectsOverlapAndClosedAdditionsWithoutInsertingARevision() {
            var collision = new PlanUseCase.Day(monday, 0, List.of(entry, entry));
            assertThatThrownBy(() -> plans.confirm(owner, List.of(collision)))
                    .isInstanceOf(PlanUseCase.InvalidPlan.class);
            tasks.transition(owner, Long.parseLong(entry.taskId()), "pending", "completed", null);
            assertThatThrownBy(() -> plans.confirm(owner, List.of(new PlanUseCase.Day(monday, 0, List.of(entry)))))
                    .isInstanceOf(PlanUseCase.StalePlan.class);
            assertThat(plans.load(owner, monday).revision()).isZero();
        }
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
