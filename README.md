# LifePilot

English · [简体中文](README_CH.md)

LifePilot is a Windows desktop planner. Write down what you want to do and when you’re free. It fits tasks around existing plans and shows you what can wait. Your tasks and schedule stay on your computer.

**[Download for Windows x64](https://github.com/Newbeemax/LifePilot/releases/download/v0.1.11-rc.1/LifePilot-0.1.11-win-x64-Setup.exe)** · 111 MiB · [v0.1.11 RC 1 notes and SHA-256](https://github.com/Newbeemax/LifePilot/releases/tag/v0.1.11-rc.1)

This installer is unsigned. Background memory use is still high.

## Can I fit in half an hour of Java today?

> I need two hours this morning to prepare a presentation and an hour to finish some paperwork by 5 pm. I might go out this afternoon. I’d like to spend half an hour on Java if there’s time.

Say you’re free from 9 to noon and 2 to 5, with a meeting from 3 to 4. That leaves five hours. All three tasks fit, with **90 minutes to spare**. LifePilot flags the possible outing for you to review without blocking off the afternoon.

![A day with three tasks, a fixed meeting and 90 minutes to spare](docs/figures/Planning019-3_EN.png)

Once you confirm the plan, a little paper swallow on your desktop can remind you when it’s time to study. Still busy? Snooze the reminder for ten minutes. If half an hour feels like a stretch, try five minutes first. You decide when you’re done.

## Finding a place to start

Type “I want to learn Java” in **Tasks → Goal planner**. With local AI enabled, you can explore different approaches, pick a first exercise and see how to check your work. Try just one exercise or plan the next few days.

You can also use LifePilot with AI turned off. Enter one task per line to plan your day and get reminders.

## v0.1.14 local test build · ChatGPT goal planning

The download above still points to v0.1.11 RC 1. These instructions apply to a locally built v0.1.14. Skip Docker and Qwen at the end of setup if you only need ChatGPT.

1. Sign in to your local workspace. Open **Tasks → AI models → OpenAI · ChatGPT → Sign in with ChatGPT**. Review the app name and permissions in the system browser. Never enter a ChatGPT password or API key in LifePilot.
2. Pick an available level or exact model and choose **Set as default**. Qwen is the initial default. **Test connection** refreshes the model list without inference.
3. In **Goal planner**, try “Learn Java in 20 minutes a day”. Check the input and model before **Get suggestions**. Choose **Expand with ChatGPT** to draft concrete actions. Each step uses plan allowance. Regeneration uses another request. Review the editable steps and schedule before saving.
4. Select **Disconnect** in AI models. If network revocation fails, check authorisation in ChatGPT settings. Sign in again on a new device.

Only goal generation can use ChatGPT. Authentication and model discovery do not include goal content. Inference receives the submitted goal, constraints and, for expansion, the chosen direction. No calendar, database or activity history is uploaded. Task drafts, time extraction, scheduling and reminders keep their existing workflows. A failed cloud request never switches providers automatically. Cancelling a preview cannot undo usage already incurred.

Expand “Prepare for PTE for two weeks starting tomorrow, 19:00–21:00 daily”. Check the 14 exercises and available hours. **Preview** shows dates, start and end times, activities and checks. **Confirm and schedule** saves the reviewed times together. For saved steps, use **Daily plan → Schedule across days** to set dates, durations and repetitions locally without another GPT request.

Levels are LifePilot categories based on the available model catalog. Auto selects only Fast, Standard or Deep. The session counter covers reported completed responses only. Check ChatGPT for actual plan usage. [Official sign-in guide](https://developers.openai.com/siwc/quickstart)

```mermaid
flowchart LR
 A[Goal and constraints] --> B{User selection}
 B --> C[Local Qwen]
 B --> D[ChatGPT plan]
 C --> E[Validate and edit locally]
 D --> E
 E --> F[Schedule locally and confirm]
```

## Try it on Windows

Run the installer linked above. It includes Java 21 and MySQL 8.4. If WebView2 is missing, setup needs an internet connection. Local AI is optional and requires separate setup.

1. Create a local account and open **Daily plan → AI plan preview**.
2. Choose today or one of the next six days. Enter a title per line and select **Use lines** to try it without Docker or AI.
3. Optionally set your available hours. Review the proposed day and choose **Confirm & save**. Cancelling leaves the saved plan unchanged.

For natural language, start the optional local AI service below and select **Generate preview**.

<details>
<summary>Optional local AI · Qwen3.5-4B</summary>

**AI1 installer (local build, separate from the RC 1 download above).** Choose an empty, writable folder on a local drive. Upgrades reuse the installed location. To move, uninstall the app first. The workspace and Docker storage stay separate.

On the final page select **Set up Docker + Qwen3.5 4B** or run **LifePilot - Local AI** from Start. The setup imports the bundled service, prepares Docker Desktop if missing, downloads missing components (several GB) and tests a sample draft. Review any Docker agreement yourself. If Windows needs a restart for WSL 2, reopen the shortcut afterwards. Use **LifePilot - Stop AI** to stop only this stack and retain the model. Containers restart with Docker until stopped. Closing the desktop window leaves them running.

**RC 1 or source builds.** Stop the AI1 stack first as both use localhost port 18082. Use PowerShell 7 in the repository root with Docker Desktop running Linux containers. The first download needs internet access.

```powershell
# First setup only / 仅首次准备
$image = (docker compose --profile local-model config --format json | ConvertFrom-Json).services.ollama.image
docker volume create lifepilot_ollama_models
docker run --rm -v lifepilot_ollama_models:/root/.ollama -e OLLAMA_NO_CLOUD=1 --entrypoint /bin/sh $image -ec 'ollama serve & sleep 3 && ollama pull qwen3.5:4b'

./Start-TaskAI.ps1          # CPU
# ./Start-TaskAI.ps1 -Gpu   # NVIDIA
```

Only the note goes to the local interpreter. The model has no database access. There is no cloud fallback. Stop the bridge and model when finished.

```powershell
./Start-TaskAI.ps1 -Stop
docker compose --profile local-model stop ollama
```

</details>

<details>
<summary>Daily use · reminders, activity, task drafts and backup</summary>

### Windows tray

Closing the main window hides it in the notification area. LifePilot keeps the session and local services running. Click the tray icon or launch LifePilot again to reopen the window. Right-click the icon and select **Quit LifePilot** before updating or uninstalling. If the tray cannot be created, closing the window exits the app.

**Start at Windows sign-in** is off by default. Enable it from the installed app’s tray menu for the current Windows user. After initial setup, Windows starts LifePilot in the tray. Opening the workspace still requires sign-in.

### Desktop companion

On a fresh installation, a folded-paper swallow appears after sign-in. After an upgrade, select **Reminder settings → Show desktop companion** or **Find companion** in the tray. Drag to move, click to open controls or double-click to reopen LifePilot. The tray also controls still mode and activity sensing. Hiding the companion leaves reminder settings unchanged.

Schedule bubbles offer a five-minute trial, a ten-minute follow-up or a link to the plan. A trial starts or resumes the task. Only you can confirm its outcome. Optional focus check-ins let you correct the prompt or dismiss it. Closing a bubble records no answer. Desktop alerts omit task and application names. Locking the screen or entering full-screen mode suppresses pop-ups.

### Schedule reminders

After sign-in, LifePilot checks confirmed plan slots every 30 seconds. Untimed entries and deadlines alone do not trigger reminders. Background notices in the installed app omit task titles. Use the bell or the tray menu to pause reminders. An unanswered prompt expires after five minutes without recording feedback.

**Try 5 min** starts or resumes a task. Only you can record an outcome. **In 10 min** defers the reminder without moving the task. **Reschedule** opens the plan for that date. Only confirming the edited plan saves a new revision. Dismissing a reminder leaves the task unchanged.

Suggested reminders for estimated time slots have a 30-minute cooldown. Three consecutive expirations pause suggestions for the day. Three explicit rejections among the last five replies turn suggestions off until re-enabled from the bell menu. Reminders for times you set and requested follow-ups remain available.

### Local activity

In the installed Windows app, open **Local activity** (bar chart in the header). Recording is off by default. Add exclusions by executable name before starting. Allow foreground app names and time intervals separately, then select **Start recording**. Optional idle detection skips samples after 60 seconds without input. Otherwise, foreground time can include idle time.

Recording continues in the tray and resumes on sign-in if still enabled. Samples are five seconds apart. Only adjacent observations of the same app count, with gaps over ten seconds discarded. Reports use the workspace time zone. They never confirm tasks. New exclusions keep existing records. **Pause** stops new records, **Revoke access** also resets permissions, and **Clear all activity** pauses and removes all days of history after confirmation. Details are kept for 14 days and daily totals for 90 days, with cleanup at sign-in, on report access or during sampling. Activity history stays on this PC and is excluded from backups.

### Task links and check-ins

Open **Linked apps** on a task and add Windows executable names such as `idea64.exe`. While recording is authorised and only that task is running, consecutive observations of a linked tool contribute to the task's linked time. This figure covers the retained 14-day activity history. It never changes the task status or outcome. Excluding an app removes its links and related check-ins. Removing the last link turns off the task's check-in. Links stay on this device. Unlink tools before restoring over a workspace with links.

For an optional check-in, explicitly select a different executable. After using a linked tool, switching directly to this app for five continuous minutes triggers a question. Recording and idle detection must both be enabled. Unspecified apps, gaps, idle time, multiple active tasks and Do not disturb interrupt detection. A check-in appears at most once per task session, with a 30-minute cooldown across tasks. Feedback acknowledges or corrects the suggestion without changing any outcome.

### Saving goals and scheduling actions

Open **Tasks → Goal planner** and enter “I want to learn Java”. With the local AI extension running, choose **Get suggestions** to compare directions, first exercises and ways to check the result. **Enter manually** works without the model.

- Save just the goal, try one standalone task, or save the current stage with up to 14 actions. Each action title includes its check. The conversation, estimates and future stages stay in the preview.
- Adjust available times over the next 28 days. Existing commitments stay in place. Unplaced actions remain unscheduled. Confirm all proposed dates at once or save actions first and confirm days separately.
- Select **Continue a saved goal** to add another stage. Each stage is a parent task. Only its actions go on the calendar. You decide when work is complete.

### Goals and daily plans

**Plan steps** opens the daily plan with the goal selected. Choose a date, select steps, then use **Add selected steps**. This appends untimed rows in the original order. Closed steps, steps already on that day and those deferred in the current draft are skipped. Existing time slots remain unchanged. If the selection would exceed 100 entries, reduce it before adding. **Add goal only** schedules the parent separately. Only **Confirm plan** writes changes. A cancelled step counts separately from completed steps. The user decides the goal outcome.

### AI task drafts

In the installed Windows app, open **Tasks → AI task drafts**. **Extract tasks** creates a preview of independent items. **Break down a goal** proposes a goal and its steps. Review the original note alongside the titles. Edit, add or remove rows and set any deadlines in device time. **Confirm creation** saves up to eight pending tasks together. Steps link to the goal through `parent_id` and appear under it in confirmation order. Completing a step never completes its parent. **Draft manually** accepts one line per task without a model.

Desktop IPC `draft` uses `POST /api/v1/drafts` in the desktop profile. `generate` and `poll` share a session and request ID. The local AI service accepts `POST /internal/v1/drafts` on `127.0.0.1:18082` with a separate key in `%LOCALAPPDATA%\LifePilot\task-ai.token`. Only the supplied note (up to 1,000 UTF-16 units) and mode go to the AI service. It has no database access. Previews expire on the server after 60 seconds. `confirm` uses the reviewed entries and stable request keys, independently of model availability. Cancel stops polling. An inference already in progress may finish without saving.

### Encrypted backup and restore

In the installed app, select **Backup → Export backup**. Use a separate recovery passphrase (12–128 characters). Save the `.lpb` file and passphrase separately. The passphrase cannot be reset. V001 supports up to 50,000 rows and 8 MiB before compression. Device permissions, activity logs, app associations, device credentials and login passwords stay on the original PC.

On a new PC, sign in with the same username and choose **Backup → Preview restore** before creating tasks or exporting another backup. A new empty workspace adopts the archive identity on confirmation. An existing bound workspace accepts only its own backups. This is a local identity check. It does not verify a cloud account. If the target has device activity or task–app links, restore is blocked. The preview uses an isolated MySQL schema. Confirmation replaces saved work in a transaction, resets permissions and pauses sensing. Save current work separately before replacing it. Sign in again after restore.

</details>

## How it works

```mermaid
flowchart LR
    UI["React + TypeScript"] -->|IPC| Host["Tauri / Rust"]
    Host -->|HTTP| API["Java 21 / Spring Boot"]
    API -->|MyBatis| DB[("MySQL 8.4")]
    API -.->|Optional parsing and goal suggestions| AI["FastAPI"]
    AI --> Model["Ollama / Qwen3.5-4B"]
```

**Goal planning.** The [goal panel](desktop/src/app/goals/GoalPlanner.tsx) in local mode sends submitted text to the [local recommendation service](ai-service/app/recommendation/service.py). Actions are expanded after you choose a direction. The [preview session](backend/src/main/java/app/lifepilot/application/goal/GoalPreviewSession.java) lasts ten minutes and replaces the token on review. The [commit service](backend/src/main/java/app/lifepilot/application/goal/GoalCommitService.java) rechecks revisions, tasks and times for each day and reuses saved action IDs. The model has no plan write access.

**Daily planning.**

1. **Extract.** [AiPlan](desktop/src/app/AiPlan.tsx) sends a note through the [Rust host](desktop/src-tauri/src/adapters/backend/preview.rs). The optional [interpreter](ai-service/app/planning/interpreter.py) returns up to eight candidates with source quotes.
2. **Schedule.** [TimeNormalizer](backend/src/main/java/app/lifepilot/domain/plan/TimeNormalizer.java) resolves dates in the workspace time zone. [ScheduleEngine](backend/src/main/java/app/lifepilot/domain/plan/ScheduleEngine.java) keeps existing slots and finds continuous gaps that respect deadlines and step order.
3. **Commit.** [AiPlanUseCase](backend/src/main/java/app/lifepilot/application/plan/AiPlanUseCase.java) checks the reviewed version and saves new tasks and a single plan revision in one transaction. Refresh after expiry or a competing edit.

## Build from source

Run the commands from the project root in PowerShell 7 on Windows. The web preview needs Node.js 24 and npm. The desktop window also requires Rust stable, native build tools and WebView2. The backend uses Docker Desktop in Linux container mode.

Use a Git client with SHA-256 repository support. Run these commands in a trusted checkout.

```powershell
git clone --branch develop https://github.com/Newbeemax/LifePilot.git
cd LifePilot
./Start-Backend.ps1
./Start-Desktop.ps1
```

Start the backend before signing in through the desktop app. On first setup, choose a local password for the admin account in PowerShell. The browser preview cannot sign in. Opt-in activity recording requires the installed app. The default AI service exposes only a health check. Desktop task drafts use the separate local AI service. The database launcher creates credentials under `.local/` on first use. Keep that directory private and preserve the credentials for the existing data volume.

For a UI-only preview run `./Start-Desktop.ps1 web`. For the installed features, build the Windows x64 package with `./Build-Installer.ps1`. Output goes to `.local/installers/`. Quit the app from the tray before updating.

<details>
<summary>Development profiles and tool suggestions</summary>

Build with `./Build-Installer.ps1` on a Windows x64 build machine. Rerun setup to recover an interrupted installation. Rollback covers program files only. The prototype supports one local account and validates existing schemas. Automatic schema upgrades remain pending.

| Command | Purpose / 用途 |
|---|---|
| `./Start-Desktop.ps1 web` | Preview the interface in a browser / 浏览器预览 |
| `./Start-Desktop.ps1` | Launch the desktop application / 启动桌面应用 |
| `./Start-Backend.ps1` | Start MySQL and Java / 启动数据库和后端 |
| `./Start-Backend.ps1 -WithAI` | Include the optional AI service / 同时启动可选 AI 服务 |
| `docker compose --profile ai stop` | Stop services and retain the data volume / 停止服务并保留数据卷 |

The optional development profile uses Qwen3.5-4B. Supply a task and approved filenames over stdin. The result is a one-based index, with zero for no match. The CLI cannot read the database, apply links or decide outcomes. The Windows installer uses local rules and does not include the model or call a cloud provider.

With the external `lifepilot_ollama_models` volume provisioned, run the following in PowerShell 7. Omit `-f compose.gpu.yaml` for CPU mode. The inference network has no host port. Provisioning the volume on a new machine requires a separate online model download.

```powershell
# Offline inference / 本地推理
$opts = @('-f','compose.yaml','-f','compose.gpu.yaml','--profile','ai','--profile','local-model')
docker compose @opts build ai
docker compose @opts up -d --no-deps --wait ollama
docker compose @opts run --rm --no-deps -T ai python -m app.suggest_tool --warmup
'{"task":"编写 Java 后端单元测试","apps":["excel.exe","idea64.exe","spotify.exe"]}' | docker compose @opts run --rm --no-deps -T ai python -m app.suggest_tool
docker compose @opts stop ollama
```

</details>

## Local error logs

Windows installations built from this source write diagnostics to `%LOCALAPPDATA%\app.lifepilot.desktop\runtime\logs\errors.jsonl`. The development host uses `.local/logs/`. Rotation keeps the current and previous file, up to 512 KiB each. These logs stay outside `.lpb` backups.

Find a failure by `timeMs` (Unix milliseconds), `operation` and `code`. API errors include a `traceId` matching the backend response and, where applicable, a recognised `action`. For example, `AI_NOT_CONFIGURED` means the local AI extension has not been configured. Manual entry remains available. In development, run `docker compose logs backend` for Java service logs.

## Verification

Windows checks cover isolated installation, offline use, restart, upgrade from v0.1.10, rejection of a damaged package and recovery from an interrupted upgrade. Run the checks below against your build.

Use Git and Python 3.11 or later for repository checks. The full suite requires the toolchains above and Docker access. Run it only in a trusted checkout.

```powershell
python tools/check_repo.py
python -m unittest discover -s tools -p test_git_checks.py
./Test-Contracts.ps1
```

The installer check uses a temporary account and database. Close the desktop app and stop the AI extension to free the local ports. Add `--live` to exercise local inference with Docker and a provisioned model volume.

```powershell
python tools/check_goal_flow.py .local/installers/LifePilot-0.1.14-win-x64-Setup.exe
```

## Technical documentation

The v0.1 documents capture the original design. The desktop host now calls Java over HTTP, although early diagrams show this connection as planned. See the [current contracts](contracts/v1/) and [database schema](db/) for implementation details.

| Topic / 主题 | English | 中文 |
|---|---|---|
| Domain model and task lifecycle / 领域模型与任务生命周期 | [Markdown](docs/LifePilot-Domain-v0.1_EN.md) · [Word](docs/LifePilot-Domain-v0.1_EN.docx) | [Markdown](docs/LifePilot-Domain-v0.1_CH.md) · [Word](docs/LifePilot-Domain-v0.1_CH.docx) |
| Service contracts / 服务接口契约 | [Markdown](docs/LifePilot-Contracts-v0.1_EN.md) · [Word](docs/LifePilot-Contracts-v0.1_EN.docx) | [Markdown](docs/LifePilot-Contracts-v0.1_CH.md) · [Word](docs/LifePilot-Contracts-v0.1_CH.docx) |
| React and TypeScript / 前端规范 | [Markdown](docs/LifePilot-Frontend-Standards-v0.1_EN.md) · [Word](docs/LifePilot-Frontend-Standards-v0.1_EN.docx) | [Markdown](docs/LifePilot-Frontend-Standards-v0.1_CH.md) · [Word](docs/LifePilot-Frontend-Standards-v0.1_CH.docx) |
| Tauri and Rust / 桌面宿主规范 | [Markdown](docs/LifePilot-Host-Standards-v0.1_EN.md) · [Word](docs/LifePilot-Host-Standards-v0.1_EN.docx) | [Markdown](docs/LifePilot-Host-Standards-v0.1_CH.md) · [Word](docs/LifePilot-Host-Standards-v0.1_CH.docx) |
| Java and Spring Boot / 后端规范 | [Markdown](docs/LifePilot-Java-Standards-v0.1_EN.md) · [Word](docs/LifePilot-Java-Standards-v0.1_EN.docx) | [Markdown](docs/LifePilot-Java-Standards-v0.1_CH.md) · [Word](docs/LifePilot-Java-Standards-v0.1_CH.docx) |
| AI planning v0.1.9 / AI 排程与验收 | [Markdown](docs/LifePilot-AI-Planning-v0.1.9_EN.md) · [Word](docs/LifePilot-AI-Planning-v0.1.9_EN.docx) | [Markdown](docs/LifePilot-AI-Planning-v0.1.9_CH.md) · [Word](docs/LifePilot-AI-Planning-v0.1.9_CH.docx) |
| AI service / AI 服务规范 | [Markdown](docs/LifePilot-AI-Standards-v0.1_EN.md) · [Word](docs/LifePilot-AI-Standards-v0.1_EN.docx) | [Markdown](docs/LifePilot-AI-Standards-v0.1_CH.md) · [Word](docs/LifePilot-AI-Standards-v0.1_CH.docx) |
| MySQL schema and transactions / 数据库设计与事务 | [Markdown](docs/LifePilot-MySQL-v0.1_EN.md) · [Word](docs/LifePilot-MySQL-v0.1_EN.docx) | [Markdown](docs/LifePilot-MySQL-v0.1_CH.md) · [Word](docs/LifePilot-MySQL-v0.1_CH.docx) |
| Table relationships and fields / 表关系与字段字典 | [Markdown](docs/LifePilot-Tables-v0.1_EN.md) · [Word](docs/LifePilot-Tables-v0.1_EN.docx) | [Markdown](docs/LifePilot-Tables-v0.1_CH.md) · [Word](docs/LifePilot-Tables-v0.1_CH.docx) |
