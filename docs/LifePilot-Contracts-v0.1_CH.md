# LifePilot  /  跨服务通信与接口契约  v0.1

## 0.1.9　已交付功能

### 已启用的通道

主窗口使用 14 个 IPC 命令。draft 固定调用安装版 POST /api/v1/drafts。请求须通过设备和会话校验。开发端口 18080，安装版端口 18081。TaskResponse.parentId 必须返回，取值为十进制字符串或 null。普通创建与编辑不接受该字段。

### 安装版专用接口

POST /api/v1/activity 管理记录、排除和日汇总。POST /api/v1/focus 接受 get、link、unlink、watch、off、poll、correct 和 dismiss。两者均校验设备身份与登录会话。

### 写入边界

plan_preview 调用 POST /api/v1/plan-previews。generate 或 manual 发起预览，poll 读取结果。replan 使旧令牌失效，cancel 丢弃草稿。confirm 仅接受当前会话的编号与令牌。Java 调用 /internal/v1/interpret 解析原文，模型无写入权限。

以下章节及配图保留 v0.1 设计基线。运行状态以本页和当前接口契约为准。

## 01　通信范围与生效状态

本文档定义轻量 B3 的 v1 通信规则。文档版本 v0.1 表示工程基线，接口主版本 v1 表示兼容范围。当前没有贯通四端的业务请求。共享样例只进入测试，桌面启动不依赖后端。

![图 1　虚线表示预留的请求方向。框下文字表示当前状态。](figures/ContractFlow_CH.png)

图 1　虚线表示预留的请求方向。框下文字表示当前状态。

|边界|当前可用|接入条件|
|---|---|---|
|React → Rust|本地主窗口已启用。应用命令清单为空，调用被拒绝。|按窗口登记固定命令，校验来源和参数，启用对应的最小权限。|
|Rust → Java|Java 监听 127.0.0.1:18080。Rust 尚无 HTTP 客户端。|宿主管理凭据，按固定路径访问 /api/v1/，禁止任意 URL 转发。|
|Java → Python|可选服务只开放 GET /health，地址为 http://ai:8000。|预留 /internal/v1/。真实推理需独立服务身份、授权字段清单和大小限制。|
|Java → MySQL|Java 负责事务与持久化。应用仅使用受限运行账户。|桌面和模型服务不得持有数据库凭据。数据库字段不直接成为传输模型。|

### 契约依据

backend/openapi.json 描述 Java HTTP 接口。contracts/v1/transport.json 记录各端约束，proposed 节仅为待实施参数。ipc.schema.json 定义预留消息，examples.json 提供合成样例。

## 02　桌面 IPC 与数据格式

当前 Tauri 拒绝未注册的应用命令，仅返回字符串 HOST_COMMAND_UNAVAILABLE。以下结构用于未来获准的 v1 命令。消息格式通过校验不代表调用获得授权。

|结构|必填内容|约束|
|---|---|---|
|请求|version、requestId、args。|version 固定为整数 1。requestId 使用 UUID。命令名由绑定决定，args 按命令单独校验。|
|成功|version、requestId、ok 为 true、data。|沿用该次请求标识。data 为对象，只包含界面需要的字段。|
|失败|version、requestId、ok 为 false、error。|error 只含 code 与可选的 traceId。不得转发异常原文或完整 HTTP 响应。|
|标识符|数据库 BIGINT 主键使用十进制字符串。二进制 UUID 使用标准文本。|最大有符号 64 位值以字符串传输。禁止先转成 JavaScript Number。|
|时间与日期|时间点用 UTC，固定毫秒精度和 Z 后缀。日期用 YYYY-MM-DD。|本地日程另传 IANA 时区名。日期不得隐式换算为本地午夜。|
|部分更新|字段未提供表示保持原值，null 只用于明确支持清空的字段。|拒绝未知写入字段。对象字段使用 camelCase，枚举值不依赖语言序号。|

### 标识的作用域

requestId 区分一次桌面调用，traceId 由 Java 为一次 HTTP 请求生成。Idempotency-Key 预留给一次逻辑写入。三者不得互相替代。

## 03　身份、错误与隐私

Java 公开健康摘要、存活和就绪检查。开发和测试环境中的 /v3/api-docs 需要桌面凭据。默认环境关闭契约导出。传输层凭据只能识别本机调用方，业务接口仍须校验账户、资料库归属和操作授权。

|位置|协议或状态|调用方处理|
|---|---|---|
|桌面凭据|Rust 接入后使用受 Windows DPAPI 保护的令牌。Java 校验 Bearer。|仅发往固定回环地址，禁止跟随重定向。令牌不得进入 WebView、URL 或日志。|
|服务身份|预留独立的 Java → AI 服务凭据。当前健康检查不需要该凭据。|禁止复用桌面令牌。服务身份与用户同意均核验通过后才能发送最小输入。|
|400 / 422|MALFORMED / INVALID_INPUT|区分请求无法解析和字段校验失败。只使用已声明的字段与校验码。|
|401 / 403|UNAUTHENTICATED / FORBIDDEN|分别提示凭据失效或权限不足。停止自动重试。|
|404 / 409|NOT_FOUND / CONFLICT|资源不可用或版本冲突时重新核对状态，保留原始输入。|
|500 / 503|INTERNAL / UNAVAILABLE|只提示安全摘要。AI 故障时保留手动路径，不推断写操作失败。|

### 错误信息筛选

Java 使用 application/problem+json。响应头 X-Trace-Id 与正文 traceId 必须一致，instance 为同一 UUID 的 URN。Rust 仅向界面提供允许的错误码与追踪标识。FastAPI 的 HTTP 错误和内部模型失败分别定义，禁止自动透传。

## 04　超时、取消与写入恢复

以下数值是涉及模型调用的建议上限，记录在 transport.json 的 proposed 节。当前仅验证层级关系。宿主 HTTP 客户端与 Java 推理调用尚未实现，配置不会改变现有运行时行为。

![图 2　条形表示各层的建议上限，预算逐层嵌套，不能相加。](figures/ContractBudgets_CH.png)

图 2　条形表示各层的建议上限，预算逐层嵌套，不能相加。

|阶段|建议预算|超时或取消后的处理|
|---|---|---|
|桌面|界面等待 40 秒，宿主请求 35 秒。|结束当前等待，保留草稿。丢弃已取消或过期请求的回包。|
|Java → AI|连接 2 秒，响应 30 秒。|不得超出上游剩余时间。默认自动重试次数为零。|
|模型适配器|单次调用上限 25 秒。|协作式取消。超时、不可用或输出无效时不得切换到未授权的远端服务。|
|写入恢复|预留 UUID 格式的 Idempotency-Key。|结果未知时先核对状态，再决定是否重发。不得生成新键盲目重试。|

### 幂等约束

同键同载荷应复用结果，不同载荷返回 409。当前 V001 只保存 request_key。严格重放需要另行确定请求摘要、作用域和保留期，本阶段未变更表结构。

## 05　兼容性与验收

v1 内保持字段含义、类型、可空性和稳定错误码。新增可选字段需验证旧客户端。删除字段、收紧必填项或改变既有含义时采用新主版本。IPC 外层禁止额外字段，扩展前须同步升级生产方与消费方。

|检查入口|校验对象|失败条件|
|---|---|---|
|Java|MockMvc 比对运行时 OpenAPI 与已提交快照。校验错误码、追踪标识和大整数。|路径、安全要求、错误结构或示例不一致。服务器地址另由前端测试核对。|
|TypeScript|从 backend/openapi.json 生成类型。验证 IPC 样例、错误信息筛选和预算次序。|类型过期、消息含额外细节或样例不符合结构。|
|Rust|模拟调用验证拒绝码。通过共享样例验证最小错误响应。|非预期应用命令获准，或示例出现多余信息。|
|Python|只读挂载 contracts/v1 到验证容器。比对健康响应、HTTP 错误与模型失败枚举。|接口或错误集合发生未评审变更。运行镜像无需契约文件。|

### 更新与验证

Java 契约变更时，在开发环境通过 ./Export-OpenApi.ps1 更新快照，随后在 desktop 执行 npm run contracts:generate。生成文件与快照一同提交，禁止手工修改生成文件。

根目录 ./Test-Contracts.ps1 串行执行四端检查。Java 集成测试使用 Docker 套接字，只在可信工作区运行。四端验证通过仅表示契约一致，正式业务调用仍需端到端验收。
