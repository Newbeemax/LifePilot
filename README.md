# LifePilot

LifePilot is a local-first Windows desktop app for managing tasks and planning each day. The development preview supports local sign-in, task progress and outcomes, daily scheduling, cross-day moves and a Chinese or English interface.

LifePilot 是一款本地优先的 Windows 桌面执行助手。开发预览版支持本机登录、任务执行与成果记录、每日排程、跨日改期和中英文切换。

## Windows installer prototype / Windows 安装原型

The Windows x64 installer (0.1.2) bundles Java 21 and MySQL 8.4. Users do not need to install Java, MySQL or Docker. Setup needs internet access if WebView2 is missing. On first launch, create a local account. LifePilot manages a private database for the current Windows user. The Docker instructions below are for development.

Windows x64 安装原型（0.1.2）内置 Java 21 和 MySQL 8.4，用户无需自行安装 Java、MySQL 或 Docker。若缺少 WebView2，安装时需要联网。首次启动时创建本地账户，应用为当前 Windows 用户管理独立数据库。下方 Docker 配置仅用于开发。

Build with `./Build-Installer.ps1` on a Windows x64 build machine. Rerun setup to recover an interrupted installation. Rollback covers program files only. The prototype supports one local account and validates existing schemas. Automatic schema upgrades remain pending.

在 Windows x64 构建机上运行 `./Build-Installer.ps1` 打包。安装中断后可重新运行安装程序恢复，回退范围仅限程序文件。原型支持单个本地账户，对已有数据库只校验结构，尚未实现自动升级表结构。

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
| [ai-service](ai-service/) | Optional FastAPI service with an internal health endpoint | 可选的内部 AI 服务 |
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

Start the backend before signing in through the desktop app. On first setup, choose a local password for the admin account in PowerShell. The browser preview cannot sign in. It does not collect application activity. The optional service does not expose a model inference endpoint. The database launcher creates credentials under `.local/` on first use. Keep that directory private and preserve the credentials for the existing data volume.

开发版登录前需先启动后端，首次配置在 PowerShell 中设置本机密码。浏览器预览无法登录，当前不采集应用活动。可选服务尚未开放模型推理接口。首次启动数据库时，脚本会在 `.local/` 下生成凭据。请妥善保存与当前数据卷配套的凭据，避免将该目录对外共享。

## Verification / 验证

Use Git and Python 3.11 or later for repository checks. The full suite requires the toolchains above and Docker access. Run it only in a trusted checkout.

仓库检查依赖 Git 和 Python 3.11 及以上版本。完整验证依赖上述工具链及 Docker，仅在可信工作区运行。

```powershell
python tools/check_repo.py
python -m unittest discover -s tools -p test_git_checks.py
./Test-Contracts.ps1
```
