# LifePilot  /  Java 后端工程规范  v0.1

## 01　技术基线与适用范围

0.1.9 安装版区分两种预览。DraftPreview 任务草稿保留 60 秒。AiPlanSession 在当前会话保留一份计划预览，生成后 10 分钟失效。TimeNormalizer 核对原文，ScheduleEngine 计算时段。AiPlanUseCase 在确认时复核计划版本，在同一事务写入任务与日程。推理期间不持有数据库锁。

|范围|技术选择|约束及理由|
|---|---|---|
|运行环境|Java 21、Spring Boot 4.1.4、Maven、Docker Compose。|保留一个 Maven 模块及一个 Java 进程。基础版本升级与业务提交分开。|
|接口|Spring MVC、 Validation、Security。|本机同步 HTTP。首个业务接口开放前完成身份校验、输入验证和异常映射。|
|持久化|MyBatis Starter 4.0.1、XML、现有 HikariCP 和 MySQL 8.4。|显式管理 V001 的生成列、联合键与锁。单一数据源，不并用 JPA 或 MyBatis-Plus。|
|契约|springdoc 3.2.1，OpenAPI 3.1。|仅开发与测试环境启用。提交可审查的契约快照，前端类型从契约生成。|
|迁移|独立 Flyway 执行器及 MySQL 支持模块。|数据库结构版本独立于应用版本。运行时账号无 DDL 权限。|
|测试|Boot Test、JUnit Jupiter、MockMvc、Testcontainers、ArchUnit。|真实 MySQL 8.4 验证约束及事务。禁止测试连接个人开发库。|

### 版本管理

依赖优先由 Boot BOM 管理。MyBatis Starter 4.0.1、springdoc 3.2.1、Flyway 12.4.0 已锁定。升级须验证 Java 21、JSON 序列化和容器启动。

参考规范    [MyBatis Starter](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/) · [springdoc](https://springdoc.org/)

## 02　包结构与依赖方向

![图 1　Java 编译依赖与运行时边界](figures/JavaLayers_CH.png)

|包名|职责|允许的依赖与命名|
|---|---|---|
|api|HTTP 入参、响应、校验、异常映射。|依赖 application。使用 Controller、Request、Response 后缀。|
|application|用例编排、授权检查、事务边界。|依赖 domain、ports。使用 UseCase、Command、Query、Result。|
|domain|业务术语、值对象与不变量。|仅 JDK 和领域内类型。禁止 Spring、SQL、HTTP 依赖。|
|ports|定义出站契约，返回领域对象或专用投影。|依赖 domain。接口以 Repository 或 Gateway 结尾。|
|adapters|mysql 负责 SQL，ai 负责内部 HTTP。|实现 ports。Row、Mapper 和外部 DTO 限于适配器。|

### 源码约定

根包 app.lifepilot。各层按相同业务名建子包，跨域协作通过公开用例。装配入口负责绑定实现。构造器注入，DTO 优先使用 record。显式映射，禁止通用 CRUD 基类、循环依赖及跨层复用数据库行对象。

## 03　HTTP 契约与异常处理

业务路径统一为 /api/v1/{resources}，资源采用小写复数及短横线。健康检查保留 /actuator/health。JSON 使用 camelCase。接口模型与数据库记录分离，响应仅输出声明字段。

### 成功响应

单项返回资源 DTO。创建返回 201 和 Location，查询或更新返回 200，无响应体返回 204。集合使用 items、nextCursor、hasMore。默认 20 条，上限 100 条。稳定排序追加唯一键。禁止返回 200 再用内部状态表示失败。

BIGINT 标识以十进制字符串传输，二进制 UUID 使用标准文本格式。时间点用 UTC ISO 8601 毫秒精度，日期使用 YYYY-MM-DD。PATCH 区分字段缺失和显式 null。

### 失败响应

统一采用 RFC 9457 ProblemDetail 和 application/problem+json。字段为 type、title、status、detail、instance、code、traceId。校验错误增加 violations 数组，每项仅含 field 和 code。

|HTTP|稳定错误码|触发条件|
|---|---|---|
|400 / 422|MALFORMED / INVALID_INPUT|请求无法解析 / 字段约束失败。|
|401 / 403|UNAUTHENTICATED / FORBIDDEN|凭据缺失或失效 / 未授权。|
|404 / 409|NOT_FOUND / CONFLICT|资源不可见 / 版本或幂等冲突。|
|500 / 503|INTERNAL / UNAVAILABLE|未分类异常 / 依赖暂不可用。|

MVC 由 RestControllerAdvice 统一映射。安全过滤链的 401 与 403 复用同一错误格式。客户端按 code 分支处理，禁止依赖 detail 文本。

参考规范    [Spring MVC / RFC 9457](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)

## 04　数据访问、并发与迁移

### MyBatis 映射

Mapper 接口位于 adapters.mysql.{模块}，XML 位于 resources/mapper/{模块}/，namespace 对应接口全名。查询显式列名和 resultMap。参数使用 #{} 绑定，排序列与方向由服务端白名单映射。禁止拼接外部输入、SELECT * 和循环逐行查询。

生成列 current_day、running_id 只读。枚举使用稳定数据库值，禁止按 Java 序号保存。BINARY(16) 统一 UUID 字节序。连接使用 UTC。多表查询、锁和关键索引需附 MySQL 执行计划。

### 事务与重试

写事务位于 application 的公开用例入口，显式指定异常回滚策略，避免代理自调用。先锁账户或规则，再按主键升序锁目标行。条件更新核对影响行数。禁止事务内调用模型、外部 HTTP 或等待用户输入。

创建请求沿用稳定请求键。重复键且原始载荷一致时复用结果，冲突返回 409。V001 只有 request_key，未保存原请求摘要。启用严格重放前须评审摘要存储与保留期。结果不明的写入禁止盲目重试。

### V001 接管路径

|初始状态|部署动作|验收与保护|
|---|---|---|
|空库|Flyway 直接执行 db/V001__initial.sql 和后续版本。|不执行 baseline，不改已发布脚本。|
|已有 V001|先备份，与干净 V001 库比对表、字段、键、生成表达式和版本，再显式 baseline 1。|仅执行更高版本。差异或残缺立即停止。|

参考规范    [Flyway baseline](https://documentation.red-gate.com/flyway/reference/commands/baseline)

## 05　运行边界与可观测性

### 迁移所有权

Initialize-Database.ps1 对空库执行迁移，对 V001 先比对结构并创建 Windows 当前用户加密备份，再显式接管。schema_migration 留作历史，后续只认 flyway_schema_history。禁止自动基线和 clean。DDL 失败须检查现场并从快照恢复。

### 访问控制与日志

|边界|规则|验证条件|
|---|---|---|
|桌面 → Java|本机 127.0.0.1:18080。Windows DPAPI 保护令牌，Java 挂载校验摘要。Rust 接入待实施。|令牌不进入 WebView、URL 或日志。仅健康摘要可匿名。每次调用另校验账户权限。|
|Java → MySQL|admin 保留用于开发。lp_migrator 执行迁移，lp_runtime 仅获指定表的 DML 权限。|运行账号无 DDL。启动不自动初始化。保留现有连接池上限 3，按实测调整。|
|Java → AI|仅内部 ai:8000。启用真实请求前增加服务身份校验。传输授权字段，限制输入与响应大小。|默认关闭。建议连接 2 秒、响应 30 秒。故障仅影响 AI 能力。Python 无主库凭据。|

### 诊断标准

SLF4J 输出结构化日志。允许时间、级别、traceId、路由模板、状态、耗时与错误码。禁止记录原始请求、SQL 参数、活动明细、任务文本、模型提示词或凭据。异常只在边界记录一次。

参考规范    [OWASP Logging](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html) · [OWASP REST](https://cheatsheetseries.owasp.org/cheatsheets/REST_Security_Cheat_Sheet.html)

## 06　测试策略与交付门槛

### 测试分层

|层级|工具与命名|通过条件|
|---|---|---|
|领域与用例|JUnit Jupiter，*Test。注入 Clock、时区和外部端口。|覆盖正常、边界、失败及重试路径。测试不依赖系统时间、网络和真实账号。|
|架构|ArchUnit，ArchitectureTest。|层间无循环，domain 不依赖 Spring，api 不引用 Mapper 或 Row。|
|接口|MockMvc 与 OpenAPI 快照。|核对 HTTP 状态、错误格式、鉴权、非法输入、大整数及日期序列化。|
|数据访问|Failsafe 执行 *IT，Testcontainers 使用 MySQL 8.4。|验证空库与旧库升级等价、并发冲突、约束拒写及整笔回滚。|
|系统边界|Compose 默认与 ai 两种配置。|AI 关闭时 Java 健康。数据库不可用时就绪检查失败，存活检查不依赖外部服务。日志无敏感样本。|

### 合并条件

统一 UTF-8、LF、四空格缩进，使用 Spotless 固定格式。CI 配置为 在可访问 Docker 的隔离执行器中运行 mvn -B -ntp verify，包含格式检查、单元测试、架构约束与集成测试。运行容器不挂载 Docker 套接字。镜像打包成功不能替代测试结果。

### 实施顺序与例外管理

Test-Backend.ps1 在临时 Maven 容器中执行 verify。Start-Backend.ps1 -Dev 开启受保护的接口契约，Export-OpenApi.ps1 导出 backend/openapi.json。例外须记录影响、理由及撤销条件。

参考规范    [Spring Boot Test](https://docs.spring.io/spring-boot/reference/testing/spring-boot-applications.html)

## 07　账户与本地工作空间

R01、R02 · A01、A02 部分覆盖。WorkspaceUseCase 对当前数据源执行归属校验。VerifiedAccount 表示上游已完成的身份验证。桌面令牌、请求中的账户名或资料库路径均不能代替验证结果。

![图 2　已验证账户打开单个资料库的判定顺序。](figures/Workspace_CH.png)

### 首次绑定与离线重开

仅在线验证通过的账户可绑定已迁移的空库。subject_id 按 UTF-8 字节精确比较，最长 128 字节。首次写入时保存命名时区，主动级别为 L1，感知暂停，授权表保持为空。重新打开沿用首次设置。

READ COMMITTED 事务内按主键锁定配置行。并发初始化由单行主键仲裁，冲突后重新核对归属。身份不符、离线首次绑定或缺少归属但存在业务记录时拒绝访问并回滚。

### 每日主动询问

打开资料库不消耗询问机会。仅在准备展示时调用 claimDailyPrompt。按已保存时区计算本地日期，仅 L1 且日期晚于上次记录时允许领取，首次记录为空也可领取。并发、同日重连和时钟回拨不会重复发放。领取后未展示也不自动补发。

### 验证与边界

WorkspaceIT 使用临时 MySQL 8.4。TaskUseCase.confirm 在同一事务创建最多 8 项待办，拆解模式通过 parent_id 关联步骤。重试验证条目和归属，冲突时整批回滚。
