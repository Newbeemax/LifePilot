# LifePilot  /  MySQL database design  v0.1
## 01   Schema overview
18 tables and 14 foreign keys. The right table references the left. Each endpoint gives the number of rows at that end for one row at the opposite end.
![Foreign keys and standalone tables](figures/ER0_EN.png)
A task has at most one goal. A goal may have zero or more tasks. Repeated labels denote the same table.
## 02   Goals, tasks and recurring work
![Hierarchy and dependency roles](figures/ER1_EN.png)
### Creating and changing tasks  ·  D01–D04
Reuse the same request_key on retries and compare the original request on collision. Children inherit the parent goal. Lock the account’s local_profile row before hierarchy changes. Reject self-links, non-root parents and moves that would create a third level.
prior_id identifies the prerequisite and next_id the successor. Under the same lock, reject A → B if B already reaches A. An unmet prerequisite triggers an advisory prompt that the user may bypass.
Use COALESCE(manual, suggested). Values 1 through 3 mean low, medium and high. Clear manual to restore suggestions. ix_due supports state and deadline filters.
### Recurrence and duplicate prevention
Monday through Sunday use bits 1, 2, 4, 8, 16, 32 and 64. Friday uses 16 and daily uses 127. Store titles, children and internal dependencies in the template. Keep the original date in the rule’s time zone across rescheduling.
Lock the rule before generation or skipping. Check exceptions before inserting by rule and original date. A late skip retains the exception and withdraws unstarted slots and reminders. Ask the user about work already started.
## 03   Plan versions and execution
![Plans, sessions and user outcomes](figures/ER2_EN.png)
### Cross-day rescheduling and revision consistency
Preview in memory. Rejection writes nothing. On acceptance lock the account row and recheck both base revisions. Refresh stale previews. Clear old current flags, insert both new versions and their slots, then commit once. Keep history and the original task ID.
Only the current revision populates current_day. Its unique index permits at most one current revision per day. Use order alone when times are unknown. Preserve conflicting fixed events for user review.
### Completion, pausing and reopening  ·  R06
Lock the task before starting. Unique running_id allows one open session per task. Pause or partial completion closes it. Resuming opens another. Timer expiry creates no outcome. Confirmation requires no timer.
In one transaction update the state, close sessions, append the decision and withdraw queued prompts. On failure roll back and retain the draft. Reopening appends reopened and restores pending. ix_history and ix_session serve task timelines.
## 04   Privacy, reminders and activity
![Optional session links and prompt responses](figures/ER3_EN.png)
### Check permission before recording  ·  R07–R09
Stop affected collection if permissions are missing, settings unreadable or sensing paused. Filter exclusions before logging, storage and aggregation. Keep only permitted application identifiers and intervals. Omit window titles, keystrokes and screenshots.
Split at local midnight. Deduplicate by event key and day. Store UTC instants to millisecond precision. Subtract idle time, merge overlaps and replace totals by day and app. The proposed retention is 14 days for events and 90 for totals. Clear both on request and reject expired replays.
### Prompts and responses
Use ix_dispatch for due prompts. Recheck task state, quiet hours, consent and cooldown before delivery. Silence expires the prompt. Only explicit refusals count towards a downgrade. The feedback primary key allows at most one reply.
## 05   Deployment, migrations and verification
### Development boundary
Docker runs MySQL 8.4 on 127.0.0.1:13306. The lifepilot schema represents one development account. Reserve admin for local development. Java uses lp_runtime. Migrations use lp_migrator. Isolate accounts by schema, closing connections and clearing caches on switches.
On local service failure pause collection and writes, show unsaved changes and verify identity on reconnect. Offline access requires valid cached authorisation and a working local database.
### Versions and recovery
Initialize-Database.ps1 handles Flyway adoption and upgrades. V001 retains 18 tables plus a separate flyway_schema_history. Use UTC. DDL may commit implicitly. Preserve the original and restore in isolation on failure.
Before migration take a consistent logical snapshot. Encrypt an allowlisted export without passwords, tokens or device grants. Check version, owner, counts and references in isolation. Request fresh consent and retain the old schema until confirmed.
### Disposable schema verification
Run python db/check_schema.py from the repository root. MySQL 8.4.13 passed creation of 18 tables, eight rejected writes and both rollback and commit of completion. The test removes only its own disposable schema.
Integration tests remain for hierarchy depth, cycles, consent filtering, aggregation, concurrent edits, backups and power loss. The dictionary follows. See SQL for full enums and indexes.
## 06   Field dictionary   /   1
PK primary key, FK foreign key, NN required, ? nullable, G generated, U single-column unique. See V001 for composite constraints.
|Table / field|Type and flags|Purpose|
|---|---|---|
|local_profile|—|Local Profile|
|id|TINYINT PK|Row identifier|
|subject_id|VARBINARY(128) NN U|Account identity|
|zone_name|VARCHAR(64) NN|Zone name|
|preferences|JSON NN|Settings and companion|
|sensing_paused|BOOLEAN NN|Sensing paused|
|last_prompt_day|DATE ?|Last prompt day|
|consent|—|Consent|
|scope|ENUM PK|Scope|
|enabled|BOOLEAN NN|Enabled|
|changed_at|DATETIME(3) NN|Changed at|
|excluded_app|—|Excluded App|
|app_key|VARBINARY(255) PK|App key|
|goal|—|Goal|
|id|BIGINT PK|Row identifier|
|title|VARCHAR(255) NN|Title|
|archived_at|DATETIME(3) ?|Archived at|
## 07   Field dictionary   /   2
PK primary key, FK foreign key, NN required, ? nullable, G generated, U single-column unique. See V001 for composite constraints.
|Table / field|Type and flags|Purpose|
|---|---|---|
|recurrence_rule|—|Recurrence Rule|
|id|BIGINT PK|Row identifier|
|zone_name|VARCHAR(64) NN|Zone name|
|starts_on|DATE NN|Starts on|
|ends_on|DATE ?|Ends on|
|weekdays|TINYINT unsigned NN|Mon–Sun bit mask|
|template|JSON NN|Recurring task blueprint|
|skipped_day|—|Skipped Day|
|rule_id|BIGINT PK FK|Rule id|
|original_day|DATE PK|Original day|
## 08   Field dictionary   /   3
PK primary key, FK foreign key, NN required, ? nullable, G generated, U single-column unique. See V001 for composite constraints.
|Table / field|Type and flags|Purpose|
|---|---|---|
|task|—|Task|
|id|BIGINT PK|Row identifier|
|request_key|BINARY(16) NN U|Creation retry key|
|title|VARCHAR(255) NN|Title|
|goal_id|BIGINT ? FK|Goal id|
|parent_id|BIGINT ? FK|Parent id|
|rule_id|BIGINT ? FK|Rule id|
|original_day|DATE ?|Original day|
|state|ENUM NN|State|
|due_at|DATETIME(3) ?|Due at|
|fixed_start|DATETIME(3) ?|Fixed start|
|fixed_end|DATETIME(3) ?|Fixed end|
|suggested|TINYINT NN|Suggested priority|
|reason|VARCHAR(255) ?|Reason|
|manual|TINYINT ?|Priority override|
|created_at|DATETIME(3) NN|Created at|
## 09   Field dictionary   /   4
PK primary key, FK foreign key, NN required, ? nullable, G generated, U single-column unique. See V001 for composite constraints.
|Table / field|Type and flags|Purpose|
|---|---|---|
|task_dependency|—|Task Dependency|
|prior_id|BIGINT PK FK|Prerequisite|
|next_id|BIGINT PK FK|Successor|
|daily_plan|—|Daily Plan|
|id|BIGINT PK|Row identifier|
|local_day|DATE NN|Local day|
|revision|INT unsigned NN|Revision|
|is_current|BOOLEAN NN|Is current|
|current_day|DATE G U|Current revision guard|
|plan_item|—|Plan Item|
|id|BIGINT PK|Row identifier|
|plan_id|BIGINT NN FK|Plan id|
|task_id|BIGINT NN FK|Task id|
|position_no|INT unsigned NN|Position no|
|start_at|DATETIME(3) ?|Start at|
|end_at|DATETIME(3) ?|End at|
|estimated|BOOLEAN NN|Estimated|
## 10   Field dictionary   /   5
PK primary key, FK foreign key, NN required, ? nullable, G generated, U single-column unique. See V001 for composite constraints.
|Table / field|Type and flags|Purpose|
|---|---|---|
|task_session|—|Task Session|
|id|BIGINT PK|Row identifier|
|task_id|BIGINT NN FK|Task id|
|start_at|DATETIME(3) NN|Start at|
|end_at|DATETIME(3) ?|End at|
|running_id|BIGINT G U|Open session guard|
|outcome|—|Outcome|
|id|BIGINT PK|Row identifier|
|task_id|BIGINT NN FK|Task id|
|decision|ENUM NN|Decision|
|note|TEXT ?|Note|
|decided_at|DATETIME(3) NN|Decided at|
## 11   Field dictionary   /   6
PK primary key, FK foreign key, NN required, ? nullable, G generated, U single-column unique. See V001 for composite constraints.
|Table / field|Type and flags|Purpose|
|---|---|---|
|intervention|—|Intervention|
|id|BIGINT PK|Row identifier|
|task_id|BIGINT ? FK|Task id|
|kind|VARCHAR(32) NN|Kind|
|status|ENUM NN|Status|
|due_at|DATETIME(3) NN|Due at|
|shown_at|DATETIME(3) ?|Shown at|
|feedback|—|Feedback|
|prompt_id|BIGINT PK FK|Prompt id|
|response|ENUM NN|Response|
|replied_at|DATETIME(3) NN|Replied at|
|task_app|—|Task App|
|task_id|BIGINT PK FK|Task id|
|app_key|VARBINARY(255) PK|App key|
## 12   Field dictionary   /   7
PK primary key, FK foreign key, NN required, ? nullable, G generated, U single-column unique. See V001 for composite constraints.
|Table / field|Type and flags|Purpose|
|---|---|---|
|activity_event|—|Activity Event|
|event_key|BINARY(16) PK|Event key|
|local_day|DATE PK|Local day|
|session_id|BIGINT ? FK|Session id|
|app_key|VARBINARY(255) NN|App key|
|start_at|DATETIME(3) NN|Start at|
|end_at|DATETIME(3) NN|End at|
|daily_activity|—|Daily Activity|
|local_day|DATE PK|Local day|
|app_key|VARBINARY(255) PK|App key|
|active_ms|INT unsigned NN|Active milliseconds|
|schema_migration|—|Schema Migration|
|version_no|INT PK|Version no|
|applied_at|DATETIME(3) NN|Applied at|
