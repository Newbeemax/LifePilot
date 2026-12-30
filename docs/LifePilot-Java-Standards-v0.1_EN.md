# LifePilot  /  Java backend standards  v0.1

## 01   Technical baseline and scope

In 0.1.9, DraftPreview keeps task drafts for 60 seconds. AiPlanSession holds one plan per session for ten minutes. TimeNormalizer checks evidence and ScheduleEngine assigns slots. Inference holds no database locks. On confirmation AiPlanUseCase checks the revision and writes tasks and the plan in one transaction.

|Area|Decision|Constraint and rationale|
|---|---|---|
|Runtime|Java 21, Spring Boot 4.1.4, Maven and Docker Compose.|One Maven module and one Java process. Separate upgrades from feature changes.|
|API|Spring MVC, Validation and Security.|Synchronous local HTTP. Require authentication, validation and error mapping before business exposure.|
|Persistence|MyBatis Starter 4.0.1, XML, existing HikariCP and MySQL 8.4.|Explicit handling of generated columns, composite keys and locks. One datasource. No parallel ORM.|
|Contract|springdoc 3.2.1 and OpenAPI 3.1.|Development and test only. Commit a reviewable contract snapshot and generate client types from it.|
|Migrations|Separate Flyway runner with MySQL support.|Schema versions are independent of application versions. No runtime DDL.|
|Tests|Boot Test, JUnit Jupiter, MockMvc, Testcontainers and ArchUnit.|Exercise constraints and transactions on disposable MySQL 8.4. Never use the personal schema.|

### Version policy

Prefer the Boot BOM. Pin MyBatis Starter 4.0.1, springdoc 3.2.1 and Flyway 12.4.0. Validate Java 21, JSON and containers on upgrades.

References    [MyBatis Starter](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/) · [springdoc](https://springdoc.org/)

## 02   Packages and dependencies

![Figure 1. Java dependencies and runtime boundaries](figures/JavaLayers_EN.png)

|Package|Responsibility|Dependencies and names|
|---|---|---|
|api|HTTP input, output, validation and error mapping.|Depends on application. Suffixes Controller, Request and Response.|
|application|Use cases, authorisation and transaction boundaries.|Depends on domain and ports. Use UseCase, Command, Query and Result.|
|domain|Business vocabulary, values and invariants.|JDK and domain types only. No Spring, SQL or HTTP dependencies.|
|ports|Outbound contracts return domain types or projections.|Depends on domain. Use Repository or Gateway interfaces.|
|adapters|mysql owns SQL and ai owns HTTP.|Implements ports. Keep Row, Mapper and provider DTOs private to adapters.|

### Source conventions

Use app.lifepilot with matching feature names under each layer. Coordinate features through public use cases. Wire implementations at bootstrap. Use constructor injection, record DTOs and explicit mapping. Exclude generic CRUD bases, cycles and shared database rows.

## 03   HTTP contracts and errors

Use /api/v1/{resources} with plural lowercase kebab-case resources. Keep /actuator/health separate. Use camelCase JSON. Declare response fields independently of database records.

### Success responses

Return a resource DTO for a single item. Use 201 with Location for creation, 200 for reads or updates and 204 for empty responses. Lists contain items, nextCursor and hasMore. Default to 20, cap at 100 and use a unique tie-breaker. Preserve HTTP failure status.

Represent BIGINT identifiers as decimal strings and binary UUIDs as canonical UUID text. Use ISO 8601 UTC instants with milliseconds and YYYY-MM-DD calendar dates. Distinguish omitted PATCH fields from explicit nulls.

### Error responses

Use RFC 9457 ProblemDetail with application/problem+json. Include type, title, status, detail, instance, code and traceId. For validation add violations with field and code only.

|HTTP|Stable code|Condition|
|---|---|---|
|400 / 422|MALFORMED / INVALID_INPUT|Malformed request / invalid fields.|
|401 / 403|UNAUTHENTICATED / FORBIDDEN|Missing or invalid credential / denied access.|
|404 / 409|NOT_FOUND / CONFLICT|Unavailable resource / version or key conflict.|
|500 / 503|INTERNAL / UNAVAILABLE|Unexpected failure / dependency unavailable.|

RestControllerAdvice maps MVC failures. Security handlers share the same 401 and 403 representation. Clients branch on code, never on detail.

References    [Spring MVC / RFC 9457](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)

## 04   Persistence, concurrency and migrations

### MyBatis mapping

Place Mapper interfaces under adapters.mysql.{feature} and XML in resources/mapper/{feature}/. The namespace matches the fully qualified interface. Use explicit columns, resultMap and bound #{} parameters. Allowlist ordering. Exclude input concatenation, SELECT * and per-row query loops.

Treat current_day and running_id as read-only. Persist stable enum values, never Java ordinals. Standardise BINARY(16) UUID byte order and UTC sessions. Review MySQL plans for joins, locking reads and critical indexes.

### Transactions and retries

Start writes at a public application use case with explicit rollback rules. Avoid proxy self-invocation. Lock account or rule before target rows in ascending key order. Check affected rows. Keep model calls, external HTTP and user input outside transactions.

Reuse a stable creation key. Identical original payloads return the prior result. Conflicts return 409. V001 stores request_key without an original digest. Review digest storage and retention before strict replay. Never blindly retry uncertain writes.

### V001 transition

|Initial state|Deployment|Verification|
|---|---|---|
|Empty|Flyway runs db/V001__initial.sql and successors.|No baseline or edits to released scripts.|
|Existing V001|Back up and compare tables, columns, keys, generated expressions and version to clean V001. Explicitly baseline at 1.|Only higher versions run. Stop on drift or partial state.|

References    [Flyway baseline](https://documentation.red-gate.com/flyway/reference/commands/baseline)

## 05   Runtime boundaries and observability

### Migration ownership

Initialize-Database.ps1 migrates empty schemas. Existing V001 requires schema comparison and a Windows user-encrypted backup before explicit baseline. Keep schema_migration as legacy evidence. Only flyway_schema_history tracks upgrades. Automatic baselining and clean are disabled. Inspect failures before recovery.

### Access control and logging

|Boundary|Rule|Verification|
|---|---|---|
|Desktop → Java|Loopback 127.0.0.1:18080. Windows DPAPI protects the token. Java mounts its verifier. Rust integration is pending.|Keep tokens out of WebView, URLs and logs. Only health summaries are public. Check account access per call.|
|Java → MySQL|Keep admin for development. lp_migrator runs upgrades. lp_runtime has DML only on named tables.|No runtime DDL or automatic initialisation. Retain the three-connection limit pending measurement.|
|Java → AI|Internal ai:8000 only. Authenticate services before real requests. Allowlist fields and bound payloads.|Off by default. Proposed connect/read limits are 2/30 seconds. Isolate failures. Python has no database secret.|

### Diagnostics

Use structured SLF4J events with time, level, traceId, route template, status, duration and code. Exclude payloads, SQL parameters, activity details, task text, prompts and credentials. Log failures once at the boundary.

References    [OWASP Logging](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html) · [OWASP REST](https://cheatsheetseries.owasp.org/cheatsheets/REST_Security_Cheat_Sheet.html)

## 06   Verification and delivery gates

### Test layers

|Layer|Tools and naming|Pass condition|
|---|---|---|
|Domain and use cases|JUnit Jupiter, *Test. Inject Clock, zone and ports.|Cover success, boundaries, failure and retry. No wall clock, network or real accounts.|
|Architecture|ArchUnit, ArchitectureTest.|No cycles, Spring in domain or Mapper and Row references from api.|
|HTTP|MockMvc and OpenAPI snapshots.|Verify statuses, errors, authentication, invalid input, large IDs and dates.|
|Persistence|Failsafe runs *IT with MySQL 8.4 Testcontainers.|Check equivalent clean and upgrade paths, concurrent conflicts, constraints and full rollback.|
|System|Default and ai Compose profiles.|Java stays healthy without AI. Database loss fails readiness only. Liveness excludes dependencies. No sensitive fixtures in logs.|

### Merge conditions

Use UTF-8, LF, four spaces and Spotless. CI is configured to run mvn -B -ntp verify on an isolated Docker-capable runner with formatting, unit, architecture and integration checks. Runtime containers have no Docker socket. Image packaging alone cannot satisfy verification.

### Adoption and exceptions

Test-Backend.ps1 runs verify in a temporary Maven container. Start-Backend.ps1 -Dev enables the protected contract. Export-OpenApi.ps1 exports backend/openapi.json. Exceptions record impact, rationale and exit criteria.

References    [Spring Boot Test](https://docs.spring.io/spring-boot/reference/testing/spring-boot-applications.html)

## 07   Account and local workspace

R01, R02 · Partial coverage of A01 and A02. WorkspaceUseCase checks ownership on the current data source. VerifiedAccount represents prior verification. A desktop token, request field or database path cannot establish identity.

![Figure 2. Opening a single workspace after account verification.](figures/Workspace_EN.png)

### First binding and offline access

Only an online-verified account may bind an empty, migrated database. Match the exact UTF-8 subject bytes, up to 128 bytes. Store a named time zone, set initiative to L1, pause sensing and leave consent empty. Reopening preserves settings.

Lock the profile row by primary key at READ COMMITTED. The singleton key resolves concurrent first opens. Recheck ownership after a conflict. Deny and roll back on identity mismatch, offline first use or unowned data.

### Daily prompt reservation

Opening a workspace does not consume a prompt. Call claimDailyPrompt immediately before display. L1 allows one reservation when the saved local date is absent or earlier than today in the stored zone. Concurrent calls, reconnects and clock rollback cannot repeat it. A reserved prompt is not retried after a display failure.

### Verification and scope

WorkspaceIT uses disposable MySQL 8.4. TaskUseCase.confirm creates up to eight pending tasks in one transaction. Split mode links steps via parent_id. A replay checks fields and parentage. Conflicts roll back the entire batch.
