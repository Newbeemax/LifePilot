# LifePilot

LifePilot is a local-first Windows desktop app for managing tasks and planning each day. Version 0.1.8 groups steps by goal and lets you plan selected steps. You decide when a task is complete.

LifePilot 是一款本地优先的 Windows 桌面执行助手。0.1.8 版支持按主任务查看执行进度并将所选步骤加入每日计划。任务成果始终由用户确认。

## Windows installer prototype / Windows 安装原型

The Windows x64 installer (0.1.8) bundles Java 21 and MySQL 8.4. Users do not need to install Java, MySQL or Docker. Setup needs internet access if WebView2 is missing. On first launch, create a local account. LifePilot manages a private database for the current Windows user. The optional local AI companion currently requires Docker.

Windows x64 安装原型（0.1.8）内置 Java 21 和 MySQL 8.4，用户无需自行安装 Java、MySQL 或 Docker。若缺少 WebView2，安装时需要联网。首次启动时创建本地账户，应用为当前 Windows 用户管理独立数据库。当前可选的本地 AI 扩展需要 Docker。

Build with `./Build-Installer.ps1` on a Windows x64 build machine. Rerun setup to recover an interrupted installation. Rollback covers program files only. The prototype supports one local account and validates existing schemas. Automatic schema upgrades remain pending.

在 Windows x64 构建机上运行 `./Build-Installer.ps1` 打包。安装中断后可重新运行安装程序恢复，回退范围仅限程序文件。原型支持单个本地账户，对已有数据库只校验结构，尚未实现自动升级表结构。

### Windows tray / Windows 系统托盘

Closing the main window hides it in the notification area. LifePilot keeps the session and local services running. Click the tray icon or launch LifePilot again to reopen the window. Right-click the icon and select **Quit LifePilot** before updating or uninstalling. If the tray cannot be created, closing the window exits the app.

关闭主窗口会将其隐藏到系统托盘，当前会话及本机服务继续运行。单击托盘图标或再次启动 LifePilot 可唤回窗口。更新或卸载前请右键单击托盘图标，选择 **完全退出 LifePilot**。如果托盘创建失败，关闭窗口将退出应用。

**Start at Windows sign-in** is off by default. Enable it from the installed app’s tray menu for the current Windows user. After initial setup, Windows starts LifePilot in the tray. Opening the workspace still requires sign-in.

**登录 Windows 时启动** 默认关闭，可在安装版托盘菜单中为当前 Windows 用户开启。首次设置完成后，登录 Windows 时应用会在托盘启动，打开工作空间仍需登录。

### Schedule reminders / 日程提醒

After sign-in, LifePilot checks confirmed plan slots every 30 seconds. Untimed entries and deadlines alone do not trigger reminders. Background notices in the installed app omit task titles. Use the bell or the tray menu to pause reminders. An unanswered prompt expires after five minutes without recording feedback.

登录后每 30 秒检查已确认的计划时段。无时段的安排和单独的截止日期不触发提醒。安装版后台提示不显示任务标题。可通过铃铛或托盘菜单开启免打扰。未回应的提醒五分钟后过期，不记为拒绝。

**Try 5 min** starts or resumes a task. Only you can record an outcome. **In 10 min** defers the reminder without moving the task. **Reschedule** opens the plan for that date. Only confirming the edited plan saves a new revision. Dismissing a reminder leaves the task unchanged.

**先试五分钟** 会开始或继续任务，成果由你确认。**十分钟后提醒** 只推迟提醒。**改期** 打开对应日期的计划，编辑并确认后才保存新版本。关闭提醒不会取消任务。

Suggested reminders for estimated time slots have a 30-minute cooldown. Three consecutive expirations pause suggestions for the day. Three explicit rejections among the last five replies turn suggestions off until re-enabled from the bell menu. Reminders for times you set and requested follow-ups remain available.

估算时段建议间隔至少 30 分钟。当天连续三次未回应后暂停当日建议。最近五次反馈中明确拒绝至少三次后，建议将关闭，可从铃铛菜单重新开启。手动定时和主动延后的提醒独立保留。

### Local activity / 本地活动

In the installed Windows app, open **Local activity** (bar chart in the header). Recording is off by default. Add exclusions by executable name before starting. Allow foreground app names and time intervals separately, then select **Start recording**. Optional idle detection skips samples after 60 seconds without input. Otherwise, foreground time can include idle time.

Windows 安装版右上角的柱状图打开**本地活动**。记录默认关闭，可先按程序文件名添加排除项。分别授权前台应用名和起止时间后，点击**开始记录**。可选的空闲检测会在连续 60 秒无输入后跳过采样。未开启时，前台时长可能包含空闲时间。

Recording continues in the tray and resumes on sign-in if still enabled. Samples are five seconds apart. Only adjacent observations of the same app count, with gaps over ten seconds discarded. Reports use the workspace time zone. They never confirm tasks. New exclusions keep existing records. **Pause** stops new records, **Revoke access** also resets permissions, and **Clear all activity** pauses and removes all days of history after confirmation. Details are kept for 14 days and daily totals for 90 days, with cleanup at sign-in, on report access or during sampling. Activity history stays on this PC and is excluded from backups.

开启后，托盘运行期间继续记录，下次登录自动恢复。每 5 秒采样一次，仅累计同一应用相邻两次采样间的时间，超过 10 秒的间隔不计入。按工作空间时区划分日期，记录不影响任务成果。新增排除项会保留历史数据。**暂停记录**停止新增记录，**撤销全部授权**同时重置权限，**清除全部活动记录**在确认后暂停记录并删除所有日期的活动历史。登录、查看报告或采样时清理过期数据，明细保留 14 天，日汇总保留 90 天。活动历史仅保存在本机，不随备份迁移。

### Task links and check-ins / 任务关联与应用提醒

Open **Linked apps** on a task and add Windows executable names such as `idea64.exe`. While recording is authorised and only that task is running, consecutive observations of a linked tool contribute to the task's linked time. This figure covers the retained 14-day activity history. It never changes the task status or outcome. Excluding an app removes its links and related check-ins. Removing the last link turns off the task's check-in. Links stay on this device. Unlink tools before restoring over a workspace with links.

在任务行打开**关联应用**，添加 `idea64.exe` 等 Windows 程序文件名。开启本地活动记录且只有该任务正在执行时，同一工具的连续采样区间才计入关联时长。该数字来自保留的 14 天活动明细，不会改变任务状态或成果。排除应用会解除其关联并移除相应提醒，解除最后一个工具会关闭本任务的应用提醒。关联仅保存在本机，覆盖恢复前需要先解除已有的关联。

For an optional check-in, explicitly select a different executable. After using a linked tool, switching directly to this app for five continuous minutes triggers a question. Recording and idle detection must both be enabled. Unspecified apps, gaps, idle time, multiple active tasks and Do not disturb interrupt detection. A check-in appears at most once per task session, with a 30-minute cooldown across tasks. Feedback acknowledges or corrects the suggestion without changing any outcome.

可为每项任务另行指定一款提醒应用。使用关联工具后直接切换到该应用并连续停留 5 分钟，才会出现询问。需同时开启记录和空闲检测。未指定的应用、采样中断、空闲、多任务同时执行和免打扰都会中断判断。每次任务执行至多提醒一次，跨任务冷却 30 分钟。确认或纠正提醒都不会写入成果。

### Goals and daily plans / 主子任务与每日计划

**Plan steps** opens the daily plan with the goal selected. Choose a date, select steps, then use **Add selected steps**. This appends untimed rows in the original order. Closed steps, steps already on that day and those deferred in the current draft are skipped. Existing time slots remain unchanged. If the selection would exceed 100 entries, reduce it before adding. **Add goal only** schedules the parent separately. Only **Confirm plan** writes changes. A cancelled step counts separately from completed steps. The user decides the goal outcome.

在任务组选择 **安排步骤**，打开每日计划并定位到该主任务。选定日期后勾选步骤，点击 **加入所选步骤**，按拆解顺序追加未定时条目。已结束、当天已安排和本次草稿中已改期的步骤会跳过，原有时间段保持不变。若总数超过 100 项，需减少勾选数量。**仅加主任务** 可单独安排主任务。仅点击 **确认计划** 后写入数据库。已取消步骤单独统计，主任务成果由用户确认。

```mermaid
flowchart LR
  A[Goal / 主任务] --> B[Steps / 执行步骤]
  B --> C[Selection / 勾选]
  C --> D[Day draft / 当日草稿]
  D -->|Confirm / 确认| E[Saved plan / 已保存计划]
  D -->|Discard / 放弃| F[Unchanged / 保留原计划]
  B -->|User feedback / 用户反馈| G[Progress / 步骤进度]
```

### AI task drafts / AI 任务草稿

In the installed Windows app, open **Tasks → AI task drafts**. **Extract tasks** creates a preview of independent items. **Break down a goal** proposes a goal and its steps. Review the original note alongside the titles. Edit, add or remove rows and set any deadlines in device time. **Confirm creation** saves up to eight pending tasks together. Steps link to the goal through `parent_id` and appear under it in confirmation order. Completing a step never completes its parent. **Draft manually** accepts one line per task without a model.

在 Windows 安装版选择 **任务 → AI 任务草稿**。**提取任务**生成独立事项预览，**拆解目标**生成主任务和执行步骤。对照原文增删、修改标题，并按本机时间手动填写截止时间。**确认创建**一次保存最多 8 项待办。步骤通过 `parent_id` 关联主任务，列表可展开或收起步骤。完成步骤不会自动完成主任务。无模型时可选 **手动整理**，每行一项。

The optional companion needs Docker Desktop in Linux container mode and the `lifepilot_ollama_models` volume. Follow **First setup only** under **Local Qwen tool suggestions** to download `qwen3.5:4b` once. From the repository root in PowerShell 7, run **one** start command. The EXE contains neither the model nor this companion.

可选扩展依赖 Docker Desktop 的 Linux 容器及 `lifepilot_ollama_models` 卷。新设备先按下方“本地 Qwen 工具推荐”的“仅首次准备”下载 `qwen3.5:4b`。在仓库根目录使用 PowerShell 7，按硬件选择一条启动命令。安装包不含模型及推理服务。

```powershell
./Start-TaskAI.ps1 -Gpu   # NVIDIA
./Start-TaskAI.ps1        # CPU
./Start-TaskAI.ps1 -Stop  # Stop the bridge only / 仅关闭草稿服务
```

```mermaid
sequenceDiagram
    participant UI as Desktop / 桌面
    participant API as Java
    participant AI as Local Qwen / 本地推理
    participant DB as MySQL
    UI->>API: Generate / 请求预览
    API-->>UI: Pending / 等待
    API->>AI: Note and mode / 原文及模式
    AI-->>API: Titles / 候选标题
    UI->>API: Poll / 查询
    API-->>UI: Preview / 可编辑草稿
    opt User confirms / 用户确认
        UI->>API: Reviewed entries / 已核对条目
        API->>DB: One transaction / 单事务写入
    end
```

Desktop IPC `draft` uses `POST /api/v1/drafts` in the desktop profile. `generate` and `poll` share a session and request ID. The local companion accepts `POST /internal/v1/drafts` on `127.0.0.1:18082` with a separate key in `%LOCALAPPDATA%\LifePilot\task-ai.token`. Only the supplied note (up to 1,000 UTF-16 units) and mode go to the companion. It has no database access. Previews expire on the server after 60 seconds. `confirm` uses the reviewed entries and stable request keys, independently of model availability. Cancel stops polling. An inference already in progress may finish without saving.

桌面 IPC `draft` 使用安装版 `POST /api/v1/drafts`。`generate` 与 `poll` 绑定同一会话和请求编号。推理服务在 `127.0.0.1:18082` 提供 `POST /internal/v1/drafts`，独立密钥位于 `%LOCALAPPDATA%\LifePilot\task-ai.token`。仅传递原文（最多 1,000 个 UTF-16 代码单元）和模式，推理服务无数据库权限。服务端草稿 60 秒后失效。`confirm` 接收核对后的条目，重试沿用每条任务的请求键，无需再次推理。取消后停止轮询，已开始的推理可能继续运行，但不会写入任务。

### Encrypted backup and restore / 加密备份与恢复

In the installed app, select **Backup → Export backup**. Use a separate recovery passphrase (12–128 characters). Save the `.lpb` file and passphrase separately. The passphrase cannot be reset. V001 supports up to 50,000 rows and 8 MiB before compression. Device permissions, activity logs, app associations, device credentials and login passwords stay on the original PC.

在安装版登录后选择**备份 → 导出备份**，设置 12 至 128 个字符的独立恢复口令。请分开保存 `.lpb` 文件和口令，口令无法重置。V001 最多支持 5 万行记录，压缩前上限为 8 MiB。设备授权、活动记录、应用关联、设备凭据和登录密码均不迁移。

On a new PC, sign in with the same username and choose **Backup → Preview restore** before creating tasks or exporting another backup. A new empty workspace adopts the archive identity on confirmation. An existing bound workspace accepts only its own backups. This is a local identity check. It does not verify a cloud account. If the target has device activity or task–app links, restore is blocked. The preview uses an isolated MySQL schema. Confirmation replaces saved work in a transaction, resets permissions and pauses sensing. Save current work separately before replacing it. Sign in again after restore.

换机时先用同名账户登录，在创建任务或另行导出之前选择**备份 → 预览恢复**。首次确认后，空资料库绑定备份中的资料库标识。已绑定的资料库仅接受自身的备份。归属校验仅限本地，不提供云端身份验证。目标库存在设备活动或任务应用关联时，恢复会被阻止。预览使用隔离的 MySQL 库，确认后通过事务替换资料、重置授权并暂停感知。替换前请另存需要保留的当前资料。恢复后重新登录。

## Components / 工程结构

| Directory | Role | 职责 |
|---|---|---|
| [desktop](desktop/) | React and TypeScript interface with a Tauri and Rust host | 桌面界面与宿主 |
| [backend](backend/) | Java 21 and Spring Boot service for sign-in, tasks and daily plans | 登录、任务与计划服务 |
| [db](db/) | MySQL 8.4 schema and Flyway migration | 数据库结构与版本迁移 |
| [ai-service](ai-service/) | FastAPI health service and optional local draft companion | FastAPI 健康检查与可选本机草稿服务 |
| [contracts/v1](contracts/v1/) | Shared schemas, transport constraints and examples | 跨服务契约及样例 |

## Technical documentation / 技术文档

The diagram shows how the desktop preview handles sign-in, tasks and daily plans.

当前预览版通过以下路径处理登录、任务和每日计划。

~~~mermaid
flowchart LR
    UI["React · TypeScript"] -->|IPC| Host["Tauri · Rust"]
    Host -->|Local HTTP| API["Java 21 · Spring Boot"]
    API -->|MyBatis| DB[(MySQL 8.4)]
~~~

The v0.1 documents capture the original design. The desktop host now calls Java over HTTP, although early diagrams show this connection as planned. See the [current contracts](contracts/v1/) and [database schema](db/) for implementation details.

v0.1 文档记录初始设计。早期图中标为预留的桌面宿主与 Java 之间的 HTTP 调用现已接通。现行实现可查阅[接口契约](contracts/v1/)和[数据库结构](db/)。

| Topic / 主题 | English | 中文 |
|---|---|---|
| Domain model and task lifecycle / 领域模型与任务生命周期 | [Markdown](docs/LifePilot-Domain-v0.1_EN.md) · [Word](docs/LifePilot-Domain-v0.1_EN.docx) | [Markdown](docs/LifePilot-Domain-v0.1_CH.md) · [Word](docs/LifePilot-Domain-v0.1_CH.docx) |
| Service contracts / 服务接口契约 | [Markdown](docs/LifePilot-Contracts-v0.1_EN.md) · [Word](docs/LifePilot-Contracts-v0.1_EN.docx) | [Markdown](docs/LifePilot-Contracts-v0.1_CH.md) · [Word](docs/LifePilot-Contracts-v0.1_CH.docx) |
| React and TypeScript / 前端规范 | [Markdown](docs/LifePilot-Frontend-Standards-v0.1_EN.md) · [Word](docs/LifePilot-Frontend-Standards-v0.1_EN.docx) | [Markdown](docs/LifePilot-Frontend-Standards-v0.1_CH.md) · [Word](docs/LifePilot-Frontend-Standards-v0.1_CH.docx) |
| Tauri and Rust / 桌面宿主规范 | [Markdown](docs/LifePilot-Host-Standards-v0.1_EN.md) · [Word](docs/LifePilot-Host-Standards-v0.1_EN.docx) | [Markdown](docs/LifePilot-Host-Standards-v0.1_CH.md) · [Word](docs/LifePilot-Host-Standards-v0.1_CH.docx) |
| Java and Spring Boot / 后端规范 | [Markdown](docs/LifePilot-Java-Standards-v0.1_EN.md) · [Word](docs/LifePilot-Java-Standards-v0.1_EN.docx) | [Markdown](docs/LifePilot-Java-Standards-v0.1_CH.md) · [Word](docs/LifePilot-Java-Standards-v0.1_CH.docx) |
| AI planning design v0.1.9 / AI 时间识别与智能排程设计 | [Markdown](docs/LifePilot-AI-Planning-v0.1.9_EN.md) · [Word](docs/LifePilot-AI-Planning-v0.1.9_EN.docx) | [Markdown](docs/LifePilot-AI-Planning-v0.1.9_CH.md) · [Word](docs/LifePilot-AI-Planning-v0.1.9_CH.docx) |
| AI service / AI 服务规范 | [Markdown](docs/LifePilot-AI-Standards-v0.1_EN.md) · [Word](docs/LifePilot-AI-Standards-v0.1_EN.docx) | [Markdown](docs/LifePilot-AI-Standards-v0.1_CH.md) · [Word](docs/LifePilot-AI-Standards-v0.1_CH.docx) |
| MySQL schema and transactions / 数据库设计与事务 | [Markdown](docs/LifePilot-MySQL-v0.1_EN.md) · [Word](docs/LifePilot-MySQL-v0.1_EN.docx) | [Markdown](docs/LifePilot-MySQL-v0.1_CH.md) · [Word](docs/LifePilot-MySQL-v0.1_CH.docx) |
| Table relationships and fields / 表关系与字段字典 | [Markdown](docs/LifePilot-Tables-v0.1_EN.md) · [Word](docs/LifePilot-Tables-v0.1_EN.docx) | [Markdown](docs/LifePilot-Tables-v0.1_CH.md) · [Word](docs/LifePilot-Tables-v0.1_CH.docx) |

## Developer setup / 开发环境

Run the commands from the project root in PowerShell 7 on Windows. The web preview needs Node.js 24 and npm. The desktop window also requires Rust stable, native build tools and WebView2. The backend uses Docker Desktop in Linux container mode.

在 Windows 项目根目录通过 PowerShell 7 运行。网页预览依赖 Node.js 24 和 npm。桌面窗口还需 Rust stable、原生构建工具及 WebView2。后端使用 Docker Desktop 的 Linux 容器模式。

| Command | Purpose / 用途 |
|---|---|
| `./Start-Desktop.ps1 web` | Preview the interface in a browser / 浏览器预览 |
| `./Start-Desktop.ps1` | Launch the desktop application / 启动桌面应用 |
| `./Start-Backend.ps1` | Start MySQL and Java / 启动数据库和后端 |
| `./Start-Backend.ps1 -WithAI` | Include the optional AI service / 同时启动可选 AI 服务 |
| `docker compose --profile ai stop` | Stop services and retain the data volume / 停止服务并保留数据卷 |

Start the backend before signing in through the desktop app. On first setup, choose a local password for the admin account in PowerShell. The browser preview cannot sign in. Opt-in activity recording requires the installed app. The default AI service exposes only a health check. Desktop task drafts use the separate local companion. The database launcher creates credentials under `.local/` on first use. Keep that directory private and preserve the credentials for the existing data volume.

开发版登录前需先启动后端，首次配置在 PowerShell 中设置本机密码。浏览器预览无法登录，应用活动功能仅限安装版授权使用。默认 AI 服务只开放健康检查，安装版任务草稿通过独立的本机扩展推理。首次启动数据库时，脚本会在 `.local/` 下生成凭据。请妥善保存与当前数据卷配套的凭据，避免将该目录对外共享。

### Local Qwen tool suggestions / 本地 Qwen 工具推荐

The optional development profile uses Qwen3.5-4B. Supply a task and approved filenames over stdin. The result is a one-based index, with zero for no match. The CLI cannot read the database, apply links or decide outcomes. The Windows installer uses local rules and does not include the model or call a cloud provider.

可选开发环境使用 Qwen3.5-4B。标准输入只提供任务和已授权的候选文件名。结果从 1 开始编号，0 表示不推荐。命令行不能读取数据库、写入关联或判断成果。Windows 安装版使用本地规则，不内置模型，不调用云端。

With the external `lifepilot_ollama_models` volume provisioned, run the following in PowerShell 7. Omit `-f compose.gpu.yaml` for CPU mode. The inference network has no host port. Provisioning the volume on a new machine requires a separate online model download.

在 PowerShell 7 中使用已准备好的外部模型卷 `lifepilot_ollama_models`。CPU 模式去掉 `-f compose.gpu.yaml`。推理网络不映射宿主机端口。新设备需单独联网下载模型。

```powershell
# First setup only / 仅首次准备
$image = (docker compose --profile local-model config --format json | ConvertFrom-Json).services.ollama.image
docker volume create lifepilot_ollama_models
docker run --rm -v lifepilot_ollama_models:/root/.ollama -e OLLAMA_NO_CLOUD=1 --entrypoint /bin/sh $image -ec 'ollama serve & sleep 3 && ollama pull qwen3.5:4b'

# Offline inference / 本地推理
$opts = @('-f','compose.yaml','-f','compose.gpu.yaml','--profile','ai','--profile','local-model')
docker compose @opts build ai
docker compose @opts up -d --no-deps --wait ollama
docker compose @opts run --rm --no-deps -T ai python -m app.suggest_tool --warmup
'{"task":"编写 Java 后端单元测试","apps":["excel.exe","idea64.exe","spotify.exe"]}' | docker compose @opts run --rm --no-deps -T ai python -m app.suggest_tool
docker compose @opts stop ollama
```

## Verification / 验证

Use Git and Python 3.11 or later for repository checks. The full suite requires the toolchains above and Docker access. Run it only in a trusted checkout.

仓库检查依赖 Git 和 Python 3.11 及以上版本。完整验证依赖上述工具链及 Docker，仅在可信工作区运行。

```powershell
python tools/check_repo.py
python -m unittest discover -s tools -p test_git_checks.py
./Test-Contracts.ps1
```
