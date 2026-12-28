# LifePilot  /  Tables and relationships
## 01   Schema overview and responsibilities
MySQL V001 contains 18 tables, 82 fields and 14 foreign keys. Sections 1–5 cover responsibilities and relationships. Sections 6–13 specify fields, defaults and constraints from db/V001__initial.sql.
### Core business data mappings
|Business object|Relationship|Data semantics|
|---|---|---|
|Task ownership|goal → task|Each task has a unique ID and an optional goal.|
|Plan revisions|daily_plan → plan_item|Prior revisions preserve the original schedule. Current revisions reflect changes.|
|Duration|task → task_session|Duration is the sum of closed sessions. Without timing data, duration is unknown.|
|Task status|task → outcome|The task table stores current state. Outcome rows retain decisions and reopenings.|
|Prompt feedback|intervention → feedback|Silence and refusal are distinct. A single reply cannot establish a preference.|
### Five tables without foreign keys
|Table|One row represents|Reason for independence|
|---|---|---|
|local_profile|At most one profile in this schema.|One schema per account. Check ownership by subject_id. Authentication is external.|
|consent|Current permission for one scope.|Check before collection. Missing permission means disabled.|
|excluded_app|One excluded app key.|Filter before writing any activity.|
|daily_activity|Active milliseconds per app and day.|Totals can outlive detail. Clear both on user request.|
|schema_migration|One applied schema version.|Check before upgrading, independently of business rows.|
## 02   Goals, tasks and recurrence
![Task hierarchy and prerequisite roles](figures/ER1_EN.png)
|Table|Row and key fields|Storage and write rules|
|---|---|---|
|goal|One long-term goal keyed by id.|Archive a goal while retaining task history. Standalone tasks can still run.|
|task|One occurrence. id identifies work and request_key identifies a creation request.|Keep the ID on deferral. Inherit the goal via parent_id. Manual priority overrides the suggestion.|
|task_dependency|One directed pair keyed by prior_id and next_id.|Support multiple prerequisites. SQL rejects self-links. The app checks cycles and warns on unmet prerequisites.|
|recurrence_rule|One template with time zone, weekday mask and dates.|Generate distinct occurrences. Editing one leaves the template intact.|
|skipped_day|One skipped original date per rule.|An occurrence may not exist yet. Store the exception to prevent recreation after restart.|
### Containment and prerequisites
Sibling tasks share a parent_id. A task_dependency row identifies a prerequisite (prior_id) and a successor (next_id). Task hierarchy alone imposes no execution order.
## 03   Scheduling, execution and outcomes
![Many-to-many relationship between revisions and tasks](figures/ER2_EN.png)
|Table|Row and key fields|Storage and write rules|
|---|---|---|
|daily_plan|One revision per local_day and revision pair.|Insert on approval. Unique current_day permits at most one current revision per day.|
|plan_item|One slot per plan_id and position_no pair.|Join plans to tasks. Tasks can span days, recur in a plan or have only a position.|
|task_session|One work interval. A null end_at means open.|Start a new session after a pause. Allow at most one open session per task.|
|outcome|One decision with decided_at and optional note.|Keep partial completion, completion, cancellation and reopening. No timer is required.|
### Rescheduling and completion transactions
On approval of a cross-day change, a single transaction retains prior revisions and writes both new revisions and slots. New slots retain the original task ID. Dismissing a prompt leaves revisions unchanged.
State updates, session closure, outcome insertion and prompt withdrawal commit together. Separate aggregation of sessions and outcomes by task prevents double counting during joins.
## 04   App activity and prompt responses
![Activity, session and prompt links](figures/ER3_EN.png)
|Table|Row and key fields|Storage and write rules|
|---|---|---|
|task_app|One task and app key pair.|Describe expected tools. A mapping does not grant permission to monitor.|
|activity_event|A permitted interval keyed by event_key and local_day.|Split at midnight. The session is optional. Deleting it clears session_id.|
|intervention|One prompt with type, state, due and display times.|Daily check-ins can exist without a task. Distinguish queued, shown and expired states.|
|feedback|One explicit reply. prompt_id is both primary and foreign key.|At most one reply per prompt. Silence creates no refusal.|
### Collection prerequisites and attribution
Collection requires checks against local_profile, consent and excluded_app. Paused sensing, missing consent or exclusions prevent collection. An app absent from task_app does not establish distraction.
Remove overlap and idle time before updating daily_activity. Clear both detail and totals explicitly because no foreign key links them. App time establishes neither task duration nor completion.
## 05   All 14 foreign keys
Each foreign key references the left table’s id. Endpoint labels indicate cardinality. 1 means exactly one, 0..1 means zero or one and 0..* means zero or more.
|Left table|Counts|Right table and key|
|---|---|---|
|recurrence_rule|1  —  0..*|skipped_day.rule_id|
|goal|0..1  —  0..*|task.goal_id|
|task|0..1  —  0..*|task.parent_id|
|recurrence_rule|0..1  —  0..*|task.rule_id|
|task|1  —  0..*|task_dependency.prior_id|
|task|1  —  0..*|task_dependency.next_id|
|daily_plan|1  —  0..*|plan_item.plan_id|
|task|1  —  0..*|plan_item.task_id|
|task|1  —  0..*|task_session.task_id|
|task|1  —  0..*|outcome.task_id|
|task|0..1  —  0..*|intervention.task_id|
|intervention|1  —  0..1|feedback.prompt_id|
|task|1  —  0..*|task_app.task_id|
|task_session|0..1  —  0..*|activity_event.session_id|
### Cardinality and self-references
Each skipped_day row belongs to exactly one rule. A rule may have zero or more skips. The task.parent_id field references the parent ID and is null for root tasks.
### Enforcement boundaries
Foreign keys enforce existence. The application must enforce nesting depth, prevent cycles, serialise skips and generation, check consent and clear private data. This guide describes V001 and its intended use without adding tables.

## 06   Fields · Account and consent

At most one profile exists per schema. Its ID is 1. Missing consent disables collection.

NN required, NULL nullable, AI auto-increment, G stored generated, PK primary key, FK foreign key, U single-column unique. A dash indicates no explicit default. DATETIME(3) uses UTC. DATE represents a local day.

### local_profile

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|TINYINT PK|NN / —|Singleton profile|
|subject_id|VARBINARY(128) U|NN / —|Account identifier|
|zone_name|VARCHAR(64)|NN / —|Local time zone|
|preferences|JSON|NN / —|Preferences and pet|
|sensing_paused|BOOLEAN|NN / TRUE|Sensing paused|
|last_prompt_day|DATE|NULL / —|Last prompt date|

Values and expressions   CHECK (id = 1)   ·   CHECK (sensing_paused IN (0,1))

### consent

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|scope|ENUM PK|NN / —|Permission scope|
|enabled|BOOLEAN|NN / FALSE|Permission granted|
|changed_at|DATETIME(3)|NN / —|Last change|

Values and expressions   scope ∈ {foreground, active, idle, cloud_ai}   ·   CHECK (enabled IN (0,1))

### excluded_app

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|app_key|VARBINARY(255) PK|NN / —|Excluded app|

## 07   Fields · Goals and recurrence

Weekday bits run from 1 for Monday to 64 for Sunday. A value of 127 selects all days.

### goal

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|BIGINT PK|NN / AI|Goal ID|
|title|VARCHAR(255)|NN / —|Goal title|
|archived_at|DATETIME(3)|NULL / —|Archive time|

### recurrence_rule

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|BIGINT PK|NN / AI|Rule ID|
|zone_name|VARCHAR(64)|NN / —|Rule time zone|
|starts_on|DATE|NN / —|First eligible date|
|ends_on|DATE|NULL / —|Last eligible date|
|weekdays|TINYINT UNSIGNED|NN / —|Weekday mask|
|template|JSON|NN / —|Occurrence template|

Values and expressions   CHECK (weekdays BETWEEN 1 AND 127)

Keys and constraints   CHECK (ends_on IS NULL OR ends_on >= starts_on)

### skipped_day

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|rule_id|BIGINT FK|NN / —|Source rule|
|original_day|DATE|NN / —|Skipped date|

Keys and constraints   PRIMARY KEY (rule_id, original_day)   ·   (rule_id) → recurrence_rule(id)

## 08   Fields · Tasks

Priorities 1, 2 and 3 indicate low, medium and high. A null manual value selects suggested. Children inherit the parent goal.

### task

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|BIGINT PK|NN / AI|Task ID|
|request_key|BINARY(16) U|NN / —|Creation retry key|
|title|VARCHAR(255)|NN / —|Task title|
|goal_id|BIGINT FK|NULL / —|Associated goal|
|parent_id|BIGINT FK|NULL / —|Parent task|
|rule_id|BIGINT FK|NULL / —|Source rule|
|original_day|DATE|NULL / —|Original date|
|state|ENUM|NN / 'pending'|Task status|
|due_at|DATETIME(3)|NULL / —|Deadline|
|fixed_start|DATETIME(3)|NULL / —|Fixed start|
|fixed_end|DATETIME(3)|NULL / —|Fixed end|
|suggested|TINYINT|NN / 2|Priority suggestion|
|reason|VARCHAR(255)|NULL / —|Suggestion rationale|
|manual|TINYINT|NULL / —|Priority override|
|created_at|DATETIME(3)|NN / CURRENT_TIMESTAMP(3)|Creation time|

Values and expressions   state ∈ {pending, active, paused, partial, completed, cancelled}   ·   CHECK (suggested BETWEEN 1 AND 3)   ·   CHECK (manual BETWEEN 1 AND 3)

Keys and constraints   UNIQUE (rule_id, original_day)   ·   INDEX ix_due (state, due_at)   ·   CHECK ((rule_id IS NULL) = (original_day IS NULL))   ·   CHECK (parent_id IS NULL OR (rule_id IS NULL AND goal_id IS NULL))   ·   CHECK (fixed_end IS NULL OR (fixed_start IS NOT NULL AND fixed_end > fixed_start))   ·   (goal_id) → goal(id)   ·   (parent_id) → task(id)   ·   (rule_id) → recurrence_rule(id)

## 09   Fields · Dependencies and revisions

Only a current revision stores its date in current_day. Uniqueness permits historical revisions and at most one current revision per day.

### task_dependency

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|prior_id|BIGINT FK|NN / —|Prerequisite|
|next_id|BIGINT FK|NN / —|Successor|

Keys and constraints   PRIMARY KEY (prior_id, next_id)   ·   CHECK (prior_id <> next_id)   ·   (prior_id) → task(id)   ·   (next_id) → task(id)

### daily_plan

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|BIGINT PK|NN / AI|Plan ID|
|local_day|DATE|NN / —|Local calendar day|
|revision|INT UNSIGNED|NN / —|Revision number|
|is_current|BOOLEAN|NN / —|Current revision flag|
|current_day|DATE|NULL / G|Current day guard|

Values and expressions   CHECK (is_current IN (0,1))   ·   current_day = (IF(is_current,local_day,NULL))

Keys and constraints   UNIQUE (local_day, revision)   ·   UNIQUE (current_day)

## 10   Fields · Slots and sessions

Planned and actual intervals remain separate. Only an open session populates running_id with the task ID.

### plan_item

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|BIGINT PK|NN / AI|Slot ID|
|plan_id|BIGINT FK|NN / —|Plan revision|
|task_id|BIGINT FK|NN / —|Scheduled task|
|position_no|INT UNSIGNED|NN / —|Slot order|
|start_at|DATETIME(3)|NULL / —|Planned start|
|end_at|DATETIME(3)|NULL / —|Planned end|
|estimated|BOOLEAN|NN / FALSE|Estimate flag|

Values and expressions   CHECK (estimated IN (0,1))

Keys and constraints   UNIQUE (plan_id, position_no)   ·   CHECK (end_at IS NULL OR (start_at IS NOT NULL AND end_at > start_at))   ·   (plan_id) → daily_plan(id)   ·   (task_id) → task(id)

### task_session

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|BIGINT PK|NN / AI|Session ID|
|task_id|BIGINT FK|NN / —|Task in progress|
|start_at|DATETIME(3)|NN / —|Actual start|
|end_at|DATETIME(3)|NULL / —|Actual end|
|running_id|BIGINT|NULL / G|Open session guard|

Values and expressions   running_id = (IF(end_at IS NULL,task_id,NULL))

Keys and constraints   UNIQUE (running_id)   ·   INDEX ix_session (task_id, start_at)   ·   CHECK (end_at IS NULL OR end_at >= start_at)   ·   (task_id) → task(id)

## 11   Fields · Outcomes and prompts

Outcomes require user confirmation. Prompts may exist without tasks. A null shown_at indicates no recorded display time.

### outcome

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|BIGINT PK|NN / AI|Outcome ID|
|task_id|BIGINT FK|NN / —|Associated task|
|decision|ENUM|NN / —|User decision|
|note|TEXT|NULL / —|Optional note|
|decided_at|DATETIME(3)|NN / —|Decision time|

Values and expressions   decision ∈ {partial, completed, cancelled, reopened}

Keys and constraints   INDEX ix_history (task_id, decided_at)   ·   (task_id) → task(id)

### intervention

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|id|BIGINT PK|NN / AI|Prompt ID|
|task_id|BIGINT FK|NULL / —|Optional task|
|kind|VARCHAR(32)|NN / —|Prompt category|
|status|ENUM|NN / —|Delivery status|
|due_at|DATETIME(3)|NN / —|Scheduled time|
|shown_at|DATETIME(3)|NULL / —|Display time|

Values and expressions   status ∈ {queued, shown, suppressed, expired, withdrawn}

Keys and constraints   INDEX ix_dispatch (status, due_at)   ·   (task_id) → task(id)

## 12   Fields · Responses and app links

Silence creates no feedback row. Task mappings do not grant monitoring permissions.

### feedback

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|prompt_id|BIGINT PK FK|NN / —|Source prompt|
|response|ENUM|NN / —|User response|
|replied_at|DATETIME(3)|NN / —|Response time|

Values and expressions   response ∈ {accept, edit, reject, dismiss, later, correct, smaller}

Keys and constraints   (prompt_id) → intervention(id)

### task_app

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|task_id|BIGINT FK|NN / —|Associated task|
|app_key|VARBINARY(255)|NN / —|Expected app|

Keys and constraints   PRIMARY KEY (task_id, app_key)   ·   (task_id) → task(id)

## 13   Fields · Activity and migrations

Intervals split at local midnight. Totals remain keyed by day and app after raw events expire.

### activity_event

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|event_key|BINARY(16)|NN / —|Event identity|
|local_day|DATE|NN / —|Local day segment|
|session_id|BIGINT FK|NULL / —|Optional session|
|app_key|VARBINARY(255)|NN / —|Observed app|
|start_at|DATETIME(3)|NN / —|Interval start|
|end_at|DATETIME(3)|NN / —|Interval end|

Keys and constraints   PRIMARY KEY (event_key, local_day)   ·   INDEX ix_retention (local_day, app_key)   ·   CHECK (end_at > start_at)   ·   (session_id) → task_session(id) ON DELETE SET NULL

### daily_activity

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|local_day|DATE|NN / —|Local calendar day|
|app_key|VARBINARY(255)|NN / —|Application key|
|active_ms|INT UNSIGNED|NN / —|Active milliseconds|

Keys and constraints   PRIMARY KEY (local_day, app_key)

### schema_migration

|Field|Type / keys|Null / default|Meaning|
|---|---|---|---|
|version_no|INT PK|NN / —|Schema version|
|applied_at|DATETIME(3)|NN / CURRENT_TIMESTAMP(3)|Migration time|
