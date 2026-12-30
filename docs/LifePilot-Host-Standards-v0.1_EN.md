# LifePilot  /  Desktop host standards  v0.1

## 0.1.9   Implementation status

### Desktop host

The Windows installation manages Java and MySQL. Closing the window hides it in the tray when available. Quit ends the services. Start at sign-in is opt-in.

### Sessions and draft requests

Rust checks origin, payload and session. draft handles task drafts. plan_preview forwards generate, manual, poll, replan, cancel and confirm. The WebView polls without receiving the model credential. After consent, Java rechecks permissions on each five-second sample.

### Privacy boundary

The WebView cannot submit sample times or activity events. Exclusions remove affected links and check-in settings. Device permissions, links and activity history stay out of migration archives.

The following sections and diagrams preserve the v0.1 design baseline. This page and the current contracts define runtime behaviour.

## 01   Runtime boundaries and responsibilities

The lightweight B3 host in desktop/src-tauri uses Rust 2021 and Tauri 2. It opens the local launch screen without reading user activity, accessing a database or contacting Java. The Java core owns business rules and transactions.

![Figure 1   Green arrows show startup. Red branches show a failed check or a rejected application call.](figures/HostFlow_EN.png)

Figure 1   Green arrows show startup. Red branches show a failed check or a rejected application call.

|Module|Current responsibility|Boundary|
|---|---|---|
|main.rs|Validate configuration, build the host, open the window and start the event loop.|Coordinate startup and exit. The app and mock tests share build_host.|
|policy.rs|Check the window, grant scope and navigation targets.|Pure decisions with no file, credential or activity access.|
|commands.rs|Reject unregistered application calls.|No business commands. Tauri checks plugin permissions separately.|
|platform.rs|Reserved for Windows integration.|Under src/adapters. No tray, monitoring or collection is active.|
|backend.rs|Reserved for local Java transport.|Under src/adapters. No client, credential reads or requests yet.|

### Dependencies and scope

Keep one Rust crate. Route external capabilities through adapters. The host never duplicates task transitions or connects directly to MySQL or FastAPI.

## 02   Window, origin and permissions

Tauri can load capabilities from files by default. The explicit main-shell entry targets only the local main window and grants no permissions. Startup rejects an empty list, wildcard windows, remote grants and extra permissions. Any grant requires coordinated changes to configuration, policy and tests.

|Control|Baseline|Rejection criteria|
|---|---|---|
|Window|With create set to false, the host opens a single main window at index.html.|Extra windows, automatic creation, a global Tauri object or native file drops.|
|Development|Only http://127.0.0.1:1420 is allowed. Development policy permits a WebSocket there for live updates.|Different hosts, protocols or ports, including the Java service on 18080.|
|Local build|On Windows, http://tauri.localhost serves the bundled assets.|No fallback to Vite. Reject requests to open another window.|
|Navigation|Check the parsed origin. Allow the root or /index.html with an optional fragment.|Reject credentials, query strings, file locations and external pages.|
|Content policy|Restrict script and connection sources. Block objects, frames, form submissions and base URL changes.|Exclude the development WebSocket and inline style exception from the bundled policy.|

### Permission review

Document the window, purpose, resource, consent point and revocation effect for each new permission. Technical access alone cannot authorise data collection. Check user consent and exclusions first.

Framework references    [Tauri capabilities](https://v2.tauri.app/security/capabilities/) · [Content Security Policy](https://v2.tauri.app/security/csp/)

## 03   IPC and system adapters

The current commands.rs returns a fixed error for application calls. Each future inter-process communication (IPC) command must describe one operation. Callers may not choose executables, arbitrary paths, destination URLs or forwarding methods.

|Step|Integration requirement|Verification|
|---|---|---|
|Registration|List commands explicitly, declare app permissions with AppManifest and scope grants by window.|Test unauthorised windows, unknown commands and plugins. Each new command needs an explicit grant.|
|Request|Use named types. Check lengths, enums, ranges and required fields. Identify the caller in the host.|Invalid input returns a stable code. No system or service access follows rejection.|
|Platform|The platform adapter checks consent and exclusions before subscribing to system events.|On revocation, unsubscribe and clear pending events. Treat failed detection as unknown.|
|Service|The backend adapter targets a fixed local Java endpoint. Credentials stay in the host. Return minimal data.|Exclude tokens, raw responses and connection details. Reconcile uncertain writes before retrying.|
|Lifecycle|Keep blocking work off the window thread. Assign an owner to every listener, timer and background task.|Cover startup failure, close, revocation and exit. Repeated cleanup must have no duplicate effects.|

### Contract ownership

Java’s OpenAPI snapshot defines transport fields. Rust handles protocol adaptation and access checks. The contracts/v1 folder defines reserved messages and time budgets. No business commands are registered.

## 04   Errors and diagnostics

Return expected failures through Result. The host maps startup failures to fixed codes and exits unsuccessfully. A rejected application command ends only that call. Keep raw errors, paths and arguments out of the UI.

|Code|Condition|Current handling|
|---|---|---|
|HOST_CONFIGURATION_REJECTED|The compiled window or grant fails the static shell policy.|Stop before opening the UI. Review the window and main-shell grant.|
|HOST_STARTUP_FAILED|Tauri cannot build the application.|Exit. The app reports only a fixed code on standard error.|
|HOST_WINDOW_FAILED|Window or WebView creation returns an error.|Stop startup. Preserve navigation policy and never open a browser as a fallback.|
|HOST_COMMAND_UNAVAILABLE|An application call reaches the rejection handler.|Return a fixed error without reflecting command names, payloads or internal details.|

### Logging and privacy

The host has no file logger, remote diagnostics or activity collection. Future diagnostics may include essential event types, error codes, elapsed time and sanitised correlation IDs. Exclude window titles, task text, usage details, credentials and full payloads.

### Rust conventions

Project code forbids unsafe Rust. Clippy rejects unwrap, expect, dbg!, todo! and unimplemented!. Keep modules private by default. Handle recoverable errors explicitly. The module that acquires a resource owns its release.

## 05   Verification and merge criteria

From the repository root, ./Start-Desktop.ps1 host checks formatting, lints and tests in desktop/src-tauri. It requires stable Rust, rustfmt, Clippy and native build tools. The checks run without starting the UI, Docker or backend services.

|Check|Scope|Pass criteria|
|---|---|---|
|Format|cargo fmt --all -- --check|No differences. Check mode leaves source files unchanged.|
|Lint|cargo clippy --locked --all-targets -- -D warnings|No warnings for any target. Dependencies match Cargo.lock.|
|Tests|cargo test --locked --all-targets|All configuration, navigation, content policy and mock IPC tests pass with no private data.|
|UI regression|./Start-Desktop.ps1 verify|Window and UI changes pass formatting, ESLint, UI tests, type checks and Vite bundling.|
|Windows|./Start-Desktop.ps1 dev and ./Start-Desktop.ps1 build|Both modes display the product name and version. Closing the window exits the app. No installer is built.|

### Continuous integration

The host.yml workflow in .github/workflows runs the first three checks for changes to contracts, the host, launcher or workflow. Verify the actual WebView2 window and page content on Windows separately.

### Change record

Include positive and negative tests for permission changes. Record scope and revocation behaviour. Commit the lockfile with dependency changes. Exclude tools, build caches and private data from Git.
