# LifePilot  /  AI service standards  v0.1

## 0.1.14 · Goal actions and daily plans

ChatGPT expansion requests one exercise, duration and observable check per day for explicit goals of 2 to 14 days. A mismatched count keeps the selected direction available for manual retry. The app proposes availability in workspace time. The default window is 19:00 to 22:00, beginning tomorrow if the start time has passed. Users can change all windows, edit dates individually or clear availability.

Goal previews use a separate 28-day horizon. The scheduler fits at most one complete action per date around existing commitments. Scheduling existing steps reuses each original task and creates independent subtasks only for additional repetitions. Confirmation checks day revisions and task state inside a single transaction. A conflict on any day rolls back the batch. Outcomes still require user confirmation.

~~~mermaid
flowchart LR
 A[Goal suggestions] --> B[Daily actions]
 C[Existing steps] --> D[Durations and repeats]
 B --> E[Local schedule preview]
 D --> E
 E --> F{User decision}
 F -->|Confirm| G[Validate and save daily plans]
 F -->|Adjust| E
~~~

## 0.1.13 · One-week plans and validation

The ChatGPT adapter recognises one-week requests in English and Chinese. Expansion requires seven distinct exercises with observable outcomes and individual time estimates. The session retains the chosen direction. The first trial duration applies only to the trial. Failed validation preserves the selection and logs a reason category. A retry requires an explicit user action.

The local scheduler places at most one exercise per available date in chronological order. The preview shows total minutes and the number scheduled. Only confirmation writes tasks. A live account test covered suggestions and expansion. Offline tests covered the desktop interaction and scheduling.

## 0.1.12 · Windows goal planner test build

Local inference remains the default. ChatGPT plan access covers only suggestions and expansion of the selected direction. Other providers are placeholders. API keys and background inference are outside this release.

~~~mermaid
flowchart LR
 U[Explicit generation] --> T[Tauri validation]
 T --> J[Java session and preview]
 J --> Q[Local Qwen]
 J --> G[Authorised catalog and Responses API]
 Q --> V[Validate options and actions]
 G --> V
 V --> R[Edit and confirm]
 R --> S[Schedule and save locally]
~~~

- The goal_preview command carries plan controls. Rust validates actions, model slugs and response fields. The desktop Java service owns browser sign-in, the loopback callback, PKCE, ID token validation, refresh and revocation. Windows DPAPI ciphertext, host ID and preferences stay outside MySQL and migration bundles. Disconnect clears local tokens and retains registration identifiers for reauthorisation.
- Each preview binds a single model from the authorised catalog. Users trigger suggestion and expansion separately. Only completed stream results enter local field validation. No automatic replay or fallback after cancellation, timeout or loss of access. The session counter covers received completion events.
- Run tools/check_windows_installer.py for disconnected state and unknown model rejection. Live validation requires sign-in, model discovery, suggestions, expansion, restart recovery and rejection after disconnect.

## 0.1.9   Implementation status

### Local model

The optional local-model profile runs qwen3.5:4b with Ollama. Weights use a separate volume. The inference network publishes no host port. The Windows installer uses local rules and contains no model.

### Drafts and tool suggestions

The draft endpoint extracts titles in extract or split mode. POST /internal/v1/interpret returns up to eight candidates with quotes and UTF-16 offsets. Java checks the evidence and resolves dates. The model cannot access plans. app.suggest_tool remains a CLI for tool suggestions.

### Runtime and fallback

Draft inference has a 28-second limit. The Java plan job waits up to 35 seconds. If inference fails or output is invalid, the note remains editable and Use lines bypasses the model. There is no cloud fallback. See the README for setup.

The following sections and diagrams preserve the v0.1 design baseline. This page and the current contracts define runtime behaviour.

## 01   Service scope and module boundaries

The default service exposes GET /health only. The separate draft companion accepts authenticated Java requests on 127.0.0.1:18082. Only note text and mode reach inference. Activity, account and database records stay outside the request.

![Figure 1   Test adapter flow. Horizontal arrows show success. Downward arrows show failure outcomes.](figures/AIFlow_EN.png)

Figure 1   Test adapter flow. Horizontal arrows show success. Downward arrows show failure outcomes.

|Module|Responsibility|Boundary|
|---|---|---|
|main.py|Create the application and register the health check.|Startup and health checks make no provider or database calls.|
|http_errors.py|Map HTTP, validation and unexpected errors to fixed responses.|Keep request values, exceptions and stack traces out of the response.|
|inference.py|Define ModelAdapter, Payload and the single-attempt call boundary.|Independent of FastAPI, provider SDKs and storage.|
|tests|Use synthetic inputs to check HTTP behaviour, failures and the container.|Fake providers and probe routes exist only in tests.|

### Ownership of data and decisions

Java owns account access, business rules and transactions. Model results are proposals. Python must never write to the database, execute system actions or replace user confirmation.

## 02   Deployment and dependencies

The service runs on Python 3.12 in a Linux container. The baseline uses FastAPI 0.168.4, Pydantic 2.14.4 and Uvicorn 0.58.0. The last stage of ai-service/Dockerfile builds the runtime image.

|Area|Configuration|Acceptance criteria|
|---|---|---|
|Startup|Compose puts the ai service in the optional ai profile. The default stack starts MySQL and Java.|Java has no AI startup dependency. AI health can be checked independently.|
|Network|Use only the internal inference network at http://ai:8000.|No host port, database network or external model access.|
|Privileges|Use UID and GID 10002, a read-only root, no Linux capabilities and no privilege escalation.|No host directories, database credentials, model keys or Docker socket mounts.|
|Runtime|Pin direct and transitive packages in requirements.txt. Install listed wheels only and run pip check.|Missing or conflicting dependencies fail the build. Exclude tests and verification tools from runtime.|
|Verification|requirements-dev.txt includes the runtime pins, Ruff, mypy, pytest and a test client.|Both verify and runtime derive from base. Keep the verification image out of service deployment.|

### Version changes

On upgrades, review both dependency lists and Python compatibility, rebuild and rerun isolated checks. The python:3.12-slim base tag can resolve to a newer patch on a fresh pull.

## 03   Model adapters and failure handling

The internal invoke function accepts an optional adapter, validated input, an output type and a positive time budget. The asynchronous adapter returns untrusted data. Only a dictionary that passes strict validation becomes a typed result. Tests are the only current callers.

|Internal result|Condition|Required behaviour|
|---|---|---|
|MODEL_DISABLED|No adapter is configured.|Skip inference and model discovery. Never switch to the cloud.|
|MODEL_TIMEOUT|A provider timeout or expired deadline.|Cancel pending work and discard late data. Adapters must cooperate with cancellation.|
|MODEL_UNAVAILABLE|The adapter raises another exception.|Return a fixed status. Never expose the provider error or retry automatically.|
|MODEL_INVALID_OUTPUT|Non-dictionary, missing field, wrong type or unexpected field.|Discard the response. Reject coercion and partial results.|
|Cancellation|The caller cancels a pending request.|Propagate cancellation. Never apply old results after an account switch.|

### Time budgets and inputs

A missing adapter returns immediately. Otherwise the timeout must be finite and positive. Async deadlines depend on the adapter yielding control and cannot interrupt blocking native computation. A future provider must also limit request size, concurrency and total elapsed time.

### Fallback acceptance   R10 / A12

The caller must retain the original input, offer manual saving and prevent duplicate writes. Current tests cover the Python boundary. End-to-end acceptance awaits the application and UI.

## 04   HTTP and privacy

GET /health returns HTTP 200 and {"status":"UP"} when the process can respond. It makes no claim about model readiness. Interactive docs, OpenAPI, debug mode, slash redirects and access logging are disabled.

|Status|Response|Handling|
|---|---|---|
|200|The status field is UP.|No provider, version, model path or credential information.|
|404|The code is NOT_FOUND.|Unknown routes, inference and documentation paths are unavailable.|
|405|The code is METHOD_NOT_ALLOWED.|Preserve the Allow header. The health route accepts GET only.|
|422|The code is INVALID_REQUEST.|A test-only route verifies that invalid values are never echoed.|
|500|The code is AI_INTERNAL_ERROR.|Catch unexpected failures before the response starts. The application logs the fixed code only.|
|Other HTTP errors|The code is HTTP_ERROR.|Preserve the status and hide framework or provider details.|

### Authorisation and minimum input

Before exposing inference, require service authentication, account and consent checks and request and response size limits. Java may send only the fields needed for the operation. Exclude raw activity, privacy exclusions, credentials and unrelated history.

### Logs and diagnostics

Application error logs must exclude raw requests, model outputs, exception text and personal data. Tests check responses and container logs with a synthetic marker. Define purpose, retention and access for new log fields.

## 05   Verification and merge criteria

Run ./Test-AI.ps1 at the repository root with PowerShell 7, Docker Compose and Linux containers. The first build needs access to the base image and packages. Unit tests run without networking in a separate container with contracts/v1 mounted read-only.

|Stage|Checks|Pass criteria|
|---|---|---|
|Configuration|Inspect the resolved ai profile, privileges and network.|No host ports, mounts, secrets, extra networks or service dependencies.|
|Style and types|Ruff checks formatting, imports and code rules. mypy runs in strict mode.|Both app and tests pass. Target 96 columns per line.|
|Unit tests|pytest uses fake adapters, synthetic requests and isolated app instances.|Cover health, redaction, cancellation, timeouts, late results, invalid schemas and disabled inference.|
|Runtime|Start only ai in a temporary Compose project. Pass the probe via standard input.|Check health, effective privileges, absence of test tools, live HTTP responses and logs.|
|Cleanup|Remove the temporary container, network and runtime image on exit.|Preserve development services, database volumes and the previous AI state.|

### Continuous integration

The ai.yml workflow in .github/workflows runs the same script when contracts, service code, Compose settings, the verification script or workflow change. Dependency pins, container isolation and privacy checks are merge criteria.

### Integration criteria

Real providers require separate tests for resource limits, semantic validity, service identity, consent withdrawal and manual fallback. No API key or model file is needed today.
