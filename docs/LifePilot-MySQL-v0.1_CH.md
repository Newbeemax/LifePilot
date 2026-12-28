# LifePilot  /  MySQL 数据库设计  v0.1
## 01　全库关系图
当前结构包含 18 张表和 14 条外键。左表为被引用表，右表持有外键。两端的数字分别表示对端单条记录可关联的本端记录数。
![全库外键与独立表](figures/ER0_CH.png)
每项任务最多关联一个目标，每个目标可关联零个或多个任务。图中同名节点代表同一张表。
## 02　目标、任务与重复规则
![任务结构与依赖方向](figures/ER1_CH.png)
### 新建与调整任务  ·  D01–D04
每个创建请求携带稳定的 request_key。重试使用同一键，遇到冲突先比对原请求。子任务从父任务读取目标。保存前锁定本账户 local_profile 行，检查父任务为顶层、没有自引用且移动后不会产生第三层。
prior_id 是前置任务，next_id 是后续任务。添加 A → B 前，在同一锁下递归检查 B 能否到达 A。能到达则拒绝。开始任务时允许确认后跳过未完成的前置项。
优先级取 COALESCE(manual, suggested)，1 至 3 依次为低、中、高。清空 manual 即恢复建议。ix_due 按状态和截止时间筛选。
### 重复规则与实例去重
周一至周日的位值为 1、2、4、8、16、32、64。周五取 16，每天取 127。模板保存标题、子项及模板内依赖。按规则时区计算原定日期，改期不改原键。
生成和跳过都先锁定规则行。先查例外，再按规则与原定日期去重。已生成后跳过时保留例外，撤回未开始的安排和提醒。已开始的任务需由用户处理。
## 03　计划版本与执行事务
![计划、会话和用户成果](figures/ER2_CH.png)
### 跨日改期与版本一致性
草稿在内存中预览。拒绝时不写库。确认后锁定账户行，检查两天的基准版本，若已变化则重新预览。将旧版 is_current 置零，插入两天的新版本和计划项，一次提交。保留历史，沿用任务 ID。
current_day 只在当前版取日期，唯一索引保证每天最多一个当前版。无可靠时段时只写顺序。固定事件保留原时段，冲突交给用户处理。
### 完成、暂停与重开  ·  R06
开始前锁定任务。running_id 约束每个任务最多一个未结束会话。暂停或部分完成关闭会话，恢复时新增。计时结束不写成果，未计时也允许确认。
确认完成或取消时，同一事务更新状态、结束会话、追加成果、撤回待发提醒。失败则回滚并保留草稿。重开追加 reopened 并恢复待办。ix_history 与 ix_session 支持按任务查时间线。
## 04　隐私、提醒与活动
![可选会话关联与提醒反馈](figures/ER3_CH.png)
### 先判断授权，再记录  ·  R07–R09
缺少授权、设置不可读或处于暂停时停止相应采集。排除清单先于日志、落库及汇总。仅保存已授权应用的规范标识和时间区间，不保存窗口标题、按键或截图。
按当地午夜拆分活动，使用同一事件键与不同日期去重。统一存 UTC 毫秒精度时间。先去空闲、合并重叠，再按天和应用重算替换汇总。明细默认 14 天，汇总 90 天。清除时同步删两类记录，过期事件不回填。
### 提醒与反馈
ix_dispatch 查询到期待发项。发送前复核任务状态、免打扰、授权和冷却。未回应只标记过期。明确拒绝才计入降级。反馈主键保证一次提醒最多一条回应。
## 05　部署、迁移与验证
### 开发边界
本机 Docker 运行 MySQL 8.4，端口 127.0.0.1:13306。lifepilot 是首个账户的开发库。admin 仅用于本地开发。Java 使用 lp_runtime，迁移使用 lp_migrator。多账户按库隔离，切换前关闭连接并清缓存。
本地服务断开时暂停采集和写入，显示未保存，重连后重新核验账户。断网可用的前提是已通过离线验证且本地数据库可用。
### 版本与恢复
Initialize-Database.ps1 管理 Flyway 接管及升级。V001 保留 18 张表，另有 flyway_schema_history 记录迁移。连接使用 UTC。DDL 可能隐式提交，失败时保留原库并隔离恢复。
迁移前生成一致的逻辑快照，按白名单导出并加密，排除口令、令牌和设备授权。新库校验版本、归属、行数与外键，重新授权后启用。保留旧库直至确认成功。
### 临时库验证范围
在仓库根目录运行 python db/check_schema.py。MySQL 8.4.13 已验证 18 张表、8 项拒写检查及完成事务的回滚与提交。脚本仅清理自己创建的临时库。
仍需应用集成验证的规则包括层级深度、依赖环、授权过滤、日汇总、并发冲突、备份恢复和断电恢复。后附字段字典，完整枚举和索引见 SQL。
## 06   字段字典   /   1
PK 主键，FK 外键，NN 必填，? 可空，G 自动计算，U 单列唯一。联合键与检查条件见 V001。
|表 / 字段|类型与约束|含义|
|---|---|---|
|local_profile|—|账户配置|
|id|TINYINT PK|单行配置|
|subject_id|VARBINARY(128) NN U|身份标识|
|zone_name|VARCHAR(64) NN|时区|
|preferences|JSON NN|偏好与宠物|
|sensing_paused|BOOLEAN NN|暂停感知|
|last_prompt_day|DATE ?|上次主动询问日|
|consent|—|授权|
|scope|ENUM PK|授权范围|
|enabled|BOOLEAN NN|允许标志|
|changed_at|DATETIME(3) NN|变更时间|
|excluded_app|—|排除应用|
|app_key|VARBINARY(255) PK|应用标识|
|goal|—|目标|
|id|BIGINT PK|目标编号|
|title|VARCHAR(255) NN|标题|
|archived_at|DATETIME(3) ?|归档时间|
## 07   字段字典   /   2
PK 主键，FK 外键，NN 必填，? 可空，G 自动计算，U 单列唯一。联合键与检查条件见 V001。
|表 / 字段|类型与约束|含义|
|---|---|---|
|recurrence_rule|—|重复规则|
|id|BIGINT PK|规则编号|
|zone_name|VARCHAR(64) NN|规则时区|
|starts_on|DATE NN|生效日|
|ends_on|DATE ?|末日|
|weekdays|TINYINT unsigned NN|星期位掩码|
|template|JSON NN|生成模板|
|skipped_day|—|跳过日期|
|rule_id|BIGINT PK FK|规则编号|
|original_day|DATE PK|原定日期|
## 08   字段字典   /   3
PK 主键，FK 外键，NN 必填，? 可空，G 自动计算，U 单列唯一。联合键与检查条件见 V001。
|表 / 字段|类型与约束|含义|
|---|---|---|
|task|—|任务|
|id|BIGINT PK|任务编号|
|request_key|BINARY(16) NN U|创建请求去重键|
|title|VARCHAR(255) NN|标题|
|goal_id|BIGINT ? FK|所属目标|
|parent_id|BIGINT ? FK|父任务|
|rule_id|BIGINT ? FK|来源规则|
|original_day|DATE ?|原定日期|
|state|ENUM NN|任务状态|
|due_at|DATETIME(3) ?|截止时刻|
|fixed_start|DATETIME(3) ?|固定开始|
|fixed_end|DATETIME(3) ?|固定结束|
|suggested|TINYINT NN|建议优先级|
|reason|VARCHAR(255) ?|建议理由|
|manual|TINYINT ?|手动优先级|
|created_at|DATETIME(3) NN|创建时间|
## 09   字段字典   /   4
PK 主键，FK 外键，NN 必填，? 可空，G 自动计算，U 单列唯一。联合键与检查条件见 V001。
|表 / 字段|类型与约束|含义|
|---|---|---|
|task_dependency|—|任务依赖|
|prior_id|BIGINT PK FK|前置任务|
|next_id|BIGINT PK FK|后续任务|
|daily_plan|—|每日计划|
|id|BIGINT PK|计划编号|
|local_day|DATE NN|当地日期|
|revision|INT unsigned NN|版本|
|is_current|BOOLEAN NN|当前标志|
|current_day|DATE G U|当前版唯一日期|
|plan_item|—|计划项|
|id|BIGINT PK|计划项编号|
|plan_id|BIGINT NN FK|所属版本|
|task_id|BIGINT NN FK|任务|
|position_no|INT unsigned NN|顺序|
|start_at|DATETIME(3) ?|开始|
|end_at|DATETIME(3) ?|结束|
|estimated|BOOLEAN NN|估算标志|
## 10   字段字典   /   5
PK 主键，FK 外键，NN 必填，? 可空，G 自动计算，U 单列唯一。联合键与检查条件见 V001。
|表 / 字段|类型与约束|含义|
|---|---|---|
|task_session|—|执行会话|
|id|BIGINT PK|会话编号|
|task_id|BIGINT NN FK|任务|
|start_at|DATETIME(3) NN|开始|
|end_at|DATETIME(3) ?|结束|
|running_id|BIGINT G U|活跃会话唯一键|
|outcome|—|成果|
|id|BIGINT PK|成果编号|
|task_id|BIGINT NN FK|任务|
|decision|ENUM NN|用户决定|
|note|TEXT ?|备注|
|decided_at|DATETIME(3) NN|决定时间|
## 11   字段字典   /   6
PK 主键，FK 外键，NN 必填，? 可空，G 自动计算，U 单列唯一。联合键与检查条件见 V001。
|表 / 字段|类型与约束|含义|
|---|---|---|
|intervention|—|提醒|
|id|BIGINT PK|提醒编号|
|task_id|BIGINT ? FK|可选任务|
|kind|VARCHAR(32) NN|类别|
|status|ENUM NN|发送状态|
|due_at|DATETIME(3) NN|预定时间|
|shown_at|DATETIME(3) ?|展示时间|
|feedback|—|回应|
|prompt_id|BIGINT PK FK|提醒编号|
|response|ENUM NN|用户反馈|
|replied_at|DATETIME(3) NN|回应时间|
|task_app|—|应用关联|
|task_id|BIGINT PK FK|任务|
|app_key|VARBINARY(255) PK|应用标识|
## 12   字段字典   /   7
PK 主键，FK 外键，NN 必填，? 可空，G 自动计算，U 单列唯一。联合键与检查条件见 V001。
|表 / 字段|类型与约束|含义|
|---|---|---|
|activity_event|—|活动明细|
|event_key|BINARY(16) PK|活动键|
|local_day|DATE PK|当地日期|
|session_id|BIGINT ? FK|可选会话|
|app_key|VARBINARY(255) NN|应用标识|
|start_at|DATETIME(3) NN|开始|
|end_at|DATETIME(3) NN|结束|
|daily_activity|—|日汇总|
|local_day|DATE PK|当地日期|
|app_key|VARBINARY(255) PK|应用标识|
|active_ms|INT unsigned NN|活跃毫秒数|
|schema_migration|—|迁移版本|
|version_no|INT PK|迁移版本|
|applied_at|DATETIME(3) NN|应用时间|
