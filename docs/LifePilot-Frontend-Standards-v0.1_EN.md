# LifePilot  /  Frontend engineering standards  v0.1

## 0.1.9   Implementation status

### Task row and activity panel

TaskApps manages links per task. Linking a tool leaves recording off. The Local activity panel requests separate consent for app names, intervals and optional idle detection. StepGroup preserves confirmation order. StepPicker appends eligible steps to the draft. Confirming the plan persists them.

### Check-in conditions

With recording and idle detection enabled, use a linked tool during a single running task, then switch directly to the chosen check-in app for five minutes. Idle time, unknown apps and Do not disturb interrupt detection.

### Task drafts and plan previews

TaskDrafts extracts tasks or splits goals. AiPlan accepts local AI results or one title per line. Changes to durations, goals or hours require a new preview. Refresh after expiry or a revision conflict. Only confirmation adds tasks and a plan revision. Manual auto-scheduling still uses Scheduler.ts.

The following sections and diagrams preserve the v0.1 design baseline. This page and the current contracts define runtime behaviour.

## 01   Modules and dependency direction

The lightweight B3 desktop UI lives in desktop/src. Node.js 24 and npm build the React 19, TypeScript 5.9, Vite 7 and Tailwind CSS 4 application. The current static launch screen starts without Docker or a backend service.

![Figure 1   Arrows point to permitted imports. Dark boxes exist today. Light boxes are reserved.](figures/FrontendLayers_EN.png)

Figure 1   Arrows point to permitted imports. Dark boxes exist today. Light boxes are reserved.

|Location|Responsibility|Allowed local imports|
|---|---|---|
|main.tsx|Check the root and mount in Strict Mode with the build version.|app and the global styles.css file.|
|app|Compose the UI and supply host operations to future features.|Other app files, shared, features and platform.|
|shared|Reusable UI, value types and pure functions.|Other shared files only. BrandMark lives in shared/ui.|
|features|Group views, state and events by feature when first needed.|The same feature and shared. The app layer coordinates separate features.|
|platform|Wrap approved host commands once available.|Other platform files and shared. Only this layer may import Tauri API submodules.|

### Dependency changes

Use relative paths inside the project. ESLint checks static, type-only and dynamic imports as well as re-exports. A new runtime dependency requires review of its purpose, bundle cost and permissions, plus changes to desktop/tooling/layers.mjs and its tests.

## 02   Types, components and state

Strict TypeScript applies to src and vite.config.ts. Components handle presentation and interaction. The Java service owns confirmed business state. State starts locally and moves to the nearest common parent when shared.

|Area|Convention|Review criteria|
|---|---|---|
|Files|Components use PascalCase and .tsx. Other modules use .ts. Hook names start with use.|Name component exports. Keep tests beside the code with a .test.ts or .test.tsx suffix.|
|Types|Use import type. Explicit any and non-null assertions are prohibited. Validate external input as unknown.|Handle missing indexed values. Distinguish omitted fields from explicit nulls.|
|Props|Use read-only props, on for event callbacks and handle for local handlers.|Report intent through callbacks. Never mutate inputs or issue writes during render.|
|State|Use useState for simple input and useReducer with discriminated unions for related transitions.|Derive values during render. Keep loading, success, empty and error states mutually exclusive.|
|Effects|Start actions in event handlers. Use Effects to synchronise with external systems and declare dependencies.|Remove listeners and timers. Cancel stale requests or ignore late responses. Remounts must never duplicate writes.|

### Shared state and new dependencies

The scaffold has no router, global store or query cache. Consider additional libraries when independent navigation history, cross-window synchronisation or repeated reads justify them. Record ownership, invalidation and recovery behaviour with the change.

### Formatting

Prettier uses LF and a target width of 90 columns. ESLint checks unused declarations, non-null assertions, Hook usage and Fast Refresh boundaries. Keep exceptions local and document the reason.

## 03   Host communication and privacy

The WebView uses restricted IPC through platform. Model output is limited to candidate titles. Creating a task and confirming its outcome are independent actions.

|Boundary|Permitted behaviour|Limits and checks|
|---|---|---|
|Build|Vite exposes the public package.json version. The dev server binds to port 1420 on 127.0.0.1.|Automatic VITE_* exposure is disabled. Keep tokens, database details and private paths out of builds.|
|UI|The app layer passes typed operations to features. Views receive only the fields they display.|Views cannot access HTTP, WebSocket, Node.js, databases or Tauri globals directly.|
|Host|Wrap only reviewed commands in platform. Rust validates input and permissions, holds local credentials and calls Java.|No arbitrary URLs, paths or generic command forwarding. Document scope and revocation for new capabilities.|
|Contract|Generate types from backend/openapi.json. Map responses to a minimal view model.|There are no business paths today. Review nullability, semantics and backwards compatibility on each change.|
|Retention|Keep drafts in memory. Delegate persistence to authorised services.|Keep personal data out of Web Storage and IndexedDB. Exclude private values from consoles, errors and test fixtures.|

### Failure and recovery

Preserve input if the host is unavailable and mark the action incomplete. Stop automatic retries after a denial. Reconcile uncertain writes with the service before retrying. Show safe messages and public trace IDs only. Hide stacks and raw responses.

Static checks catch common boundary violations. Runtime access depends on host capabilities, command validation and backend authentication.

## 04   Desktop presentation and accessibility

The default window measures 880 × 580 with a minimum of 480 × 360. The launch screen has one main landmark and one level-one heading. It uses local artwork and system fonts. The build supplies the version and tests compare it with Tauri configuration.

|Area|Convention|Acceptance criteria|
|---|---|---|
|Colour|The @theme block in styles.css defines canvas, ink, muted, brand and accent.|Use semantic colours. Target at least 4.5 to 1 for normal text. Pair status colours with text or an icon.|
|Typography|Prefer Segoe UI, Microsoft YaHei and system sans-serif fonts. Use relative units for text.|Allow long English and Chinese text to wrap. Primary actions and key status must remain reachable in small windows.|
|Semantics|Prefer native buttons, inputs and headings. Mark decorative graphics with aria-hidden.|Name interactive controls and associate errors with their inputs. Essential guidance must work without hover.|
|Keyboard|Keep focus visible and in reading order. Return focus to the trigger on dismissal.|Actions and cancellation work by keyboard alone. Routine reminders must preserve focus in other windows.|
|Feedback|State the situation, available action and exit. Announce routine updates politely.|Avoid repeated announcements and blame. Respect reduced motion. Keep controls usable during transitions.|

### Visual review

Review layout, window and font changes at the default and minimum sizes, at 100% and 150% system scaling, with Chinese and English text and keyboard navigation. Record the combinations actually checked. Component tests cover document structure and declared behaviour.

## 05   Verification and merge criteria

The dependency baseline is desktop/package-lock.json. Run npm ci in desktop on first setup and after lockfile changes. The launcher installs automatically only when node_modules is absent. Frontend verification requires no Rust, Docker, MySQL or personal credentials.

|Entry|Scope|Pass criteria|
|---|---|---|
|format:check|Prettier checks source, tests, styles and configuration.|No formatting differences. Use npm run format only when rewriting files.|
|lint|ESLint checks TypeScript, React, layer boundaries and restricted globals.|Zero errors and warnings. Keep restrictions and host permissions intact.|
|test|Vitest checks layers and versions in Node. Testing Library checks the shell in jsdom.|Allowed and rejected imports behave as expected. Mounting and unmounting never call fetch.|
|build|Run npm run build in desktop for type checking and Vite bundling.|No type errors. Produce dist/index.html and local assets. Exclude build output from Git.|
|Desktop|At the root, Start-Desktop.ps1 check validates TypeScript and Rust. The build mode produces a debug binary.|For host changes, check window response and WebView2 startup on Windows. The debug build omits installers.|

### Local and continuous integration

At the root, ./Start-Desktop.ps1 verify runs npm run verify in desktop. It checks generated types first, then the first four checks in order. Any failure stops the run.

The frontend.yml workflow in .github/workflows runs npm ci and verify on Ubuntu with Node.js 24 for contract, Java snapshot, desktop, launcher or workflow changes. Add both positive and negative tests for new import boundaries. Record host and visual checks separately.
