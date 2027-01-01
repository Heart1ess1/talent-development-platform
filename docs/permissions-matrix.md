# 权限矩阵

站长与区域经理批量导入的模板、预览、查询、错误下载及确认接口均要求`user:ops-role:manage`（当前ADMIN、SUPER_ADMIN）。批次还校验创建人；TRAINING_ADMIN及站长、区域经理不能导入或读取他人的批次。导入仅创建STATION_MANAGER或AREA_MANAGER，不自动变更已有账号角色、姓名、启停或密码，导入流程不自动为已有账号添加兼任身份，兼任请在账号管理中授予。负责人替换继续执行请假责任交接与员工数据范围校验，新账号首次登录强制改密。

本文档固化当前 MVP 的角色、权限点和数据范围。当前口径来自 `Permissions.java`、`PermissionService.java`、前端路由权限和各 Controller 中的额外角色校验。

## 角色与数据范围

| 角色 | 数据范围 | 范围说明 |
| --- | --- | --- |
| `EMPLOYEE` | `SELF` | 只能访问本人对应的员工数据。 |
| `MENTOR` | `MENTORED` | 只能访问 `employee.mentor_user_id` 指向自己的员工。 |
| `STATION_MANAGER` | `STATION` | 只能访问自己绑定服务站下的员工，绑定关系来自 `station_manager_scope`。 |
| `AREA_MANAGER` | `AREA` | 只能访问自己绑定区域服务站下的员工，绑定关系来自 `area_manager_scope`；同时拥有 `evaluation:view` 与 `evaluation:submit`，仅用于区域经理评价项（见下方说明）。 |
| `TRAINING_ADMIN` | `ALL` | 可访问全部员工数据。 |
| `ADMIN` | `ALL` | 可访问全部员工数据。 |
| `SUPER_ADMIN` | `ALL` | 可访问全部员工数据。 |

数据范围由后端 `PermissionService.employeeFilter()` 和 `PermissionService.requireEmployee()` 强制执行。前端菜单隐藏只是辅助体验，不是安全边界。

## 多身份、主身份与独立范围

同一账号可拥有多个身份，同一请求仅使用当前生效身份。主身份是登录默认身份，由超级管理员指定；身份之间不自动继承或合并权限，也不按权限高低自动改变主身份。

| 身份 | 人员范围 | 相关操作 |
| --- | --- | --- |
| `STATION_MANAGER` | `station_manager_scope` 中的服务站 | 对应范围人员查看、站点评价、被分配的任务评分，以及指定给本人的站长请假审批 |
| `AREA_MANAGER` | `area_manager_scope` 中的服务站 | 对应范围人员查看，指定给本人的区域经理请假审批，以及区域经理评价（`evaluation:submit`，仅限管辖站点覆盖的员工）；不具备站点评价、任务评分与方案管理权限 |

例如同一账号是站长（A）和区域经理（A、B、C）：站长身份只使用 A 和站长权限；区域经理身份使用 A、B、C 和区域经理权限。撤销站长身份清除站长范围 A，保留区域经理范围 A、B、C；撤销区域经理身份则保留站长范围 A。撤销有未结职责的身份之前必须完成或转交相关职责，历史审批和评价记录保留。

账号整体操作（密码重置、启停、范围维护）按全部身份校验管理员权限。含 `ADMIN` 或 `SUPER_ADMIN` 的账号，即使主身份是员工或导师，普通管理员也无权重置密码或启停。

批量身份调整只授予或撤销指定身份：授予已有身份、撤销未有身份均不变；授予不改变原主身份及已有范围。撤销主身份时依次选择第一个剩余身份作为登录默认身份。不得撤销最后一个身份、关联档案的员工身份或最后一个启用超管身份。

## 权限点矩阵

| 权限点 | 用途 | EMPLOYEE | MENTOR | STATION_MANAGER | TRAINING_ADMIN | ADMIN | SUPER_ADMIN |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `employee:read` | 按人员范围查询统一人员信息、导师列表依赖 | 是 | 是 | 是 | 是 | 是 | 是 |
| `employee:portrait:view` | 查看人员培养画像；继续执行员工数据范围和成绩、评价字段可见性规则 | 是 | 是 | 是 | 是 | 是 | 是 |
| `employee:update` | 更新现有人员档案 | 否 | 否 | 否 | 是 | 是 | 是 |
| `employee:write` | 创建/更新员工、导入员工、绑定导师 | 否 | 否 | 否 | 否 | 是 | 是 |
| `employee:export` | 人员目录导出 | 否 | 否 | 否 | 是 | 是 | 是 |
| `course:manage` | 创建课程、场次、安排课程 | 否 | 否 | 否 | 是 | 是 | 是 |
| `attendance:manage` | 签到补录、签到导入 | 否 | 否 | 否 | 是 | 是 | 是 |
| `task:manage` | 创建和分配闯关任务 | 否 | 否 | 否 | 是 | 是 | 是 |
| `task:review` | 审核任务提交 | 否 | 否 | 否 | 是 | 是 | 是 |
| `task:score` | 进入任务评分工作台；实际评分仍要求本人被配置为评分人 | 否 | 是 | 是 | 是 | 是 | 是 |
| `evaluation:view` | 查看评价、汇总和评价页面 | 是 | 是 | 是 | 是 | 是 | 是 |
| `evaluation:submit` | 提交角色对应的月度评价项 | 否 | 是 | 是 | 是 | 否 | 否 |
| `evaluation:manage` | 月度/季度评分方案、加减分任务、汇总生成和发布 | 否 | 否 | 否 | 是 | 是 | 是 |
| `exam:manage` | 题库、客观题试卷、考试计划、即时成绩核对和历史主观题阅卷 | 否 | 否 | 否 | 是 | 是 | 是 |
| `history:import` | 历史考试成绩与综合评价导入、校验和草稿维护 | 否 | 否 | 否 | 是 | 是 | 是 |
| `user:employee:manage` | 员工账号列表、启停、重置密码 | 否 | 否 | 否 | 否 | 是 | 是 |
| `user:ops-role:manage` | 导师、服务站负责人、培训管理员账号创建、启停、重置密码和服务站范围管理 | 否 | 否 | 否 | 否 | 是 | 是 |
| `user:admin:manage` | 管理员和超级管理员账号创建、角色调整 | 否 | 否 | 否 | 否 | 否 | 是 |
| `master:manage` | 创建批次和服务站、审批服务站变更 | 否 | 否 | 否 | 否 | 是 | 是 |
| `audit:read` | 查询审计日志 | 否 | 否 | 否 | 否 | 是 | 是 |
| `file:view` | 文件中心可见文件、在线预览、提交下载申请与生成申请本人的一次性链接 | 是 | 是 | 是 | 是 | 是 | 是 |
| `file:manage` | 文件上传、可见范围配置、上架、归档与文件管理统计 | 否 | 否 | 否 | 是 | 是 | 是 |
| `file:approve` | 下载申请审批；管理员、超级管理员可代培训管理员审批 | 否 | 否 | 否 | 是 | 是 | 是 |
| `theme:manage` | 切换全站节日主题（经典 / 圣诞限时皮肤）并设定失效时间 | 否 | 否 | 否 | 否 | 否 | 是 |

## 特殊规则

- 绩效等级不再有独立的发布入口：结果中心发布成绩时在同一事务里自动建组并结算 A/B/C，月度与季度同构。发布、批量发布、历史等级补算与比例配置统一使用 `evaluation:manage`。
- 绩效等级比例配置（`/evaluation/config/performance-ratios`，接口 `GET/PUT/DELETE /evaluation/performance/ratios`）需要 `evaluation:manage`，按周期类型维护全局默认并可按批次覆盖；重开绩效、缺项核定、勾选「本次仅发布成绩」与历史期间「补算等级」仅允许 `ADMIN`、`SUPER_ADMIN`。
- 员工在“我的评价”中仅能查看本人已发布等级（月度与季度都能看到）；导师、站点负责人按已有人员范围查看正式等级。绩效修订草稿仅管理角色可见，正式等级在重新发布前保持有效。
- 历史期间「有成绩但没有等级」在结果中心标为「无等级（历史）」，不自动补算；管理员可按期间显式补算，内部按培养批次整批结算并留 `BACKFILL_PERFORMANCE_GRADE` 审计。

- 所有已登录角色都拥有 `employee:read` 和 `evaluation:view`，但实际可见员工仍受数据范围限制。
- 培养画像要求 `employee:portrait:view`，并对每个员工执行 `requireEmployee`；`EMPLOYEE` 只在个人中心的「我的培养画像」查看本人（`SELF` 范围），接口不接受也不提供切换其他员工的入口；考试未发布成绩和评价草稿仍按原模块管理权限返回。概览里的考试名次与参考人数是同场全部已发布成绩的聚合值（库内按百分制排名，同分并列占位），只返回本人名次和参与人数，不返回其他员工的分数。
- `MENTOR`、`STATION_MANAGER`、`TRAINING_ADMIN`、`AREA_MANAGER` 拥有 `evaluation:submit`，但只能提交各自对应评分项（评价统一八维，旧 `MENTOR`/`TRAINING` 评分项已下线）：
  - `MENTOR` 可提交 `SKILL_MENTOR`（需为员工 `skill_mentor_user_id`）与 `TECH_MANAGER`（需为员工 `mentor_user_id`）。
  - `STATION_MANAGER` 只能提交 `STATION` 评分项。
  - `AREA_MANAGER` 只能提交 `AREA_MANAGER` 评分项，且员工当期在站站点必须在其 `area_manager_scope` 范围内。
  - `TRAINING_ADMIN` 只能提交 `CLASS_TEACHER` 评分项，且员工所在班级必须在其带班班级（`training_admin_class_scope`）中。
- 当某月或某季度已生成显式评分任务时，人工评分还必须校验当前账号是否为该任务的有效评分人；显式分配优先于按档案/范围推导的默认评分人。
- 评分人默认自动指派：`STATION` 取当期实际在站站点的启用站点负责人；`SKILL_MENTOR` 取 `employee.skill_mentor_user_id`；`TECH_MANAGER` 取 `employee.mentor_user_id`；`AREA_MANAGER` 取管辖范围覆盖员工在站站点的区域经理；`CLASS_TEACHER` 取员工 `class_id` 对应班级绑定的培训管理员。账号必须启用且具备对应角色。`EXAM`、`TASK`、`DEFENSE` 自动汇总，不产生评分任务。
- 培训管理员带班班级维护（账号管理页“带班班级”）要求 `user:ops:role:manage` 且对目标账号具备管理权限，仅允许具备 `TRAINING_ADMIN` 角色的账号绑定；撤销该角色时自动清除绑定。关系表 `training_admin_class_scope(user_id,class_id)` 支持一人多班、一班多人，班主任评价多人全部提交后取平均。
- “调整评分人”页与 `/evaluation/assignments/exceptions` 只返回例外：`UNASSIGNED`（按默认关系匹配不到评分人）与 `CONFLICT`（评分人停用或角色变更）。自动指派成功的任务默认不展示，`includeAll=true` 时可查看全部任务用于核对。
- 例外任务就地补人/换人需要 `evaluation:manage`：月度使用 `PUT /evaluation/assignments/reviewers`，季度使用 `PUT /evaluation/assignments/quarter/reviewers`。调整后按新的指派名单重算未发布草稿，已发布周期保持锁定。
- 评分人范围配置需要 `evaluation:manage`；全员、批次、板块规则只会选择与评分项角色匹配的启用账号，匹配优先级为板块、批次、全员，已发布月份保持锁定。
- 季度评价与月度评价权限一致：季度评分项提交沿用 `evaluation:submit` 与 `MENTOR`/`STATION_MANAGER`/`TRAINING_ADMIN`/`AREA_MANAGER` 角色限制（管理员可代录），季度汇总的生成与发布使用 `evaluation:manage`，重开仅 `ADMIN`、`SUPER_ADMIN`。季度方案只匹配 `period_type='QUARTER'` 的方案，不回退月度方案；`dimension_version<2` 的旧方案不参与匹配。
- 季度答辩场次、成绩、导入和导出恢复使用 `evaluation:manage`，与月度答辩任务互不影响；季度评价已发布时修改答辩成绩会生成季度关联修订草稿，由关联修订审核流程处理。
- 加分减分任务管理端（类别、任务、评定、直接登记、撤销）使用 `evaluation:manage`，撤销已计分仅 `ADMIN`、`SUPER_ADMIN`；员工端“我的加分申报”要求 `evaluation:view`、角色 `EMPLOYEE` 且只能提交和撤回本人申报。已发布周期的加减分写入会被 409 拒绝，需先重开对应月度或季度评价。
- `EMPLOYEE` 的课程签到接口要求角色必须是 `EMPLOYEE`。
- `EMPLOYEE` 的任务提交接口要求角色必须是 `EMPLOYEE`，且只能提交本人任务。
- 任务评分范围可按批次、板块、班级任意组合，范围内条件按交集匹配；评分人只能选择启用的非员工账号。`TRAINING_ADMIN`、`ADMIN`、`SUPER_ADMIN` 可以查看全部任务和范围并配置评分人，但不能评分未分配给自己的员工成果；`MENTOR`、`STATION_MANAGER` 只可查看本人范围及对应员工。
- `task:review` 仅为旧入口兼容权限，不能绕过任务评分范围绑定；新旧评分接口统一按 `task:score`、员工分配记录的 `scoring_scope_id` 和范围成员关系校验。
- 员工开考和考试答题要求角色必须是 `EMPLOYEE`，且考试已发布、在开放时间内、本人已被分配且次数未用完。
- 考试答卷查看允许 `exam:manage` 用户查看；否则只允许考生本人查看。
- 月度评价明细 `/evaluation/monthly/detail` 不允许 `EMPLOYEE` 直接查看，员工只能查看已发布结果。
- 评分项覆盖、删除覆盖和重开已发布月度汇总要求当前角色是 `ADMIN` 或 `SUPER_ADMIN`。
- `MENTOR` 可查看并评价技术导师或技能导师字段中关联的员工：`SKILL_MENTOR` 只取 `skill_mentor_user_id`、`TECH_MANAGER` 只取 `mentor_user_id`，两个维度分别计分，不再合并平均。
- `STATION_MANAGER` 可查看员工当月实际在站记录中本人负责的站点，并且只能提交该站点评价；员工跨站后的历史月份不会因当前归属变化而失去评价权限。
- 员工当月站点权重的人工设置和恢复自动计算仅允许 `ADMIN` 或 `SUPER_ADMIN`，且必须覆盖当月全部实际站点并合计为 100%。
- `EMPLOYEE` 不进入统一人员台账管理页，应在个人资料页查看本人工作信息。
- 员工可直接维护本人非工作安排类个人资料，包括联系方式、私人邮箱、生日、籍贯、公司住址、毕业学校、所学专业和学历；工号、姓名、批次、所属板块、服务站点、双导师、入职日期和状态只读展示，仍只能由管理员维护。
- 员工不能直接修改服务站，只能提交一条待审批的变更申请；`ADMIN` 或 `SUPER_ADMIN` 审批通过后才更新人员信息。管理员在统一人员信息页直接调整站点时也会生成已生效历史。
- 位置报备不等同于服务站变更：`EMPLOYEE` 只能提交和查看本人位置；`MENTOR` 查看所带员工，`STATION_MANAGER` 查看所辖站点员工，`TRAINING_ADMIN`、`ADMIN`、`SUPER_ADMIN` 查看全部员工。管理侧只读追踪，不审批、不修改员工报备。
- 导师、服务站负责人和培训管理员账号创建、启停、重置密码和服务站范围设置要求 `user:ops-role:manage`，当前 `ADMIN` 和 `SUPER_ADMIN` 拥有。
- 管理员和超级管理员账号创建、系统角色调整要求 `user:admin:manage`，当前只有 `SUPER_ADMIN` 拥有。
- 停用当前账号被禁止；停用最后一个启用状态的 `SUPER_ADMIN` 被禁止。
- 账号和新员工的永久删除只允许角色 `SUPER_ADMIN`，普通管理员无权操作。人员台账删除员工同步删除关联账号及个人培养记录；账号管理删除关联员工账号时执行相同联动清理。当前账号不可删除，至少保留一个启用的超级管理员；存在待办审批、未销假责任、评分/服务站/区域/导师等职责时先阻止删除并要求处理或转交。其他业务外键引用导致删除失败时整体回滚，保留审计。
- 未分配服务站的员工，不限请假天数，自选启用的培训管理员（`TRAINING_ADMIN`）审批；培训负责人即培训管理员，不单独配置账号角色；已分配服务站员工保留原有时长与站点范围规则。仅被选中的有效审批人可审批。
- 历史数据导入草稿由 `history:import` 控制；批次发布、撤销和版本回滚仅允许 `ADMIN`、`SUPER_ADMIN`。历史记录发布后只读，查看仍执行考试、评价和员工数据范围规则。
- 人员台账批量结构化字段修改要求 `employee:update`；批量修改导师字段继续要求 `employee:write`；同步关联员工账号启停时还要求 `user:employee:manage`。预览和执行接口都必须重新应用当前数据范围和字段权限。
- 账号批量启停按每个目标账号的角色执行现有账号管理权限，并继续校验当前账号、最后一个启用的超级管理员和未完成评分任务；批量授予或撤销指定身份要求 `user:admin:manage`，批量服务站范围调整要求 `user:ops-role:manage`。
- 全部已知角色（含 `AREA_MANAGER`、`TRAINING_DIRECTOR`）都拥有 `file:view`，实际可见文件仍按当前生效身份匹配文件可见范围（全员、角色、批次、板块、服务站或指定人员）；历史 `CLASS`、`CLASS_POSITION` 范围行保留但不再参与匹配。
- 文件在线预览不需要审批；文件中心预览无水印，课件预览继续按原有规则添加水印。单文件上限 50MB，PDF 最多 500 页。
- 下载申请是否审批由文件级 `requires_approval` 决定：免审批文件提交后自动通过；需要审批的申请由 `file:approve` 角色（`TRAINING_ADMIN`、`ADMIN`、`SUPER_ADMIN`）处理，管理员和超级管理员可代培训管理员审批。审批通过或驳回后，首页「职责待办」与角色切换处的待办数量按 `pending_actions` 重新计算，口径与请假审批一致。
- 一次性下载链接有效期 24 小时，数据库只保存 SHA-256，单次消费且必须登录后由申请人本人使用；重复使用返回 410，已消费后重新签发返回 409。同一文件同一申请人只保留一条活跃申请，同一申请同一时刻最多一个有效令牌，由 `V60` 唯一键兜底并发冲突。
- 节日主题为全局设置，切换与有效期维护要求 `theme:manage`，当前仅 `SUPER_ADMIN` 拥有，其他角色跟随且无入口。主题读取接口 `GET /api/v1/theme` 对未登录开放（登录页也要跟随皮肤），只返回生效主题、请求主题、失效时间和是否到期。圣诞限时皮肤为默认生效皮肤，到期后后端对所有访问者返回经典皮肤，前端本地也会在到点自动回退；主题只影响展示，不参与算分、审批与数据流转。

## 前端路由权限

| 页面 | 路由 | 前端进入条件 |
| --- | --- | --- |
| 登录 | `/login` | 未登录可访问。 |
| 进度概览 | `/dashboard` | 已登录；员工显示个人学习主页，其他角色按数据范围显示培养运营工作台，职责待办再按具体业务权限过滤。 |
| 位置报备 / 人员流动 | `/location-reports` | `employee:read`；员工进入本人报备界面，其他角色进入按数据范围过滤的人员流动看板。 |
| 人员管理 / 人员台账 | `/employee-directory` | `employee:read` 且非 `EMPLOYEE`；页面内新增编辑、导入导出和基础数据操作继续按具体权限控制。 |
| 人员管理 / 人员流动 | `/location-reports` | `employee:read` 且非 `EMPLOYEE`；按数据范围展示人员位置变化。员工访问同一路由时仍显示独立的“位置报备”入口。 |
| 课程管理 / 课程库 | `/courses/manage` | `course:manage`；维护课程生命周期和课程课件。 |
| 课程管理 / 场次安排 | `/courses/sessions` | `course:manage`；维护场次、签到窗口和参加人员。 |
| 课程学习 / 我的课程 | `/courses/my` | 仅员工；查看本人场次、课件并完成签到。 |
| 签到管理 / 签到记录 | `/courses/attendance` | 已登录并按员工数据范围过滤；补录和导入需要 `attendance:manage`。旧地址 `/courses` 按角色自动跳转。 |
| 培养计划 / 计划管理 | `/training-plans/manage` | 需要 `task:manage`；维护计划信息、复制、启停与删除。 |
| 培养计划 / 任务编排 | `/training-plans/tasks` | 需要 `task:manage`；维护任务内容、附件与执行顺序。旧地址 `/training-plans` 自动跳转到计划管理。 |
| 培养计划 / 任务下发 | `/tasks` | 管理侧需要 `task:manage`；员工侧显示“我的任务”，只访问本人任务。 |
| 培养计划 / 任务跟踪 | `/training-plans/tracking` | 已登录，按员工数据范围查询任务执行情况；评分人、评分进度和最终分数均为只读信息。 |
| 培养计划 / 任务评分 | `/task-scoring` | `task:score`；全局评分管理角色查看全部任务，导师和服务站负责人只查看本人评分任务，评分操作还必须校验本人被分配。 |
| 综合评价 / 评价工作台 | `/evaluation/workbench` | `evaluation:view`；员工自动转到“我的评价”。 |
| 综合评价 / 调整评分人 | `/evaluation/assignments` | `evaluation:manage`；菜单已收进评价页的“调整评分人”按钮。仅用于系统匹配不到评分人时：默认只列例外（未分配/评分人失效），自动指派成功的任务不展示，可打开“查看全部任务”核对；支持月度与季度切换，并可就地补人或换人。 |
| 综合评价 / 评分任务详情 | `/evaluation/assignments/:id` | `evaluation:manage`；只读查看员工任务的匹配依据、每位评分人的提交和个人分数。 |
| 综合评价 / 我的评分任务 | `/evaluation/my-tasks` | `evaluation:submit`；仅显示明确分配给当前账号的任务。 |
| 综合评价 / 评价 | `/evaluation` | `evaluation:view`；页面顶部切换月度（`?period=month`，默认）与季度（`?period=quarter`），两种周期使用同一套打分面板、提交与校验，差异只在周期选择与周期字段；人工录分还需 `evaluation:submit`，员工自动转到“我的评价”。旧地址 `/evaluation/monthly`、`/evaluation/quarter` 重定向到对应周期。 |
| 综合评价 / 加减分 | `/evaluation/adjustments` | `evaluation:manage`；类别维护、任务发布、评定、直接登记与撤销，任务里选择月度或季度。 |
| 综合评价 / 我的加分申报 | `/evaluation/my-adjustments` | `evaluation:view` + 角色 `EMPLOYEE`，只显示本人参与的任务和申报。 |
| 综合评价 / 答辩 | `/evaluation/defenses` | `evaluation:manage`；页面顶部切换月度答辩任务（默认）与季度答辩场次（`?period=quarter`），旧地址 `/evaluation/defenses/quarter` 重定向。 |
| 综合评价 / 模板与方案 | `/evaluation/templates` | 内部角色（`evaluation:view`，排除 `EMPLOYEE`）只读查看模板与方案详情；`evaluation:manage` 才能新建、应用、编辑、发布、删除。员工访问列表/详情接口返回 403。 |
| 综合评价 / 结果中心 | `/evaluation/results` | `evaluation:view`；按周期筛选结果，`history:import` 时页内提供“历史评价导入”页签（旧地址 `/evaluation/results/history-imports` 重定向到该页签）。非管理角色只返回已发布结果，员工仅查看本人。 |
| 考试中心 | `/exams` | 已登录，页面内功能按权限和角色区分。 |
| 文件中心 / 可用文件 | `/files` | `file:view`；按当前生效身份展示可见文件，可在线预览和申请下载。 |
| 文件中心 / 文件管理 | `/files/manage` | `file:manage`；维护上传、可见范围、上架与归档。 |
| 文件中心 / 下载审批 | `/files/approvals` | `file:approve`；查看并处理待审批的下载申请。 |
| 文件中心 / 我的下载申请 | `/files/my-requests` | `file:view`；查看本人申请状态并生成一次性链接。 |
| 文件中心 / 下载链接 | `/files/download/:token` | 已登录；仅申请人本人可兑换一次性链接，重复使用提示失效。 |
| 账号管理 | `/users` | `user:employee:manage`；用于管理全体人员的账号、角色与数据范围。 |
| 人员管理 / 调站审批 | `/station-change-review` | `master:manage`；查看审批统计和完整申请背景，通过申请会立即更新人员归属，拒绝必须填写原因。 |
| 账号设置 / 个人资料 | `/profile` | 从右上角用户菜单进入；非员工维护头像和密码，员工维护证件照、密码与本人资料。员工证件照同步作为平台头像，首次登录时强制进入。 |

## 维护规则

- 新增权限常量时，必须同步更新本文档的权限矩阵和 `docs/api-contract.md` 中相关接口权限。
- 修改 `PermissionService.permissions()` 或 `scope()` 时，必须同步更新角色矩阵。
- Controller 中新增硬编码角色判断时，必须在“特殊规则”中补充。
