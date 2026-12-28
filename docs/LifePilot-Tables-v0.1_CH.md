# LifePilot  /  表设计与业务关系
## 01　数据表概览与业务职责
MySQL V001 包含 18 张表、82 个字段和 14 条外键。第 1–5 节定义业务职责与关联关系，第 6–13 节列出字段、默认值和约束。结构基线为 db/V001__initial.sql。
### 核心业务数据映射
|业务对象|关联路径|数据语义|
|---|---|---|
|任务归属|goal → task|每项任务由唯一 ID 标识。目标关联可空。|
|计划版本|daily_plan → plan_item|历史版本保留原安排，当前版本反映改期结果。|
|执行时长|task → task_session|执行时长按已结束的会话汇总。无计时记录时，时长未知。|
|任务状态|task → outcome|task 保存当前状态，outcome 保留用户确认的成果及重开记录。|
|提醒反馈|intervention → feedback|明确拒绝与未回应分别记录。单次反馈不足以确定长期偏好。|
### 五张没有物理外键的表
|表名|记录粒度|独立存储依据|
|---|---|---|
|local_profile|当前库的本地用户配置，最多一行。|每账户独立库。subject_id 用于核对归属，登录认证由外部处理。|
|consent|一种能力的当前授权。|采集前即需判断。缺少记录时默认关闭。|
|excluded_app|一个排除的应用标识。|排除应在任何应用活动写入之前生效。|
|daily_activity|某天某应用的活跃毫秒数。|汇总可比原始明细保留更久，用户清除时需同步清理。|
|schema_migration|一个已应用的结构版本。|升级前查询，与业务记录无关。|
## 02　目标、任务与重复规则
![任务结构与前后置关系](figures/ER1_CH.png)
|表名|记录粒度与关键字段|存储依据与写入规则|
|---|---|---|
|goal|一个长期目标，主键 id。|归档目标可保留任务历史。没有目标的任务仍能执行。|
|task|一次具体任务。id 标识任务，request_key 标识创建请求。|改期沿用同一任务。子项通过 parent_id 继承目标。手动优先级覆盖建议值。|
|task_dependency|一条有向边，主键为 prior_id 与 next_id。|一个任务可有多个前置项。数据库拦截自依赖，应用检查间接环。未完成只提示。|
|recurrence_rule|一个周期模板，含时区、星期掩码和日期范围。|模板可生成多个独立实例。改本次任务不改未来模板。|
|skipped_day|一条规则下跳过的一个原定日期。|跳过时任务可能尚未生成。记录例外可防止重启后再次创建。|
### 父子关系与执行依赖
同级子任务共享 parent_id。执行顺序由 task_dependency 单独定义，prior_id 标识前置任务，next_id 标识后续任务。父子关系不隐含执行顺序。
## 03　安排、执行与成果
![计划版本与任务的多对多关系](figures/ER2_CH.png)
|表名|记录粒度与关键字段|存储依据与写入规则|
|---|---|---|
|daily_plan|某一天的一个版本。local_day 与 revision 联合唯一。|用户确认后才新增版本。current_day 唯一索引保证每天最多一个当前版。|
|plan_item|某一版中的一次安排。plan_id 与 position_no 联合唯一。|连接计划和任务。允许同一任务跨天、多次安排，也允许只排顺序。|
|task_session|某任务的一段执行时间，end_at 为空表示仍在执行。|暂停后再开始需新建会话。每项任务最多一个未结束会话。|
|outcome|一次用户决定，包含 decision、decided_at 和可选备注。|保留部分完成、完成、取消与重开。可以不计时直接确认成果。|
### 跨日改期与完成事务
用户确认跨日改期后，系统在同一事务中保留旧计划并写入两个日期的新版本及明细。新计划项沿用原任务 ID。关闭提醒不修改计划版本。
任务状态更新、会话关闭、成果追加与待发提醒撤回在同一事务内提交。会话与成果按任务分别聚合后再关联，避免多行匹配引起重复计数。
## 04　应用活动与提醒反馈
![感知、会话和提醒关联](figures/ER3_CH.png)
|表名|记录粒度与关键字段|存储依据与写入规则|
|---|---|---|
|task_app|一个任务与一个应用标识的组合。|表达预期使用的工具。关联应用不代表已获采集许可。|
|activity_event|一段获准记录的活动，按 event_key 和 local_day 去重。|会话归属可未知。跨午夜拆分，删除会话时 session_id 置空。|
|intervention|一次提醒，记录类别、状态、预定和展示时间。|可独立于任务，例如每日首次询问。排队、展示与过期分开记录。|
|feedback|一次明确回应，以 prompt_id 同时作为主键和外键。|同一次提醒最多有一条回应。未响应时不生成拒绝记录。|
### 采集前置条件与活动归属
采集前校验 local_profile、consent 和 excluded_app。暂停、未授权或命中排除清单时停止相应采集。应用与 task_app 配置不匹配时，仅凭该信号无法判定用户分心。
明细去除重叠及空闲时间后再汇总到 daily_activity。明细与汇总没有外键，清除数据必须覆盖两者。应用活跃时间不能直接当作任务执行时长或完成证据。
## 05　14 条外键速查
右表外键引用左表的 id。两端分别标注关联基数。1 表示恰好一个，0..1 表示零个或一个，0..* 表示零个或多个。
|左表|两端数量|右表与外键字段|
|---|---|---|
|recurrence_rule|1  —  0..*|skipped_day.rule_id|
|goal|0..1  —  0..*|task.goal_id|
|task|0..1  —  0..*|task.parent_id|
|recurrence_rule|0..1  —  0..*|task.rule_id|
|task|1  —  0..*|task_dependency.prior_id|
|task|1  —  0..*|task_dependency.next_id|
|daily_plan|1  —  0..*|plan_item.plan_id|
|task|1  —  0..*|plan_item.task_id|
|task|1  —  0..*|task_session.task_id|
|task|1  —  0..*|outcome.task_id|
|task|0..1  —  0..*|intervention.task_id|
|intervention|1  —  0..1|feedback.prompt_id|
|task|1  —  0..*|task_app.task_id|
|task_session|0..1  —  0..*|activity_event.session_id|
### 关联基数与自引用
每条 skipped_day 记录必须关联一条重复规则，每条规则可有零条或多条例外。task.parent_id 引用父任务的 id，顶层任务的 parent_id 为空。
### 数据库约束与应用职责
外键检查引用是否存在。子任务深度、间接依赖环、跳过与生成互斥、用户授权及隐私清除均需应用层另行保证。本文说明 V001 结构与预期行为，未新增业务表。

## 06　字段设计 · 账户与授权

每个库最多一条配置，id 固定为 1。缺失授权按未授权处理。

NN 必填，NULL 可空，AI 自增，G 为存储生成列，PK 主键，FK 外键，U 单列唯一。— 表示无显式默认值。DATETIME(3) 按 UTC 存储，DATE 表示本地日期。

### local_profile

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|TINYINT PK|NN / —|单行配置|
|subject_id|VARBINARY(128) U|NN / —|身份标识|
|zone_name|VARCHAR(64)|NN / —|时区|
|preferences|JSON|NN / —|偏好与宠物|
|sensing_paused|BOOLEAN|NN / TRUE|暂停感知|
|last_prompt_day|DATE|NULL / —|上次主动询问日|

取值与计算　CHECK (id = 1)   ·   CHECK (sensing_paused IN (0,1))

### consent

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|scope|ENUM PK|NN / —|授权范围|
|enabled|BOOLEAN|NN / FALSE|允许标志|
|changed_at|DATETIME(3)|NN / —|变更时间|

取值与计算　scope ∈ {foreground, active, idle, cloud_ai}   ·   CHECK (enabled IN (0,1))

### excluded_app

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|app_key|VARBINARY(255) PK|NN / —|应用标识|

## 07　字段设计 · 目标与重复规则

星期掩码从周一到周日依次取 1、2、4、8、16、32、64，每天为 127。

### goal

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|BIGINT PK|NN / AI|目标编号|
|title|VARCHAR(255)|NN / —|标题|
|archived_at|DATETIME(3)|NULL / —|归档时间|

### recurrence_rule

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|BIGINT PK|NN / AI|规则编号|
|zone_name|VARCHAR(64)|NN / —|规则时区|
|starts_on|DATE|NN / —|生效日|
|ends_on|DATE|NULL / —|末日|
|weekdays|TINYINT UNSIGNED|NN / —|星期位掩码|
|template|JSON|NN / —|生成模板|

取值与计算　CHECK (weekdays BETWEEN 1 AND 127)

键与约束　CHECK (ends_on IS NULL OR ends_on >= starts_on)

### skipped_day

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|rule_id|BIGINT FK|NN / —|规则编号|
|original_day|DATE|NN / —|原定日期|

键与约束　PRIMARY KEY (rule_id, original_day)   ·   (rule_id) → recurrence_rule(id)

## 08　字段设计 · 任务

优先级 1、2、3 分别为低、中、高。manual 为空时采用 suggested。子任务从父任务继承目标。

### task

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|BIGINT PK|NN / AI|任务编号|
|request_key|BINARY(16) U|NN / —|创建请求去重键|
|title|VARCHAR(255)|NN / —|标题|
|goal_id|BIGINT FK|NULL / —|所属目标|
|parent_id|BIGINT FK|NULL / —|父任务|
|rule_id|BIGINT FK|NULL / —|来源规则|
|original_day|DATE|NULL / —|原定日期|
|state|ENUM|NN / 'pending'|任务状态|
|due_at|DATETIME(3)|NULL / —|截止时刻|
|fixed_start|DATETIME(3)|NULL / —|固定开始|
|fixed_end|DATETIME(3)|NULL / —|固定结束|
|suggested|TINYINT|NN / 2|建议优先级|
|reason|VARCHAR(255)|NULL / —|建议理由|
|manual|TINYINT|NULL / —|手动优先级|
|created_at|DATETIME(3)|NN / CURRENT_TIMESTAMP(3)|创建时间|

取值与计算　state ∈ {pending, active, paused, partial, completed, cancelled}   ·   CHECK (suggested BETWEEN 1 AND 3)   ·   CHECK (manual BETWEEN 1 AND 3)

键与约束　UNIQUE (rule_id, original_day)   ·   INDEX ix_due (state, due_at)   ·   CHECK ((rule_id IS NULL) = (original_day IS NULL))   ·   CHECK (parent_id IS NULL OR (rule_id IS NULL AND goal_id IS NULL))   ·   CHECK (fixed_end IS NULL OR (fixed_start IS NOT NULL AND fixed_end > fixed_start))   ·   (goal_id) → goal(id)   ·   (parent_id) → task(id)   ·   (rule_id) → recurrence_rule(id)

## 09　字段设计 · 依赖与计划版本

current_day 仅在当前版本存储日期。唯一索引允许多个历史版本，限制每天最多一个当前版本。

### task_dependency

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|prior_id|BIGINT FK|NN / —|前置任务|
|next_id|BIGINT FK|NN / —|后续任务|

键与约束　PRIMARY KEY (prior_id, next_id)   ·   CHECK (prior_id <> next_id)   ·   (prior_id) → task(id)   ·   (next_id) → task(id)

### daily_plan

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|BIGINT PK|NN / AI|计划编号|
|local_day|DATE|NN / —|当地日期|
|revision|INT UNSIGNED|NN / —|版本|
|is_current|BOOLEAN|NN / —|当前标志|
|current_day|DATE|NULL / G|当前版唯一日期|

取值与计算　CHECK (is_current IN (0,1))   ·   current_day = (IF(is_current,local_day,NULL))

键与约束　UNIQUE (local_day, revision)   ·   UNIQUE (current_day)

## 10　字段设计 · 计划项与执行会话

计划时间与实际时间分开存储。running_id 只在会话未结束时取任务 ID。

### plan_item

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|BIGINT PK|NN / AI|计划项编号|
|plan_id|BIGINT FK|NN / —|所属版本|
|task_id|BIGINT FK|NN / —|任务|
|position_no|INT UNSIGNED|NN / —|顺序|
|start_at|DATETIME(3)|NULL / —|开始|
|end_at|DATETIME(3)|NULL / —|结束|
|estimated|BOOLEAN|NN / FALSE|估算标志|

取值与计算　CHECK (estimated IN (0,1))

键与约束　UNIQUE (plan_id, position_no)   ·   CHECK (end_at IS NULL OR (start_at IS NOT NULL AND end_at > start_at))   ·   (plan_id) → daily_plan(id)   ·   (task_id) → task(id)

### task_session

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|BIGINT PK|NN / AI|会话编号|
|task_id|BIGINT FK|NN / —|任务|
|start_at|DATETIME(3)|NN / —|开始|
|end_at|DATETIME(3)|NULL / —|结束|
|running_id|BIGINT|NULL / G|活跃会话唯一键|

取值与计算　running_id = (IF(end_at IS NULL,task_id,NULL))

键与约束　UNIQUE (running_id)   ·   INDEX ix_session (task_id, start_at)   ·   CHECK (end_at IS NULL OR end_at >= start_at)   ·   (task_id) → task(id)

## 11　字段设计 · 成果与提醒

成果仅由用户确认。提醒可独立于任务存在，shown_at 为空表示尚无展示时间。

### outcome

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|BIGINT PK|NN / AI|成果编号|
|task_id|BIGINT FK|NN / —|任务|
|decision|ENUM|NN / —|用户决定|
|note|TEXT|NULL / —|备注|
|decided_at|DATETIME(3)|NN / —|决定时间|

取值与计算　decision ∈ {partial, completed, cancelled, reopened}

键与约束　INDEX ix_history (task_id, decided_at)   ·   (task_id) → task(id)

### intervention

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|id|BIGINT PK|NN / AI|提醒编号|
|task_id|BIGINT FK|NULL / —|可选任务|
|kind|VARCHAR(32)|NN / —|类别|
|status|ENUM|NN / —|发送状态|
|due_at|DATETIME(3)|NN / —|预定时间|
|shown_at|DATETIME(3)|NULL / —|展示时间|

取值与计算　status ∈ {queued, shown, suppressed, expired, withdrawn}

键与约束　INDEX ix_dispatch (status, due_at)   ·   (task_id) → task(id)

## 12　字段设计 · 反馈与应用关联

未回应不产生反馈记录。任务与应用的关联不授予采集权限。

### feedback

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|prompt_id|BIGINT PK FK|NN / —|提醒编号|
|response|ENUM|NN / —|用户反馈|
|replied_at|DATETIME(3)|NN / —|回应时间|

取值与计算　response ∈ {accept, edit, reject, dismiss, later, correct, smaller}

键与约束　(prompt_id) → intervention(id)

### task_app

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|task_id|BIGINT FK|NN / —|任务|
|app_key|VARBINARY(255)|NN / —|应用标识|

键与约束　PRIMARY KEY (task_id, app_key)   ·   (task_id) → task(id)

## 13　字段设计 · 活动记录与迁移

活动按当地午夜拆分。汇总按天和应用保存，明细过期不影响汇总。

### activity_event

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|event_key|BINARY(16)|NN / —|活动键|
|local_day|DATE|NN / —|当地日期|
|session_id|BIGINT FK|NULL / —|可选会话|
|app_key|VARBINARY(255)|NN / —|应用标识|
|start_at|DATETIME(3)|NN / —|开始|
|end_at|DATETIME(3)|NN / —|结束|

键与约束　PRIMARY KEY (event_key, local_day)   ·   INDEX ix_retention (local_day, app_key)   ·   CHECK (end_at > start_at)   ·   (session_id) → task_session(id) ON DELETE SET NULL

### daily_activity

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|local_day|DATE|NN / —|当地日期|
|app_key|VARBINARY(255)|NN / —|应用标识|
|active_ms|INT UNSIGNED|NN / —|活跃毫秒数|

键与约束　PRIMARY KEY (local_day, app_key)

### schema_migration

|字段|类型 / 键|空值 / 默认值|业务含义|
|---|---|---|---|
|version_no|INT PK|NN / —|迁移版本|
|applied_at|DATETIME(3)|NN / CURRENT_TIMESTAMP(3)|应用时间|
