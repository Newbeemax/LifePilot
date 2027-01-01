# LifePilot

[English](README.md) · 简体中文

LifePilot 是一款 Windows 桌面助手。写下今天想做的事，告诉它哪些时间有空，它会绕开已有的安排，帮你看看今天能做完多少。任务和计划都保存在你的电脑上。

**[下载 Windows x64 安装包](https://github.com/Newbeemax/LifePilot/releases/download/v0.1.11-rc.1/LifePilot-0.1.11-win-x64-Setup.exe)** · 111 MiB · [v0.1.11 候选版说明与 SHA-256](https://github.com/Newbeemax/LifePilot/releases/tag/v0.1.11-rc.1)

此版本尚未签名，后台内存占用仍偏高。

## 今天还能腾出半小时学 Java 吗？

> 上午得花两小时准备汇报，五点前还要整理完文档，大概要一小时。下午可能要出门。如果来得及，想学半小时 Java。

假设你今天上午九点到十二点、下午两点到五点有空，三点到四点已经约了会。扣掉会议，今天还有五个小时。汇报、文档和半小时 Java 都排得下，**还剩一个半小时**。出门的事没定下来，LifePilot 会把它标为待定，暂时不占用时间。

![一天的安排，会议时间不变，三项任务之间还留有 90 分钟空档](docs/figures/Planning019-3_CH.png)

确认计划后，到了学习时间，桌面上的折纸小燕会弹出提醒。手头还忙，可以让它十分钟后再来。要是觉得半小时有点长，也可以先试五分钟。什么时候算做完，由你决定。

## 如果还没想好从哪儿开始

在 **任务 → 目标建议** 里写下“我想学 Java”。启用本地 AI 后，你可以看看有哪些学习方向、第一步能做什么、怎样检验自己学会了没有。挑一个练习试试，或把接下来几天想做的事一起排进计划。

你也可以关着 AI 使用 LifePilot。把任务一行一条写下来，照样能安排时间、设置提醒。

## v0.1.14 本地测试版 · 使用 ChatGPT 生成方案

上方 GitHub 下载仍指向 v0.1.11 RC 1。以下步骤适用于本地构建的 v0.1.14。只使用 ChatGPT 时，安装完成页可跳过 Docker 和 Qwen。

1. 登录本地工作区，在任务页打开 **AI 模型 → OpenAI · ChatGPT → 使用 ChatGPT 登录**。在系统浏览器核对应用名称和授权范围。请勿在 LifePilot 输入 ChatGPT 密码或 API Key。
2. 选择账户可用的等级或具体型号，点击 **设为默认**。初始默认是本地 Qwen。**测试连接** 只刷新模型目录，真实推理需在目标建议中验证。
3. 在 **目标建议** 中输入「我想学 Java，每天可以投入 20 分钟」。检查输入、限制与模型，再点 **获取建议**。选择方向后点 **用 ChatGPT 展开方案**。这两步分别使用会员额度，重新生成会额外调用。检查行动和预计时间，预览后自主确认保存。
4. 在 **AI 模型** 中断开连接。若网络故障导致远端撤销失败，请在 ChatGPT 设置中检查授权。更换设备后需要重新授权。

仅目标建议可使用 ChatGPT。登录和模型目录请求不包含目标内容。推理时仅提供本次输入、限制及展开时所选的方向，不上传活动记录、数据库或已有日程。任务草稿、时间识别、排程和提醒沿用原流程。云端失败时不会自动切换模型。取消预览无法撤回已提交的请求，已发生的用量仍可能计入会员额度。

展开「明天开始，两周备考 PTE，每晚 19:00–21:00」后，核对 14 项练习和建议时段。点击 **预览** 查看日期、起止时间、练习与验收要求。**确认保存并排期** 一次写入所有已排时段。已有步骤可在 **每日计划 → 跨日排程** 分配日期、每次时长和重复天数，无需再次请求 GPT。

等级为应用内分类，可用性取决于官方目录。自动模式仅在快速、标准、深度中选择。用量数字只统计本次运行收到的完成事件，会员实际额度以 ChatGPT 为准。[官方会员授权说明](https://developers.openai.com/siwc/quickstart)

```mermaid
flowchart LR
 A[目标与限制] --> B{用户选择}
 B --> C[本机 Qwen]
 B --> D[ChatGPT 会员授权]
 C --> E[本地校验与编辑]
 D --> E
 E --> F[本地排程与确认保存]
```

## 在 Windows 上体验

运行上方下载的安装包。内置 Java 21 和 MySQL 8.4，缺少 WebView2 时需要联网安装。本地 AI 可选，需单独配置。

1. 创建本地账户，进入 **每日计划 → AI 计划预览**。
2. 选择今天或未来六天中的一天。每行输入一项任务，点击 **按行预览** 即可体验，无需 Docker 或 AI。
3. 按需设置可用时段，核对安排后点击 **确认并保存**。取消预览会保留原计划。

使用自然语言时，先启动下方的本机 AI 扩展，再选择 **AI 生成预览**。

<details>
<summary>可选本地 AI · Qwen3.5-4B</summary>

**AI1 本地构建版**与上方下载的 RC 1 分开提供。首次安装可选择本机可写空目录，升级沿用原路径。更换路径前请先卸载旧程序。个人工作区和 Docker 存储位置独立于程序目录。

在完成页勾选 **自动部署 Docker 和 Qwen3.5 4B**，或从开始菜单运行 **LifePilot - Local AI**。安装程序会导入内置推理服务，缺少 Docker Desktop 时引导安装，下载缺失组件（数 GB）并生成测试草稿。Docker 许可需本人确认。若启用 WSL 2 后要求重启，重启后再次打开该入口。服务随 Docker 启动，关闭主窗口后继续运行。使用 **LifePilot - Stop AI** 可停止本项目的 AI 服务并保留模型。

**RC 1 或源码版**与 AI1 共用本机端口 18082，请先停止 AI1 服务。在仓库根目录使用 PowerShell 7，Docker Desktop 需启用 Linux 容器。首次下载需要联网。

```powershell
# First setup only / 仅首次准备
$image = (docker compose --profile local-model config --format json | ConvertFrom-Json).services.ollama.image
docker volume create lifepilot_ollama_models
docker run --rm -v lifepilot_ollama_models:/root/.ollama -e OLLAMA_NO_CLOUD=1 --entrypoint /bin/sh $image -ec 'ollama serve & sleep 3 && ollama pull qwen3.5:4b'

./Start-TaskAI.ps1          # CPU
# ./Start-TaskAI.ps1 -Gpu   # NVIDIA
```

计划解析只向本地推理服务发送原文，模型无数据库权限。失败时保留手动操作，不切换云端。用完后可关闭扩展和模型。

```powershell
./Start-TaskAI.ps1 -Stop
docker compose --profile local-model stop ollama
```

</details>

<details>
<summary>日常操作 · 提醒、活动记录、任务草稿与备份</summary>

### Windows 系统托盘

关闭主窗口会将其隐藏到系统托盘，当前会话及本机服务继续运行。单击托盘图标或再次启动 LifePilot 可唤回窗口。更新或卸载前请右键单击托盘图标，选择 **完全退出 LifePilot**。如果托盘创建失败，关闭窗口将退出应用。

**登录 Windows 时启动** 默认关闭，可在安装版托盘菜单中为当前 Windows 用户开启。首次设置完成后，登录 Windows 时应用会在托盘启动，打开工作空间仍需登录。

### 桌面伙伴

新安装用户登录后默认显示折纸小燕。升级用户可在「提醒设置 → 显示桌面伙伴」中开启，也可从托盘选择「找回桌宠」。拖动可改变位置，单击展开操作，双击返回工作台。托盘可切换静态模式、暂停应用感知。隐藏桌宠不改变提醒设置。

日程气泡支持先做 5 分钟、10 分钟后再提醒或查看计划。试做只会开始或恢复任务，成果由本人确认。专注回访支持纠正或暂时忽略，直接关闭气泡不记录反馈。桌面提醒不显示任务名和应用名，锁屏或全屏时暂停弹窗。

### 日程提醒

登录后每 30 秒检查已确认的计划时段。无时段的安排和单独的截止日期不触发提醒。安装版后台提示不显示任务标题。可通过铃铛或托盘菜单开启免打扰。未回应的提醒五分钟后过期，不记为拒绝。

**先试五分钟** 会开始或继续任务，成果由你确认。**十分钟后提醒** 只推迟提醒。**改期** 打开对应日期的计划，编辑并确认后才保存新版本。关闭提醒不会取消任务。

估算时段建议间隔至少 30 分钟。当天连续三次未回应后暂停当日建议。最近五次反馈中明确拒绝至少三次后，建议将关闭，可从铃铛菜单重新开启。手动定时和主动延后的提醒独立保留。

### 本地活动

Windows 安装版右上角的柱状图打开**本地活动**。记录默认关闭，可先按程序文件名添加排除项。分别授权前台应用名和起止时间后，点击**开始记录**。可选的空闲检测会在连续 60 秒无输入后跳过采样。未开启时，前台时长可能包含空闲时间。

开启后，托盘运行期间继续记录，下次登录自动恢复。每 5 秒采样一次，仅累计同一应用相邻两次采样间的时间，超过 10 秒的间隔不计入。按工作空间时区划分日期，记录不影响任务成果。新增排除项会保留历史数据。**暂停记录**停止新增记录，**撤销全部授权**同时重置权限，**清除全部活动记录**在确认后暂停记录并删除所有日期的活动历史。登录、查看报告或采样时清理过期数据，明细保留 14 天，日汇总保留 90 天。活动历史仅保存在本机，不随备份迁移。

### 任务关联与应用提醒

在任务行打开**关联应用**，添加 `idea64.exe` 等 Windows 程序文件名。开启本地活动记录且只有该任务正在执行时，同一工具的连续采样区间才计入关联时长。该数字来自保留的 14 天活动明细，不会改变任务状态或成果。排除应用会解除其关联并移除相应提醒，解除最后一个工具会关闭本任务的应用提醒。关联仅保存在本机，覆盖恢复前需要先解除已有的关联。

可为每项任务另行指定一款提醒应用。使用关联工具后直接切换到该应用并连续停留 5 分钟，才会出现询问。需同时开启记录和空闲检测。未指定的应用、采样中断、空闲、多任务同时执行和免打扰都会中断判断。每次任务执行至多提醒一次，跨任务冷却 30 分钟。确认或纠正提醒都不会写入成果。

### 保存目标与安排时间

在 **任务 → 目标建议** 输入“我想学 Java”。启用本机 AI 扩展后，点击 **获取建议**，比较方向、首次试做和核验方式。也可以直接选择 **手动填写**，无需启动模型。

- 可以只保存目标、试做一项独立任务，或保存当前阶段及最多 14 项行动。行动名称和核验说明一起保存。原始对话、估时和后续阶段仅用于预览。
- 未来 28 天内的可用时段支持批量和逐日修改。已有安排保持原位，放不下的行动会列为暂不排期。可一次确认排期，也可先保存行动再按日期确认。
- 在 **继续已有目标** 中选择目标，可再添加一个阶段。每个阶段是一项主任务，只有行动参与排程。任务完成情况由用户确认。

### 主子任务与每日计划

在任务组选择 **安排步骤**，打开每日计划并定位到该主任务。选定日期后勾选步骤，点击 **加入所选步骤**，按拆解顺序追加未定时条目。已结束、当天已安排和本次草稿中已改期的步骤会跳过，原有时间段保持不变。若总数超过 100 项，需减少勾选数量。**仅加主任务** 可单独安排主任务。仅点击 **确认计划** 后写入数据库。已取消步骤单独统计，主任务成果由用户确认。

### AI 任务草稿

在 Windows 安装版选择 **任务 → AI 任务草稿**。**提取任务**生成独立事项预览，**拆解目标**生成主任务和执行步骤。对照原文增删、修改标题，并按本机时间手动填写截止时间。**确认创建**一次保存最多 8 项待办。步骤通过 `parent_id` 关联主任务，列表可展开或收起步骤。完成步骤不会自动完成主任务。无模型时可选 **手动整理**，每行一项。

桌面 IPC `draft` 使用安装版 `POST /api/v1/drafts`。`generate` 与 `poll` 绑定同一会话和请求编号。推理服务在 `127.0.0.1:18082` 提供 `POST /internal/v1/drafts`，独立密钥位于 `%LOCALAPPDATA%\LifePilot\task-ai.token`。仅传递原文（最多 1,000 个 UTF-16 代码单元）和模式，推理服务无数据库权限。服务端草稿 60 秒后失效。`confirm` 接收核对后的条目，重试沿用每条任务的请求键，无需再次推理。取消后停止轮询，已开始的推理可能继续运行，但不会写入任务。

### 加密备份与恢复

在安装版登录后选择**备份 → 导出备份**，设置 12 至 128 个字符的独立恢复口令。请分开保存 `.lpb` 文件和口令，口令无法重置。V001 最多支持 5 万行记录，压缩前上限为 8 MiB。设备授权、活动记录、应用关联、设备凭据和登录密码均不迁移。

换机时先用同名账户登录，在创建任务或另行导出之前选择**备份 → 预览恢复**。首次确认后，空资料库绑定备份中的资料库标识。已绑定的资料库仅接受自身的备份。归属校验仅限本地，不提供云端身份验证。目标库存在设备活动或任务应用关联时，恢复会被阻止。预览使用隔离的 MySQL 库，确认后通过事务替换资料、重置授权并暂停感知。替换前请另存需要保留的当前资料。恢复后重新登录。

</details>

## 实现方式

```mermaid
flowchart LR
    UI["React + TypeScript"] -->|IPC| Host["Tauri / Rust"]
    Host -->|HTTP| API["Java 21 / Spring Boot"]
    API -->|MyBatis| DB[("MySQL 8.4")]
    API -.->|可选原文解析与目标建议| AI["FastAPI"]
    AI --> Model["Ollama / Qwen3.5-4B"]
```

**目标建议**　[目标面板](desktop/src/app/goals/GoalPlanner.tsx) 在本机模式下把提交的文字交给[本机推荐服务](ai-service/app/recommendation/service.py)。选定方向后再展开行动。[预览会话](backend/src/main/java/app/lifepilot/application/goal/GoalPreviewSession.java) 有效期为十分钟，重新预览会替换令牌。[保存服务](backend/src/main/java/app/lifepilot/application/goal/GoalCommitService.java) 按天复核版本、任务和时段，复用已保存的行动编号。模型无法直接写入计划。

**每日计划**

1. **提取**　[AiPlan](desktop/src/app/AiPlan.tsx) 经 [Rust 宿主](desktop/src-tauri/src/adapters/backend/preview.rs) 发起请求。可选的[本地解析服务](ai-service/app/planning/interpreter.py) 返回最多 8 个候选项及原文证据。
2. **排程**　[TimeNormalizer](backend/src/main/java/app/lifepilot/domain/plan/TimeNormalizer.java) 按工作空间时区处理日期。[ScheduleEngine](backend/src/main/java/app/lifepilot/domain/plan/ScheduleEngine.java) 保留既有安排，按截止时间与步骤顺序寻找连续空档。
3. **确认**　[AiPlanUseCase](backend/src/main/java/app/lifepilot/application/plan/AiPlanUseCase.java) 复核版本，在同一事务中写入新任务和一个计划版本。预览过期或其他窗口已修改当日计划时，需要刷新。

## 从源码运行和构建

在 Windows 项目根目录通过 PowerShell 7 运行。网页预览依赖 Node.js 24 和 npm。桌面窗口还需 Rust stable、原生构建工具及 WebView2。后端使用 Docker Desktop 的 Linux 容器模式。

使用支持 SHA-256 仓库的 Git 客户端，在可信环境中执行。

```powershell
git clone --branch develop https://github.com/Newbeemax/LifePilot.git
cd LifePilot
./Start-Backend.ps1
./Start-Desktop.ps1
```

开发版登录前需先启动后端，首次配置在 PowerShell 中设置本机密码。浏览器预览无法登录，应用活动功能仅限安装版授权使用。默认 AI 服务只开放健康检查，安装版任务草稿通过独立的本机扩展推理。首次启动数据库时，脚本会在 `.local/` 下生成凭据。请妥善保存与当前数据卷配套的凭据，避免将该目录对外共享。

仅预览界面可运行 `./Start-Desktop.ps1 web`。体验安装版功能请执行 `./Build-Installer.ps1`，生成的 Windows x64 安装包位于 `.local/installers/`。升级前请从托盘完全退出应用。

<details>
<summary>开发配置与工具推荐</summary>

在 Windows x64 构建机上运行 `./Build-Installer.ps1` 打包。安装中断后可重新运行安装程序恢复，回退范围仅限程序文件。原型支持单个本地账户，对已有数据库只校验结构，尚未实现自动升级表结构。

| Command | Purpose / 用途 |
|---|---|
| `./Start-Desktop.ps1 web` | Preview the interface in a browser / 浏览器预览 |
| `./Start-Desktop.ps1` | Launch the desktop application / 启动桌面应用 |
| `./Start-Backend.ps1` | Start MySQL and Java / 启动数据库和后端 |
| `./Start-Backend.ps1 -WithAI` | Include the optional AI service / 同时启动可选 AI 服务 |
| `docker compose --profile ai stop` | Stop services and retain the data volume / 停止服务并保留数据卷 |

可选开发环境使用 Qwen3.5-4B。标准输入只提供任务和已授权的候选文件名。结果从 1 开始编号，0 表示不推荐。命令行不能读取数据库、写入关联或判断成果。Windows 安装版使用本地规则，不内置模型，不调用云端。

在 PowerShell 7 中使用已准备好的外部模型卷 `lifepilot_ollama_models`。CPU 模式去掉 `-f compose.gpu.yaml`。推理网络不映射宿主机端口。新设备需单独联网下载模型。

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

## 本地错误日志

从当前源码构建的 Windows 安装版将错误写入 `%LOCALAPPDATA%\app.lifepilot.desktop\runtime\logs\errors.jsonl`。开发版桌面宿主使用 `.local/logs/`。每个文件最多 512 KiB，保留当前文件与上一个文件。日志不随 `.lpb` 备份迁移。

按 `timeMs`（Unix 毫秒）、`operation` 和 `code` 定位故障。接口错误可通过 `traceId` 与后端响应对应，多操作接口还会列出已识别的 `action`。例如 `AI_NOT_CONFIGURED` 表示尚未配置本机 AI，手动录入仍可用。开发环境中使用 `docker compose logs backend` 查看 Java 服务日志。

## 验证

Windows 验收覆盖隔离安装、离线使用、重启、从 v0.1.10 升级、损坏包拒绝与中断恢复。下方命令用于复验本地构建。

仓库检查依赖 Git 和 Python 3.11 及以上版本。完整验证依赖上述工具链及 Docker，仅在可信工作区运行。

```powershell
python tools/check_repo.py
python -m unittest discover -s tools -p test_git_checks.py
./Test-Contracts.ps1
```

安装包验收使用临时账户和独立资料库。先退出桌面应用并停止已有 AI 扩展，确保本机端口空闲。追加 `--live` 可验证本地模型，需要 Docker 和已准备的模型卷。

```powershell
python tools/check_goal_flow.py .local/installers/LifePilot-0.1.14-win-x64-Setup.exe
```

## 技术文档

v0.1 文档记录初始设计。早期图中标为预留的桌面宿主与 Java 之间的 HTTP 调用现已接通。现行实现可查阅[接口契约](contracts/v1/)和[数据库结构](db/)。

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
