# LifePilot  /  Communication contracts  v0.1

## 0.1.9   Implementation status

### Active channels

The main window has 14 IPC commands. The draft command targets POST /api/v1/drafts in the installed app. Both device and session checks apply. Development uses port 18080 and installed builds use 18081. TaskResponse.parentId is a required decimal string or null. Ordinary create and edit requests cannot set it.

### Installed app only

POST /api/v1/activity manages recording, exclusions and daily totals. POST /api/v1/focus accepts get, link, unlink, watch, off, poll, correct and dismiss. Both require device authentication and a signed-in session.

### Write boundaries

plan_preview targets POST /api/v1/plan-previews. generate or manual opens a preview. poll reads it. replan replaces the token and cancel discards the draft. confirm requires the current session’s ID and token. Java calls /internal/v1/interpret for evidence. The model cannot write tasks.

The following sections and diagrams preserve the v0.1 design baseline. This page and the current contracts define runtime behaviour.

## 01   Boundaries and activation

This document defines v1 communication for lightweight B3. Document revision v0.1 tracks the engineering baseline. Interface version v1 identifies compatibility. No business request currently spans all four components. Examples are test inputs only. Desktop startup is independent of the backend.

![Figure 1   Dashed arrows show planned requests. Labels below each component show its current state.](figures/ContractFlow_EN.png)

Figure 1   Dashed arrows show planned requests. Labels below each component show its current state.

|Boundary|Available today|Activation criteria|
|---|---|---|
|React → Rust|One local window. The application command list is empty and calls are rejected.|Register named commands for that window. Validate origin and input. Grant only required permissions.|
|Rust → Java|Java listens on 127.0.0.1:18080. The Rust client is pending.|The host manages credentials and fixed /api/v1/ paths. Never forward arbitrary URLs.|
|Java → Python|Optional service at http://ai:8000 with GET /health only.|Reserve /internal/v1/. Inference requires its own service identity, approved fields and size limits.|
|Java → MySQL|Java owns transactions and storage under a restricted runtime account.|Keep database credentials out of the desktop and AI service. Define transport fields independently.|

### Sources of truth

backend/openapi.json describes Java HTTP. In contracts/v1, transport.json records boundary rules and separates proposed settings. ipc.schema.json defines reserved messages. examples.json holds synthetic fixtures.

## 02   Desktop IPC and data formats

Tauri currently rejects unregistered application commands with the string HOST_COMMAND_UNAVAILABLE. The envelopes below are reserved for approved v1 commands. Schema validation does not grant access.

|Shape|Required content|Rules|
|---|---|---|
|Request|version, requestId, args.|Use integer version 1 and a UUID requestId. Bind the command by name and validate its args separately.|
|Success|version, requestId, ok set to true, data.|Echo the request identifier. Limit the data object to fields the view needs.|
|Failure|version, requestId, ok set to false, error.|The error object permits code and an optional traceId only. Omit raw exceptions and HTTP bodies.|
|Identifiers|Represent BIGINT keys as decimal strings and binary UUIDs as canonical text.|Keep the maximum signed 64-bit value as text. Never pass it through JavaScript Number.|
|Time|Instants use UTC with milliseconds and a Z suffix. Dates use YYYY-MM-DD.|Include an IANA zone for local scheduling. Never silently convert a date to local midnight.|
|Partial update|Omission preserves the value. Only explicitly clearable fields accept null.|Reject unknown write fields. Use camelCase keys and stable enum values.|

### Identifier scope

A requestId identifies one desktop call. Java generates a traceId per HTTP request. Idempotency-Key is reserved for a logical write. Keep the identifiers separate.

## 03   Authentication, errors and privacy

Java exposes summary, liveness and readiness checks. The development and test /v3/api-docs endpoint requires a desktop credential. Default mode disables export. A local client credential identifies the caller. Business operations still require account, profile ownership and permission checks.

|Boundary|Protocol or status|Handling|
|---|---|---|
|Desktop auth|Rust will use the Windows DPAPI-protected token. Java checks Bearer credentials.|Use the fixed loopback origin and reject redirects. Keep tokens out of the WebView, URLs and logs.|
|AI identity|Reserve a separate Java-to-AI credential. Health checks need no credential today.|Never reuse the desktop token. Confirm service identity and consent before sending minimal input.|
|400 / 422|MALFORMED / INVALID_INPUT|Distinguish parsing from field validation. Use only known fields and validation codes.|
|401 / 403|UNAUTHENTICATED / FORBIDDEN|Distinguish missing credentials from denied access. Stop automatic retries.|
|404 / 409|NOT_FOUND / CONFLICT|Reconcile missing or conflicting state and preserve user input.|
|500 / 503|INTERNAL / UNAVAILABLE|Show a safe summary. Preserve manual operation on AI failure. Treat uncertain writes as unresolved.|

### Error projection

Java uses application/problem+json. X-Trace-Id must match traceId in the body and the UUID in instance. Rust should pass only approved codes and trace IDs to the UI. FastAPI HTTP errors and internal model failures remain separate.

## 04   Timeouts, cancellation and write recovery

The proposed section of transport.json defines suggested limits for model-assisted calls. Tests verify the ordering only. The host HTTP client and Java inference call are pending. The settings have no current runtime effect.

![Figure 2   Bars represent proposed nested limits. Durations are not additive.](figures/ContractBudgets_EN.png)

Figure 2   Bars represent proposed nested limits. Durations are not additive.

|Stage|Proposed budget|Timeout and cancellation|
|---|---|---|
|Desktop|40 s for UI wait and 35 s for the host request.|Stop waiting and retain drafts. Ignore cancelled or stale responses.|
|Java → AI|2 s to connect and 30 s for the response.|Respect the remaining caller budget. Default to zero automatic retries.|
|Adapter|One attempt up to 25 s.|Cancel cooperatively. Never switch to an unapproved provider after timeout, failure or invalid output.|
|Write recovery|Reserve a UUID Idempotency-Key.|Reconcile unknown outcomes before resending. Never retry blindly with a new key.|

### Idempotency

Identical requests with the same key should reuse the result. Changed payloads should return 409. V001 stores only request_key. Strict replay needs a payload digest, scope and retention policy. This step leaves the schema unchanged.

## 05   Compatibility and verification

Keep field semantics, types, nullability and error codes stable within v1. Verify old clients before adding optional fields. Removals, new requirements or meaning changes need a new major version. The IPC envelope rejects unknown fields, so both sides must agree on extensions.

|Check|Scope|Failure examples|
|---|---|---|
|Java|MockMvc compares runtime OpenAPI and the snapshot. Check codes, traces and large identifiers.|Paths, security, schemas or fixtures differ. Desktop tests check the server origin separately.|
|TypeScript|Generate types from backend/openapi.json. Check IPC examples, error projection and budgets.|Stale types, excess error details or invalid messages.|
|Rust|Check the rejection code with mock IPC. Project a minimal failure from the Java fixture.|Unexpected command approval or excessive fields in the example.|
|Python|Mount contracts/v1 read-only in verification. Check health, HTTP errors and model failures.|An unreviewed response or code change. Runtime needs no fixtures.|

### Update and verify

After a Java contract change, export the development snapshot with ./Export-OpenApi.ps1 and run npm run contracts:generate in desktop. Commit the generated file with the snapshot. Never edit generated types manually.

At the root, ./Test-Contracts.ps1 runs all four suites. Java integration uses the Docker socket. Run only in trusted workspaces. These tests check consistency. Business calls still require end-to-end acceptance.
