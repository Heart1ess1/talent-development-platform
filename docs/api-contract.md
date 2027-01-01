# API 接口约定

## 站长与区域经理批量导入

以下路径均以`/api/v1/station-responsibilities`为前缀，要求`user:ops-role:manage`。批次还要求当前用户为创建人，否则返回404。

| 方法 | 路径 | 输入 | 返回 |
| --- | --- | --- | --- |
| GET | `/import-template` | 无 | 五列.xlsx，预填当前启用服务站，含独立填写说明 |
| POST | `/imports/preview` | multipart字段`file` | `Preview`：batchId、status、expiresAt、summary、rows、errors、warnings、people、groups、impacts |
| GET | `/imports/{batchId}` | 批次ID | batchId、status、preview，已完成时含result |
| GET | `/imports/{batchId}/errors` | 批次ID | .xlsx错误明细，含原始五列、原行号和处理建议 |
| POST | `/imports/{batchId}/commit` | `{reason,transfers}` | batchId、status=COMPLETED、result；同批次重试返回原结果 |

`summary`包含validRows、skippedRows、duplicateRelations、createdAccounts、reusedAccounts、changedStations、unchangedRelations、affectedVersions。`errors/warnings`为`{row,field,message,suggestion}`，row=0表示文件级错误。`people`为`{ref,employeeNo,name,role,userId,action}`，action为CREATE或REUSE；新账号userId为空。`groups`包含stationId、stationName、level、refs、before、after、changed、unchangedRelations。

`impacts`为`{key,stationName,level,fromName,count,candidateRefs}`；`transfers`按impact.key映射到candidateRefs中的人员ref（角色＋工号），不能提交任意账号ID或修改批次原始数据。reason非空，最多500字。`result`包含createdAccounts、reusedAccounts、changedStations、affectedVersions、unchangedRelations。

预览状态为VALIDATED或INVALID，有效期30分钟；确认时重新校验账号、服务站、范围和请假责任。错误或缺少交接选择返回400；过期、基线变化或并发账号冲突返回409。仅.xlsx、5MB、1000条非空数据行、500组站点角色配置、每组最多50人；拒绝公式。姓名与工号成对填写，空白不清空，重复站点同级人员合并为完整替换名单。

新账号使用工号、工号后六位初始密码（不足六位使用完整工号），强制首次改密。已有账号姓名、角色必须一致且启用，不重置密码、不生成员工档案。账号、范围、责任交接及审计同事务；批次行锁保证重复提交只执行一次。批次明细七天清理，审计保留，不记录密码或密码哈希。

本文档记录当前 MVP 的 `/api/v1` 接口约定。当前口径来自后端 Controller 实现，不代表未来稳定公开 API。

## 通用约定

### 认证

- 除 `/api/v1/auth/login`、前端静态资源和健康检查外，业务接口都需要登录。
- 客户端通过请求头传递 JWT：

```http
Authorization: Bearer <token>
```

- 前端请求会附带 `X-Request-Id`，但当前后端响应中的 `requestId` 由 `ApiResponse` 重新生成。

### 响应包

普通 JSON 接口统一返回：

```json
{
  "code": 0,
  "message": "success",
  "data": {},
  "requestId": "uuid"
}
```

文件下载接口直接返回文件流，不包裹 `ApiResponse`。

### 分页结构

分页接口的 `data` 为：

```json
{
  "records": [],
  "total": 0,
  "page": 1,
  "size": 20
}
```

### 常见错误

| HTTP 状态 | `code` | 场景 |
| --- | --- | --- |
| 400 | 400 | 业务校验失败或请求参数无效。 |
| 401 | 401 | 未登录、登录过期、用户名或密码错误。 |
| 403 | 403 | 无接口权限、无数据范围权限或角色不允许。 |
| 404 | 404 | 指定资源不存在。 |
| 409 | 409 | 数据重复或评价已锁定等冲突。 |
| 500 | 500 | 未捕获服务端异常。 |

## 认证与个人设置

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `POST` | `/api/v1/auth/login` | 公开 | 登录 | `username`、`password` | `token`、`user` |
| `GET` | `/api/v1/auth/me` | 登录 | 获取当前用户 | 无 | `CurrentUser` |
| `POST` | `/api/v1/auth/change-password` | 登录 | 修改当前用户密码 | `oldPassword`、`newPassword` | 新 `token`、新 `user` |
| `POST` | `/api/v1/profile/avatar` | 登录 | 上传或更换本人头像；员工上传内容同时作为证件照 | `multipart/form-data` 字段 `file`，仅 JPG/PNG，最大 5MB，尺寸 120×120–8000×8000 | `avatarToken`、`avatarUrl` |
| `DELETE` | `/api/v1/profile/avatar` | 登录 | 删除本人头像/证件照并恢复文字头像 | 无 | 空 |
| `GET` | `/api/v1/avatars/{token}` | 公开、不可枚举随机令牌 | 读取头像图片 | 路径 `token` | 本地模式返回图片流；OSS 模式 302 到公共 CDN URL |

### 存储传输能力

| 方法 | 路径 | 权限 | 说明 | 响应 |
| --- | --- | --- | --- | --- |
| `GET` | `/api/v1/storage/capabilities` | 登录 | 查询当前环境是否启用 OSS 直传和签名下载 | `directUpload`、`signedDownload` |
| `DELETE` | `/api/v1/storage/upload-tickets/{ticketId}` | 登录且票据创建人 | 幂等废弃本人尚未消费的 OSS 上传票据；对象清理失败时立即使票据过期并由定时任务重试 | 空 |

上传票据有效期 15 分钟，绑定创建人、用途和业务对象，只能消费一次。浏览器必须按票据返回的 `method`、`uploadUrl`、`headers` 和 `formFields` 直接上传；OSS POST Policy 会强制精确文件大小、类型和禁止覆盖。完成接口校验临时对象后复制为从未对客户端签名的正式对象，再删除临时对象。完整签名字段不应写入日志或持久化。
| `GET` | `/api/v1/profile/employee` | `EMPLOYEE` 本人 | 查询本人工作信息和可维护个人资料 | 无 | 员工个人资料，包含只读批次、所属板块、服务站点、技术/技能导师及联系方式、培养周期、入职日期和状态 |
| `PUT` | `/api/v1/profile/employee` | `EMPLOYEE` 本人 | 维护本人非工作安排类个人资料 | `phone`、`email`、`birthDate`、`nativePlace`、`residence`、`school`、`major`、`education` | 空 |

`CurrentUser` 关键字段：`id`、`username`、`displayName`、`role`、`mustChangePassword`、`securityVersion`、`permissions`、`dataScope`、`avatarToken`。

员工个人资料接口只允许维护非工作安排字段。工号、姓名、批次、所属板块、服务站点、技术/技能导师、入职日期和状态只读展示，不接受员工自改。

头像与员工证件照使用 `sys_user` 上的同一份媒体资产：非员工角色在界面中称为“头像”，员工角色称为“证件照”，员工证件照同步作为平台头像和人员档案照片。无照片时前端统一使用姓名末字作为文字头像。公开读取接口仅接受上传时生成的随机 UUID 令牌，不使用连续用户 ID。

## 节日主题（全局设置）

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/theme` | 公开 | 读取全站生效的节日主题，登录页与主框架共用 | 无 | `theme`、`requestedTheme`、`expiresAt`、`expired`、`defaultExpiresAt` |
| `PUT` | `/api/v1/theme` | `theme:manage`（当前仅 `SUPER_ADMIN`） | 切换经典 / 圣诞限时皮肤，并维护圣诞皮肤失效时间 | `theme`：`CLASSIC` 或 `CHRISTMAS`；`expiresAt`：`yyyy-MM-ddTHH:mm:ss`（Asia/Shanghai，启用圣诞皮肤时必填未来时间） | 同上 |

`theme` 是实际生效主题，圣诞皮肤到期后固定返回 `CLASSIC`；`requestedTheme` 保留库内保存值，便于超管确认已过期并重新启用；`expiresAt` 为按 `Asia/Shanghai` 输出的 ISO 时间；`defaultExpiresAt` 是配置提供的默认失效时间（前端弹窗与首屏兜底以此为优先来源，接口未返回时前端用本地常量）。**圣诞限时皮肤为默认生效皮肤**：无任何设置（或库内未写入）时 `theme=CHRISTMAS`。默认失效时间的唯一来源是后端配置 `app.holiday-theme.default-expires-at`（默认 `2026-12-25T23:59:59`，可用环境变量 `HOLIDAY_THEME_DEFAULT_EXPIRES_AT` 覆盖，改动后需重启）；V74 建表时写入过同一个硬编码默认值，V76 只删除“值恰好等于该默认值”的记录，库内只保留超管自定义过的有效期；V75 只翻转默认生效皮肤。到期后对所有人返回 `CLASSIC`。主题只影响前端展示，不改动任何业务数据与算分口径。

## 仪表盘

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/dashboard` | 登录，按数据范围过滤 | 角色化进度概览 | 无 | 公共：`audience`、`role`、`scope_label`、`period_key`、`generated_at`；员工：`profile`、`metrics`、`action_items`、`learning_schedule`、`quarter_scores`、`mentor_feedback`、`completed_tasks`；管理：`metrics`、`operations`、`work_queue`、`schedule`、`attention_employees` |

`audience=EMPLOYEE` 时只查询当前账号关联的员工档案；月度评价和导师评价只返回已经发布的评价结果。`audience=MANAGER` 时所有员工、任务、课程、考试、评价和异常人员统计均沿用当前角色的数据范围；`work_queue` 还会根据权限移除当前角色不能处理的业务入口。

## 人员信息维护接口

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/employees` | `employee:read`，非 `EMPLOYEE`，按数据范围过滤 | 分页查询员工 | `page`、`size`、`keyword`、`batchId`、`classId`、`classPositionId`、`stationId`、`mentorId` | 分页员工列表 |
| `POST` | `/api/v1/employees` | `employee:write` | 创建员工和关联员工账号 | `employeeNo`、`name`、`gender=男|女`、`batchId`、`classId`、`classPositionId`、`businessUnitId`、`stationId`、`mentorUserId`、`skillMentorUserId`、`status` 及个人资料字段 | 员工 ID |
| `DELETE` | `/api/v1/employees/{id}` | 仅 `SUPER_ADMIN` | 永久删除新员工、关联账号及个人培养记录 | 路径 `id` | 空 |
| `PUT` | `/api/v1/employees/{id}` | `employee:write` | 更新人员完整档案；站点改变时自动写入已生效历史 | 同创建员工 | 空 |
| `POST` | `/api/v1/employees/bind-mentor` | `employee:write` | 批量设置技术或技能导师 | `employeeIds`、`mentorUserId`、`mentorType=TECHNICAL|SKILL` | 更新数量 |
| `POST` | `/api/v1/employees/bulk/preview` | `employee:update`；导师字段需 `employee:write`；同步账号需 `user:employee:manage` | 预览人员批量结构化修改 | `selection=IDS|FILTER`、`changes`、`syncLinkedAccount` | `selectionHash`、匹配/变更/未变化数量 |
| `POST` | `/api/v1/employees/bulk/execute` | 同预览接口 | 执行人员批量结构化修改；事务内写入服务站历史 | 预览返回的 `selectionHash`、`expectedCount`、`requestId` 及修改内容 | `operationId`、执行数量 |
| `GET` | `/api/v1/employees/{id}` | `employee:read`，非 `EMPLOYEE`，按数据范围校验 | 查询员工详情 | 路径 `id` | 员工详情 |

员工创建会同步创建 `EMPLOYEE` 账号，账号启用状态跟随人员状态并要求改密。`/api/v1/employees` 继续供统一人员台账页面及其他业务模块复用，不再对应独立前端页面；员工本人使用 `/api/v1/profile/employee`。

删除新员工会在同一事务中清理其任务成果、考试、课程学习、评价、历史成绩、请假和调站等个人记录，保留其他员工、共享课程/任务/考试及操作审计。前端要求输入完整工号确认。当前账号、最后一个启用的超级管理员不可删除；存在服务站/区域/导师/评分职责、待审批请假/调站或未销假责任时返回 `409`，要求先处理或转交。账号被其他业务历史外键引用时同样拒绝并回滚全部删除，不改写他人记录。上传文件的业务元数据随个人任务成果清理，存储介质中的对象不在数据库事务中执行物理回收。

`DELETE /api/v1/users/{id}` 也仅允许 `SUPER_ADMIN`。关联员工的账号执行相同的员工与账号联动删除；未关联员工的账号只删除账号和本人学习会话/上传票据。前端要求输入完整账号确认。

请假预览和提交均以当前员工的服务站为依据：`station_id` 为空时，不限请假时长，审批层级统一为 `TRAINING_DIRECTOR`，申请人从启用的培训管理员（`TRAINING_ADMIN`）账号中自主选择；`TRAINING_DIRECTOR` 仅为审批层级编码，培训负责人即培训管理员；已分配服务站时继续按半天/一天/一天以上分别匹配站长/区域经理/培训管理员。申请版本保留提交时的服务站和审批层级，后续审批、转交均按该版本校验。

### 请假记录导出

`GET /api/v1/leave-requests/export` 返回 `.xlsx`，接受与请假列表相同的 `view`、`keyword`、`status`、`stationId`、`scenario`、`approvalStatus`、`returnStatus`、`dateFrom`、`dateTo`，导出全部匹配版本，不接受分页截断。列表与导出复用同一查询条件及权限范围，员工限定本人，管理范围记录要求 `leave:view`；`pending` / `overdue` 按指定接收人，`reviewed` 按实际审批操作筛选。未登录返回 401；无权查看管理范围返回 403；无效日期范围返回 400。导出记录 `EXPORT_LEAVE_REQUESTS` 审计，包含视图与条数。无需数据库迁移或新增环境变量。

### 人员接口分工与兼容约定

- `/api/v1/employees` 是人员命令与共享查询接口，负责创建、修改、批量设置导师以及供课程、任务、评价等模块选择人员。
- 现有人员更新使用 `employee:update`；培训管理员只获得该权限，不同时获得新增、导入和批量绑定所需的 `employee:write`，避免扩大写入范围。
- `/api/v1/employee-directory` 是统一人员台账工作台的扩展只读模型，包含完整档案、板块、双导师和服务站历史摘要，并提供同口径 Excel 导出。
- 两类查询都必须应用 `PermissionService.employeeFilter` 数据范围。新增筛选条件时，应确认页面查询、导出和共享人员选择是否需要同步。
- 管理员通过 `PUT /api/v1/employees/{id}` 直接改变或取消服务站分配时，后端会写入一条已生效的 `station_change_request`，不能绕过历史轨迹。
- 前端旧 `/employees` 地址只做路由重定向，不是新的 API，也不再对应独立人员台账页面。
- 批量接口单次最多处理 500 条；`selection.mode=IDS` 使用明确 ID，`FILTER` 使用对应列表筛选条件，均会在后端重新应用数据范围。`changes` 未出现的字段保持原值，结构化字段可使用 `{operation:"SET",value:...}` 或 `{operation:"CLEAR"}`；执行前必须携带预览返回的 `selectionHash` 和 `expectedCount`。

### 人员培养画像

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/employees/{id}/portrait/overview` | `employee:portrait:view`，按员工范围校验 | 培养画像概览 | 路径 `id` | 员工摘要、五项指标、任务/课程/考试（`examTrend` 含 `rank`、`participants` 名次与参考人数）/近十次每日练习/评价图表、数据获取时间 |
| `GET` | `/api/v1/employees/{id}/portrait/courses` | 同上 | 参训场次或课件阅读 | `type=SESSIONS\|MATERIALS`、分页、可选 `dateFrom`、`dateTo` | 场次或按课件 ID 去重的阅读记录 |
| `GET` | `/api/v1/employees/{id}/portrait/tasks` | 同上 | 培养任务及提交、评分历史 | 可选 `status`、`dateFrom`、`dateTo`、分页 | 任务状态、归属快照、提交版本和评分结果 |
| `GET` | `/api/v1/employees/{id}/portrait/exams` | 同上 | 考试计划及历次作答 | 可选 `dateFrom`、`dateTo`、分页 | 包含未参加计划；未发布分数字段按 `exam:manage` 控制 |
| `GET` | `/api/v1/employees/{id}/portrait/evaluations` | 同上 | 画像评价版本（月度与季度共用，默认月度）。月度行读 `score_summary(summary_type='MONTH')`，季度行读 `summary_type='QUARTER'` 与季度快照 | `type=MONTH\|QUARTER`（默认 `MONTH`）、可选 `dateFrom`、`dateTo`、分页 | 正式结果；有 `evaluation:manage` 时包含草稿和缺项。每行含 `type`、`period`（`2026-10` 或 `2026-Q4`）、`version`、`status`（`DRAFT`=未发布 / `PUBLISHED` / `SUPERSEDED`）、九维分数列、`finalScore`、`missingItems`、`componentSnapshot`（月度）、`quarterSnapshot`（季度，含 `components` 与季度加扣分）、`performanceGrade`、`performanceVersion`、`performancePending`。等级按 `type` 读对应结算表：月度读 `monthly_performance_member`，季度读 `quarterly_performance_member`；未发布期间对本人不可见（返回空页），管理端可见并标为未发布 |
| `GET` | `/api/v1/employees/{id}/portrait/stations` | 同上 | 当前服务站和已生效调站经历 | 路径 `id` | 当前归属、已审批调站记录 |
| `GET` | `/api/v1/employees/{id}/portrait/locations` | 同上 | 最新位置报备和历史 | 可选 `dateFrom`、`dateTo`、分页 | 最新报备及按实际变动时间排列的历史 |
| `GET` | `/api/v1/employees/{id}/portrait/timeline` | 同上 | 成长事件时间线 | 可选 `type`、`dateFrom`、`dateTo`、分页 | 入职、签到、任务、考试、评价、调站及位置事件 |

画像接口均为只读查询。日期筛选口径分别为场次开始/最近阅读、任务截止、考试开始、评价生成、位置实际变动和事件实际发生时间；默认页大小 20，上限 100。概览统计始终基于完整业务记录，不从当前明细分页反推。`EMPLOYEE` 可调用同一组接口查看本人画像，数据范围固定为 `SELF`（仅限本人档案）。

概览中的考试名次与练习趋势口径：

- `examTrend[].rank`、`examTrend[].participants` 为同一场考试、同一板块内全部已发布成绩的聚合结果：板块取考生当前所属板块（`employee.business_unit_id`），城轨与机动车考试内容不同，不跨板块混排；板块内先按该场满分折算为百分制，再按降序排名，同分并列同名次、后续名次占位（1,2,2,4）；未发布、未评分（非 `GRADED`）成绩不参与；板块为空的考生归入同一个“未分配板块”组内排名。在线考试与历史导入成绩（按考生取最好一次折算值）口径一致。接口只返回本人名次与参考人数，不返回任何其他员工的分数，也不提供切换人员的入口。
- `practiceTrend` 为最近十次已提交的每日练习，按练习日期正序；`maxValue` 取该场次生成时记录的逐题得分之和，`totalScore` 与 `maxValue` 同口径，不受计划后续改分影响。

## 人员目录与导入

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/employee-directory` | `employee:read`，按数据范围过滤 | 统一人员台账分页查询 | `page`、`size`、`keyword`、`batchId`、`classId`、`classPositionId`、`businessUnitId`、`stationId`、`mentorId`、`skillMentorId`、`education`、`status` | 分页人员目录，包含性别、班级、班级职务、证件照令牌、所属板块、双导师、完整档案字段、已生效调站次数和最近调站时间 |
| `GET` | `/api/v1/employee-directory/summary` | `employee:read`，按数据范围过滤 | 人员工作台管理概览 | 除 `status`、分页外的目录筛选参数 | 权限范围内人员总数、在职/停用人数、已分配站点人数和双导师完整人数 |
| `GET` | `/api/v1/employee-directory/export` | `employee:export`，按数据范围过滤 | 导出人员目录 Excel | 同目录筛选参数 | Excel 文件 |
| `GET` | `/api/v1/imports/employees/template` | `employee:write` | 下载员工导入模板 | 无 | Excel 文件 |
| `POST` | `/api/v1/imports/employees` | `employee:write` | 导入员工 | `multipart/form-data` 字段 `file` | `imported`、`inserted`、`updated`、`unchanged`、`errors`、`createdAccounts` |

人员导入要求工号全系统唯一。工号和姓名同时匹配才更新既有档案，未登记工号按新增处理。同工号异名或文件内重复工号会返回 Excel 行号并拒绝整批写入。新增人员的空白状态默认为在职。更新时，缺少的列和留空的状态保留原值，其他空白单元格清空对应字段。`createdAccounts` 返回新增人员的 `employeeNo`、`name`、`username`。

导入员工采用整批校验；如存在错误，返回 `imported=0` 和行级错误，不写入任何员工。模板列顺序为工号、姓名、性别、批次、班级、班级职务、所属板块等字段；性别仅允许“男”或“女”，班级职务必须匹配已启用的 `CLASS_POSITION` 字典值。

## 服务站变更申请

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `POST` | `/api/v1/station-change-requests` | 角色 `EMPLOYEE` | 申请变更本人服务站 | `stationId` | 申请 ID |
| `GET` | `/api/v1/station-change-requests?mine=true` | 角色 `EMPLOYEE` | 查询本人申请记录 | 无 | 申请列表 |
| `GET` | `/api/v1/station-change-requests` | `master:manage` | 查询待审或历史申请 | 可选 `status`、`keyword`、`stationId`、`dateFrom`、`dateTo` | 申请列表，包含人员归属、双导师、等待时长和历史调站次数 |
| `GET` | `/api/v1/station-change-requests/summary` | `master:manage` | 查询审批工作量概览 | 无 | 总申请、待审批、今日通过、今日拒绝、待办平均等待小时数 |
| `PUT` | `/api/v1/station-change-requests/{id}/approve` | `master:manage` | 审批通过并更新员工服务站 | 可选 `comment` | 空 |
| `PUT` | `/api/v1/station-change-requests/{id}/reject` | `master:manage` | 拒绝申请 | 必填 `comment` | 空 |
| `GET` | `/api/v1/station-change-requests/employee/{employeeId}` | `employee:read`，按数据范围过滤 | 查询员工已生效的调站历史 | 路径 `employeeId` | 按审批生效时间倒序的历史列表，包含原服务站、目标服务站、审批人和生效时间 |

员工同一时间只能有一条待审批申请；目标服务站必须存在、启用且不同于当前服务站。审批通过时会再次校验员工仍在职、目标站仍启用，并核对员工当前服务站与提交申请时一致，防止过期申请覆盖新的人员归属。拒绝申请必须填写可反馈给员工的原因。

## 位置报备与人员流动

位置报备用于记录员工临时外出、出差、客户现场支持等实际地点变化，不改变人员档案中的归属服务站，也不进入调站审批流程。

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `POST` | `/api/v1/location-reports` | 角色 `EMPLOYEE` | 报备本人位置变化 | `location`、`reason`、`occurredAt`、可选 `expectedReturnAt` | 报备记录 ID |
| `GET` | `/api/v1/location-reports/mine` | 角色 `EMPLOYEE` | 查询本人当前位置和最近 100 条报备 | 无 | 员工、归属站点、当前位置和历史记录 |
| `GET` | `/api/v1/location-reports` | `employee:read`，非 `EMPLOYEE`，按数据范围过滤 | 分页查询人员流动 | `page`、`size`、`keyword`、`location`、`currentOnly`、`dateFrom`、`dateTo` | 分页流动记录；包含人员、组织、导师和是否当前位置 |
| `GET` | `/api/v1/location-reports/summary` | `employee:read`，非 `EMPLOYEE`，按数据范围过滤 | 查询流动看板指标 | 无 | 总报备数、已跟踪人数、今日和近 7 日报备数 |
| `GET` | `/api/v1/location-reports/employee/{employeeId}` | `employee:read`，非 `EMPLOYEE`，按数据范围校验 | 查询单个人员流动轨迹 | 路径 `employeeId` | 按变动时间倒序的完整报备记录 |

首次报备的起点取员工当前归属服务站，后续起点由上一条报备的目标位置自动推导。变动时间不能晚于当前时间，也不能早于上一条报备；预计返回时间如填写，必须晚于变动时间。原因当前为自由文本。提交动作写入审计日志。

## 基础数据

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/batches` | 登录 | 查询培养批次 | 无 | 批次列表 |
| `POST` | `/api/v1/batches` | `master:manage` | 创建培养批次 | `name` | 批次 ID |
| `GET` | `/api/v1/stations` | 登录 | 查询服务站 | 无 | 服务站列表 |
| `POST` | `/api/v1/stations` | `master:manage` | 创建服务站 | `name` | 服务站 ID |
| `GET` | `/api/v1/business-units` | 登录 | 查询所属板块 | 无 | 板块列表 |
| `POST` | `/api/v1/business-units` | `master:manage` | 创建所属板块 | `name` | 板块 ID |
| `GET` | `/api/v1/mentors` | `employee:read` | 查询启用导师账号 | 无 | `id`、`display_name` |

## 课程与签到

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/courses` | 登录，员工仅看已安排课程 | 查询课程 | 可选 `keyword`、`includeDisabled` | 课程、场次、课件和安排数量 |
| `GET` | `/api/v1/courses/summary` | `course:manage` | 查询课程库统计 | 无 | 课程、场次、课件和安排统计 |
| `POST` | `/api/v1/courses` | `course:manage` | 创建课程 | `name`、`description` | 课程 ID |
| `PUT` | `/api/v1/courses/{id}` | `course:manage` | 编辑课程 | `name`、`description` | 空 |
| `PUT` | `/api/v1/courses/{id}/enabled` | `course:manage` | 启停课程 | `enabled` | 空 |
| `DELETE` | `/api/v1/courses/{id}` | `course:manage` | 删除从未开设场次且无课件的课程 | 路径 `id` | 空 |
| `GET` | `/api/v1/courses/{id}/materials` | 课程管理员或已安排课程数据范围 | 查询课程课件 | 路径 `id` | 课件列表 |
| `POST` | `/api/v1/courses/{id}/materials` | `course:manage` | 上传课程课件 | `multipart/form-data` 字段 `file` | 课件 ID |
| `POST` | `/api/v1/courses/{id}/materials/upload-ticket` | `course:manage` | 为课件原件申请 OSS 直传票据 | `originalName`、`contentType`、`size` | 上传票据 |
| `POST` | `/api/v1/courses/{id}/materials/upload-complete/{ticketId}` | `course:manage` | 校验 OSS 对象并创建课件记录 | 路径参数 | 课件 ID |
| `GET` | `/api/v1/course-materials/{id}` | 登录 | 已停用的原文件接口 | 任意 | `403`，不提供原文件预览或下载 |
| `DELETE` | `/api/v1/course-materials/{id}` | `course:manage` | 删除课程课件 | 路径 `id` | 空 |
| `GET` | `/api/v1/course-materials/learning` | 角色 `EMPLOYEE` | 查询本人可学习课件 | 无 | 课件及 `learned`，不含次数和时长 |
| `GET` | `/api/v1/course-materials/manage` | `course:manage` | 查询管理端课件学习概览 | 无 | 每个课件应学习、已学习、未学习人数 |
| `GET` | `/api/v1/course-materials/manage/{id}/learners` | `course:manage` | 查询课件员工学习明细 | 路径 `id` | 是否学习、学习次数、累计秒数 |
| `POST` | `/api/v1/course-materials/{id}/preview-sessions` | 课程管理员或已安排员工 | 开始安全预览 | 路径 `id` | `sessionId`、`pageCount` |
| `GET` | `/api/v1/course-materials/{id}/preview-sessions/{sessionId}/pages/{page}` | 会话所属账号 | 读取带账号水印的课件页 | 路径参数 | `image/png`，`no-store` |
| `POST` | `/api/v1/course-materials/{id}/preview-sessions/{sessionId}/heartbeat` | 会话所属账号 | 上报持续学习 | 路径参数 | 空 |
| `POST` | `/api/v1/course-materials/{id}/preview-sessions/{sessionId}/close` | 会话所属账号 | 结束学习会话 | 路径参数 | 空 |
| `GET` | `/api/v1/sessions` | 登录，按数据范围过滤 | 查询课程场次 | 可选 `courseId`、`keyword` | 场次及人员/签到数量 |
| `GET` | `/api/v1/sessions/summary` | `course:manage` | 查询场次统计 | 无 | 场次、安排和签到统计 |
| `POST` | `/api/v1/sessions` | `course:manage` | 创建课程场次 | `courseId`、`title`、`location`、`hours`、`startsAt`、`endsAt`、`checkinStartsAt`、`checkinEndsAt` | `id`、`checkinCode` |
| `PUT` | `/api/v1/sessions/{id}` | `course:manage` | 编辑课程场次 | 同创建场次 | 空 |
| `DELETE` | `/api/v1/sessions/{id}` | `course:manage` | 删除无签到历史的场次 | 路径 `id` | 空 |
| `GET` | `/api/v1/sessions/{id}/enrollments` | `course:manage` | 查询场次人员安排 | 路径 `id` | 安排及签到状态 |
| `POST` | `/api/v1/sessions/{id}/enroll` | `course:manage` | 安排员工参加场次 | `employeeIds` | 新增安排数量 |
| `DELETE` | `/api/v1/sessions/{id}/enrollments/{employeeId}` | `course:manage` | 移除尚未签到的人员安排 | 路径参数 | 空 |
| `POST` | `/api/v1/attendance/checkin` | 角色 `EMPLOYEE` | 员工签到 | `code`，6 位数字 | 空 |
| `POST` | `/api/v1/attendance/manual` | `attendance:manage` | 签到补录 | `sessionId`、`employeeId`、`remark` | 空 |
| `GET` | `/api/v1/attendance` | 登录，按数据范围过滤 | 查询签到记录 | 可选员工、课程、场次、来源、日期和关键词 | 签到列表 |
| `GET` | `/api/v1/attendance/summary` | 登录，按数据范围过滤 | 查询签到统计 | 无 | 总数、今日、自助和补录数量 |
| `GET` | `/api/v1/imports/attendance/template` | `attendance:manage` | 下载签到导入模板 | 无 | Excel 文件 |
| `POST` | `/api/v1/imports/attendance` | `attendance:manage` | 导入签到记录 | `multipart/form-data` 字段 `file` | `imported`、`errors` |

签到导入要求场次 ID 和员工工号。员工姓名可选，填写时须与台账一致。工号无法唯一定位人员或姓名不符时，整批不写入并返回行错误。

场次结束时间必须晚于开始时间，签到结束时间必须晚于签到开始时间。员工签到要求当前时间在签到窗口内、本人已被安排到该场次，且同一场次不可重复签到。人工补录会自动补齐场次人员安排并保留补录来源。已产生签到历史的场次和人员安排不可删除。

课程课件归属于课程而非单个场次，因此同一课程的后续场次可直接复用。单个课件不超过 50MB，支持 DOC/DOCX、PDF、PPT/PPTX、OFD、PNG、JPG/JPEG；上传完成后会校验 PDF、OOXML/OFD ZIP 包、OLE 或图片的真实文件结构，不能只靠修改扩展名绕过。预览会话按当前账号鉴权，员工页面水印使用员工姓名和工号；服务端通过 LibreOffice、OFDRW、PDFBox 或 ImageIO 统一输出带水印 PNG，不向前端返回原文件。单个课件最多 500 页，Office 加密文件和损坏文件无法预览。学习时长由 30 秒心跳累计，单次累计增量上限 60 秒。

## 任务下发与任务跟踪

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/tasks` | 登录，按数据范围过滤 | 查询任务 | 无 | 任务列表 |
| `POST` | `/api/v1/tasks` | `task:manage` | 创建任务 | `title`、`description`、`requirements`、`deadline` | 任务 ID |
| `GET` | `/api/v1/tasks/{id}` | 登录，按数据范围过滤 | 查询任务详情 | 路径 `id` | 任务完整内容 |
| `PUT` | `/api/v1/tasks/{id}` | `task:manage` | 编辑任务完整内容 | `title`、`description`、`requirements`、`deadline` | 空 |
| `POST` | `/api/v1/assignments/assign` | `task:manage` | 分配任务 | `taskId`，以及 `batchIds`、`classIds`、`classPositionIds`、`businessUnitIds`、`stationIds` 至少一类 | 新增分配数量 |
| `POST` | `/api/v1/tasks/dispatch-manual/preview` | `task:manage` | 预览临时任务下发及评分范围覆盖 | 与正式下发相同 | 目标人数、各范围覆盖、未覆盖及重叠员工 |
| `POST` | `/api/v1/tasks/dispatch-manual` | `task:manage` | 手动创建并下发任务 | `title`、`description`、`requirements`、`deadline`、可选 `reviewerScopes`，以及可组合的 `batchIds`、`classIds`、`classPositionIds`、`businessUnitIds`、`stationIds`；旧 `reviewerIds` 兼容统一评分人 | `taskId`、`assignedEmployees` |
| `GET` | `/api/v1/tasks/{id}/progress` | 登录，按数据范围过滤 | 查询任务对应员工的完成情况 | 路径 `id` | 下发日期、提交日期、状态、评分、最新提交 ID 和附件数量 |
| `GET` | `/api/v1/tasks/{id}/progress/export` | 登录，按数据范围过滤 | 导出任务提交情况 | 路径 `id` | Excel，包含员工、时间、状态、评分、提交版本、附件数量和审核意见 |
| `GET` | `/api/v1/tasks/{id}/submissions/archive` | 登录，按数据范围过滤 | 打包导出任务全部员工提交文件 | 路径 `id` | ZIP，按“员工姓名（工号）/提交版本”分目录保存说明与附件 |
| `GET` | `/api/v1/tasks/{id}/attachments` | 登录，按数据范围过滤 | 查询已下发任务附件 | 路径 `id` | 附件列表 |
| `POST` | `/api/v1/tasks/{id}/attachments` | `task:manage` | 上传已下发或临时任务附件 | `multipart/form-data` 字段 `file` | 附件 ID |
| `POST` | `/api/v1/tasks/{id}/attachments/upload-ticket` | `task:manage` | 为任务附件申请 OSS 直传票据 | `originalName`、`contentType`、`size` | 上传票据 |
| `POST` | `/api/v1/tasks/{id}/attachments/upload-complete/{ticketId}` | `task:manage` | 校验 OSS 对象并创建任务附件 | 路径参数 | 附件 ID |
| `DELETE` | `/api/v1/tasks/{id}/attachments/{attachmentId}` | `task:manage` | 删除任务附件 | 路径参数 | 空 |
| `GET` | `/api/v1/task-attachments/{id}` | 登录，按任务数据范围过滤 | 预览或下载任务附件 | 可选 `inline` | 本地模式返回文件流；OSS 模式鉴权后 302 到 5 分钟签名 URL |
| `DELETE` | `/api/v1/tasks/{id}` | `task:manage` | 删除无提交记录的任务 | 路径 `id` | 空 |
| `GET` | `/api/v1/assignments` | 登录，按数据范围过滤 | 查询任务分配 | 可选 `status` | 分配列表 |
| `GET` | `/api/v1/assignments/pending-review` | `task:score` 且本人是评分人 | 兼容查询本人待评分任务 | 无 | 当前账号被分配且尚未评分的任务与最新提交信息 |
| `GET` | `/api/v1/assignments/{id}/submissions` | 登录，按任务员工范围校验 | 查询提交历史 | 路径 `id` | 提交版本和附件列表 |
| `POST` | `/api/v1/assignments/{id}/submission-files/upload-ticket` | 员工本人且任务可提交 | 为成果文件申请 OSS 直传票据 | `originalName`、`contentType`、`size` | 上传票据 |
| `POST` | `/api/v1/assignments/{id}/submissions/direct` | 员工本人且任务可提交 | 使用已上传票据提交或重提任务 | `content`、最多 5 个 `uploadTicketIds` | 提交 ID |
| `POST` | `/api/v1/assignments/{id}/submissions` | 角色 `EMPLOYEE`，本人任务 | 提交任务成果 | `multipart/form-data` 字段 `content`、`files` | 提交 ID |
| `GET` | `/api/v1/files/{id}` | 登录；任务数据范围内人员、全局评分管理角色或该任务评分人 | 下载单个提交附件 | 路径 `id` | 本地模式返回文件流；OSS 模式鉴权后 302 到 5 分钟签名 URL |
| `GET` | `/api/v1/submissions/{id}/files/archive` | 登录，按任务员工范围校验 | 下载单名员工单次提交资料 | 路径 `id` | ZIP，包含提交说明与全部附件 |
| `POST` | `/api/v1/submissions/{id}/review` | `task:score` 且本人是评分人 | 旧审核兼容入口，统一调用任务评分服务 | `decision=APPROVE|RETURN`、`comment`、通过时必填整数 `score` | 空 |

`GET /api/v1/assignments` 返回的 `id` 是 `task_assignment.id`，用于提交和查询提交历史；同一响应中的 `task_id` 是 `challenge_task.id`，用于任务详情、任务附件和任务进度接口。前端不得将两者互换。

下发对象的五个数组字段均兼容旧版单值字段 `batchId`、`classId`、`classPositionId`、`businessUnitId`、`stationId`。

任务提交允许 `NOT_SUBMITTED`、`RETURNED` 与截止前的 `PENDING_REVIEW` 重新提交；首名评分人提交评分后禁止员工主动重提。系统维护最近一项未提交任务的截止时间定时器，在截止时间到达时立即将仍未提交的分配固化为 `OVERDUE` 并记 0 分，服务启动和任务变更后会自动重排该定时器。单次最多上传 5 个附件，文件扩展名限制为 `pdf`、`doc`、`docx`、`xls`、`xlsx`、`ppt`、`pptx`、`png`、`jpg`、`jpeg`、`zip`。

## 任务评分

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
|---|---|---|---|---|---|
| `GET` | `/api/v1/task-scoring/reviewer-options` | `task:manage` | 查询可选评分人 | 无 | 全部启用的非员工账号 |
| `GET` | `/api/v1/task-scoring/tasks` | `task:score` | 查询评分工作台 | 可选 `status`、`keyword` | 培训管理员/管理员/超级管理员返回全部任务，导师/服务站负责人只返回本人负责评分的任务 |
| `GET` | `/api/v1/task-scoring/tasks/{taskId}` | `task:score`，按评分任务范围校验 | 查询任务评分详情 | 路径 `taskId` | 评分人、员工提交、评分进度、任务附件和最终分数 |
| `GET` | `/api/v1/tasks/{taskId}/reviewer-scopes` | `task:score`，按范围可见性校验 | 查询任务评分范围 | 路径 `taskId` | 条件、评分人、覆盖人数、评分进度和锁定状态；普通评分人只返回本人范围 |
| `POST` | `/api/v1/tasks/{taskId}/reviewer-scopes/preview` | `task:manage` | 预览整套评分范围 | `scopes[].id/batchId/businessUnitId/classId/reviewerIds` | 各范围覆盖、未覆盖及重叠员工 |
| `PUT` | `/api/v1/tasks/{taskId}/reviewer-scopes` | `task:manage` | 整套保存任务评分范围 | `scopes[]` | 空；非空配置必须无重叠且全量覆盖，已开始评分的范围不可修改 |
| `PUT` | `/api/v1/tasks/{taskId}/reviewers` | `task:manage` | 兼容设置统一评分人 | `reviewerIds` | 仅可创建或更新单一“全部员工”范围；已有条件范围或锁定范围时返回 409 |
| `GET` | `/api/v1/task-scoring/submissions/{submissionId}` | `task:score`，按评分任务范围校验 | 查询单次提交评分详情 | 路径 `submissionId` | 成果说明、附件和逐评分人进度；本轮结束前隐藏他人分数与意见 |
| `POST` | `/api/v1/task-scoring/submissions/{submissionId}/reviews` | `task:score` 且本人是该任务评分人 | 提交本人评分 | `decision=APPROVE|RETURN`、`comment`、通过时必填整数 `score` | 空 |
| `POST` | `/api/v1/task-scoring/submissions/{submissionId}/reset` | `task:manage` | 重置该员工本轮全部评分 | 路径 `submissionId` | 空；对应截止月份月度评价已发布时禁止重置 |

任务可暂不配置评分人，也可配置一条“全部员工”范围或多条批次/板块/班级交集范围。非空配置要求任务下每名员工必须且只能命中一条范围；匹配使用任务下发时保存的归属快照，员工后续调班或换板块不会改变评分责任。范围出现首个正式评分后只锁定该范围，其他未开始范围仍可调整。任一评分人退回会立即结束该员工本轮并作废其他未完成评分；全部评分人通过后按整数分算术平均并四舍五入保留一位小数。历史 `task_reviewer` 数据迁移为“全部员工”范围，旧接口只保留安全兼容。培训管理员、管理员和超级管理员可查看全部范围，但只有员工所属范围的评分人可以评分；导师和服务站负责人只可查看本人范围及对应员工。

## 综合评价

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/evaluation/overview` | `evaluation:view`，按数据范围过滤 | 查询指定月份评价工作台指标与跨模块待办 | `month` | 方案覆盖、汇总状态、人工评分/任务审核/遗留考试阅卷和待自动下发数量 |
| `GET` | `/api/v1/evaluation/assignments` | `evaluation:manage` | 查询月份人工评分任务与提交进度 | `month`；可选 `component`、`status`、`reviewerId`、`keyword` | 任务、当前评分人、过程平均分、正式平均分和状态 |
| `GET` | `/api/v1/evaluation/assignments/overview` | `evaluation:manage` | 查询各人工评分任务类型的配置概览 | `month` | 员工/任务数、覆盖数、未分配/进行中/完成数、范围规则和评分人数 |
| `GET` | `/api/v1/evaluation/assignments/scope-rules` | `evaluation:manage` | 查询某任务类型的人员范围规则 | `month`、`component=MENTOR|STATION|TRAINING` | 全员/批次/板块规则、评分人及实际覆盖人数和任务数 |
| `PUT` | `/api/v1/evaluation/assignments/scope-rules` | `evaluation:manage` | 新增或更新人员范围评分人配置并自动重算员工任务 | `month`、`component`、`targetType=ALL|BATCH|BUSINESS_UNIT`、非全员时 `targetId`、`reviewerIds`、可选 `dueAt`、`note` | 范围规则 ID |
| `DELETE` | `/api/v1/evaluation/assignments/scope-rules/{id}` | `evaluation:manage` | 删除人员范围规则并自动重算员工任务 | 路径 `id` | 空 |
| `GET` | `/api/v1/evaluation/assignments/{id}` | `evaluation:manage` | 查询评分任务详情 | 路径 `id` | 员工、批次、板块、评分人来源及个人提交；详情只读 |
| `GET` | `/api/v1/evaluation/assignments/reviewers` | `evaluation:manage` | 查询评分项可选评分人 | `component=MENTOR|STATION|TRAINING` | 对应角色的启用账号 |
| `GET` | `/api/v1/evaluation/assignments/mine` | `evaluation:submit` | 查询明确分配给当前账号的评分任务 | `month`；可选 `component`、`status` | 本人任务及团队进度 |
| `POST` | `/api/v1/evaluation/assignments/generate` | `evaluation:manage` | 根据已发布方案生成月份人工评分任务 | `month`、可选 `dueAt` | 新增任务数；重复调用幂等 |
| `PUT` | `/api/v1/evaluation/assignments/reviewers` | `evaluation:manage` | 批量替换或追加月度评分人并更新任务设置 | `taskIds`、`reviewerIds`、`mode=REPLACE|ADD`、可选 `dueAt`、`note`；可选字段留空时保留原设置 | 空 |
| `GET` | `/api/v1/evaluation/assignments/exceptions` | `evaluation:manage` | 查询月度/季度评分任务例外清单；自动指派成功的任务默认不返回 | `period=MONTH|QUARTER`；月度传 `month`、季度传 `quarter`；`includeAll=false` 只看例外，`true` 返回全部任务 | `totalCount`、`exceptionCount`、`unassignedCount`、`conflictCount`、`items`（含 `exceptionType` 与原因） |
| `GET` | `/api/v1/evaluation/assignments/quarter/{id}` | `evaluation:manage` | 查询季度评分任务详情 | 路径 `id` | 季度任务、评分人、提交进度与状态 |
| `PUT` | `/api/v1/evaluation/assignments/quarter/reviewers` | `evaluation:manage` | 季度例外任务就地补人或换人 | `taskIds`、`reviewerIds`、`mode=REPLACE|ADD` | 空 |
| `POST` | `/api/v1/evaluation/assignments/generate-quarter` | `evaluation:manage` | 按已发布季度方案补齐季度评分任务并自动指派评分人 | `quarter=2026-Q1`、可选 `dueAt` | 新增任务数；重复调用幂等 |
| `GET` | `/api/v1/evaluation/period/candidates` | `evaluation:view`，按数据范围过滤 | 月度/季度共用评分面板的员工队列 | `period=MONTH|QUARTER`；月度传 `month`、季度传 `quarter`；可选 `classId`、`classPositionId`、`keyword`、`status` | 员工、完成进度、待办状态与预览分，口径与月度一致 |
| `GET` | `/api/v1/evaluation/period/detail` | `evaluation:view`，非 `EMPLOYEE`，按数据范围或评分任务指派校验 | 月度/季度共用评分面板的评分明细 | `employeeId`、`period`，以及 `month` 或 `quarter` | 统一结构的评分项、明细、加扣分与周期键 |
| `PUT` | `/api/v1/evaluation/period/components/{component}` | `evaluation:submit`，按角色与评分任务指派校验 | 月度/季度共用评分面板的评分提交 | `employeeId`、`period`、`month` 或 `quarter`、可选 `scopeId`、`score`、`comment` | 空；委派既有月度/季度提交逻辑，不改变算分口径 |
| `POST` | `/api/v1/evaluation/period/adjustments` | `evaluation:manage` | 月度/季度共用加扣分登记 | `employeeId`、`period`、`month` 或 `quarter`、`type`、`points`、`reason`、可选 `evidenceFileId`、可选 `categoryId` | 调整 ID |
| `GET` | `/api/v1/evaluation/templates` | `evaluation:view`（排除 `EMPLOYEE`） | 查询可复用评价模板（只读详情入口共用） | 无 | 模板规则、维护人和应用次数 |
| `GET` | `/api/v1/evaluation/templates/{id}` | `evaluation:view`（排除 `EMPLOYEE`） | 只读查询模板完整明细 | 路径 `id` | 周期类型、评分项/权重/满分、定性四维子权重（`qualitativeDimensions`）、维护人与应用次数；模板不返回考试场次、任务成果与推送角色 |
| `POST` | `/api/v1/evaluation/templates` | `evaluation:manage` | 新建评价模板（月度或季度）；周期专属字段不跨周期落库：月度模板忽略季度月份权重与季度加扣分上限（按 0 保存），季度模板忽略月度加扣分上限（按 0 保存）；模板固定为八维（`dimension_version=2`） | 名称、说明、`periodType=MONTH|QUARTER`、八维评分项启停/本项满分/综合权重（启用项合计 100%）、定性四维子权重（合计 100%）、站点汇总方式；**不再接收考试场次 / 任务成果 / 推送角色**（本场配置，见生成方案接口） | 模板 ID |
| `PUT` | `/api/v1/evaluation/templates/{id}` | `evaluation:manage` | 编辑评价模板，不回写已应用方案 | 同创建模板 | 空 |
| `POST` | `/api/v1/evaluation/templates/{id}/copy` | `evaluation:manage` | 复制为独立模板（含周期类型） | 路径 `id` | 新模板 ID |
| `DELETE` | `/api/v1/evaluation/templates/{id}` | `evaluation:manage` | 停止模板后续使用，保留已应用历史 | 路径 `id` | 空 |
| `POST` | `/api/v1/evaluation/templates/apply` | `evaluation:manage` | 生成方案（原「应用模板」）：模板只提供「启用哪些维度 + 维度权重 + 周期类型」，考试场次/任务成果/定性设置/加减分上限/板块/整场截止时刻都在这一步按本场配置并落到方案快照；`publish=true` 时立即发布并自动生成当期评价草稿与评分任务（幂等）；`dueAt` 是本次方案的整场截止时刻，模板本身不保存默认截止时间；`businessUnitId` 是本次方案所属板块（模板本身不绑定板块） | `templateId`、`batchId`、`effectiveMonth`、可选 `name`（方案名，≤128，允许重名）、可选 `publish=true`、可选 `dueAt=2026-03-20T18:00:00`（留空按本周期最后一天 23:59:59 兜底；不得早于本周期开始）、可选 `businessUnitId`（留空=不限板块；同一批次+同期间+同板块重复生成返回 409 中文提示，不同板块可各生成一次）、可选 `examSourceWeights`/`taskSourceWeights`（本场勾选的考试场次与任务成果，考试用 `sourceCode=PLAN:id|LEGACY:id`）、可选 `qualitativeDimensions`/`qualitativeRoles`/`qualitativeAdjustK`、可选 `bonusCap`/`deductionCap`/`quarterBonusCap`/`quarterDeductionCap`；季度模板另传 `effectiveQuarter=2026-Q1`，且 `effectiveMonth` 必须是该季度首月 | 方案 ID |
| `GET` | `/api/v1/evaluation/templates/apply-units` | `evaluation:manage` | 应用模板时的板块下拉：只返回该批次下实际有在职员工的 `business_unit`（含人数，按人数倒序） | `batchId` | `id`、`name`、`enabled`、`employees` |
| `GET` | `/api/v1/evaluation/source-options` | `evaluation:manage` | 查询可配置内部权重的任务和考试；考试合并在线考试计划（`status=PUBLISHED`）与历史导入考试（`active=true` 且导入批次已发布），每条带 `sourceCode`（`PLAN:id` / `LEGACY:id`）与 `monthBucket`（`1-3`/`4-6`/`7-9`/`10-12`） | 无 | `tasks`、`exams`、`examMonthBuckets` |
| `GET` | `/api/v1/evaluation/schemes` | `evaluation:view`（排除 `EMPLOYEE`） | 查询评分方案 | 可选 `batchId` | 方案列表 |
| `GET` | `/api/v1/evaluation/schemes/{id}` | `evaluation:view`（排除 `EMPLOYEE`） | 只读查询方案完整明细（已发布/历史方案不可编辑） | 路径 `id` | 周期类型、生效周期、版本、评分项/权重、加扣分上限、创建人、发布人、发布时间 |
| `POST` | `/api/v1/evaluation/schemes/{id}/draft` | `evaluation:manage` | 从已发布或已退役方案复制新草稿（含 `due_at`） | 路径 `id` | 新方案 ID |
| `PUT` | `/api/v1/evaluation/schemes/{id}/deadline` | `evaluation:manage` | 修改草稿方案的整场截止时刻；只影响之后新生成的评分任务，不追溯已生成任务与已发布结果；已发布/历史方案返回 400，需对具体评分任务走「调整时限／个人补评分」 | 路径 `id`；`dueAt=2026-03-20T18:00:00`（`null`=恢复按本周期最后一天 23:59:59 兜底；不得早于本周期开始） | 空 |
| `DELETE` | `/api/v1/evaluation/schemes/{id}` | `evaluation:manage` | 删除方案 | 路径 `id` | 空 |
| `POST` | `/api/v1/evaluation/schemes/{id}/publish` | `evaluation:manage` | 发布草稿方案，只替换同批次同周期类型的生效方案；`dimension_version<2` 的旧方案拒绝发布；发布后自动补齐当期草稿与评分任务：月度写入 `evaluation_rating_task`，季度写入 `evaluation_quarter_rating_task`，并按默认关系自动指派评分人（幂等） | 路径 `id` | 空 |
| `GET` | `/api/v1/evaluation/quarter/detail` | `evaluation:view`，按数据范围校验，`EMPLOYEE` 不可用 | 查询季度评价明细（分项、答辩、加减分） | `employeeId`、`quarter=2026-Q1` | 季度明细 |
| `PUT` | `/api/v1/evaluation/quarter/components/{component}` | `evaluation:submit`，按评分项角色限制（`MENTOR`：旧导师/技能导师/技管老师；`STATION_MANAGER`：站长；`TRAINING_ADMIN`：旧培训；`AREA_MANAGER`：区域经理） | 提交季度评分项；站点必须指定本季度实际站点；已生成季度评分任务时只有被指派（含就地补人）的评分人可提交；未生成任务时按关系推导，站长还必须本人负责该站点（管理员除外） | `employeeId`、`quarter`、可选 `scopeId`、`score`、`comment` | 空 |
| `POST` | `/api/v1/evaluation/quarter/adjustments` | `evaluation:manage` | 登记季度加扣分（写入 `period_type='QUARTER'` 流水） | `employeeId`、`quarter`、`type`、`points`、`reason`、可选 `evidenceFileId`、可选 `categoryId` | 调整 ID |
| `GET` | `/api/v1/evaluation/monthly/detail` | `evaluation:view`，非 `EMPLOYEE`，按数据范围校验 | 查询月度评分明细 | `employeeId`、`month` | 月度明细 |
| `GET` | `/api/v1/evaluation/monthly/candidates` | `evaluation:view`，按数据范围及当月历史站点过滤 | 查询月度评价员工队列 | `month`；可选 `keyword`、`status` | 员工、完成进度、待办状态和预览分 |
| `PUT` | `/api/v1/evaluation/monthly/components/{component}` | `evaluation:submit`，按评分项角色限制（`MENTOR`：旧导师/技能导师/技管老师；`STATION_MANAGER`：站长；`TRAINING_ADMIN`：旧培训；`AREA_MANAGER`：区域经理） | 提交指定评分项；站点评价必须指定当月实际站点；八维的技能导师/技管老师还需与员工档案对应字段一致 | `employeeId`、`month`、可选 `scopeId`、`score`、`comment` | 空 |
| `PUT` | `/api/v1/evaluation/monthly/station-weights` | `ADMIN` 或 `SUPER_ADMIN` | 手动设置员工当月各站点权重 | `employeeId`、`month`、`stations[{stationId,weight}]`，合计 100% | 空 |
| `DELETE` | `/api/v1/evaluation/monthly/station-weights` | `ADMIN` 或 `SUPER_ADMIN` | 恢复模板定义的自动站点权重 | `employeeId`、`month` | 空 |
| `POST` | `/api/v1/evaluation/monthly` | `evaluation:submit`，按角色推导评分项 | 兼容旧客户端的月度评价提交 | `employeeId`、`month`、`score`、`comment` | 空 |
| `PUT` | `/api/v1/evaluation/monthly/overrides/{component}` | `ADMIN` 或 `SUPER_ADMIN` | 覆盖评分项 | `employeeId`、`month`、`score`、`reason` | 空 |
| `DELETE` | `/api/v1/evaluation/monthly/overrides/{component}` | `ADMIN` 或 `SUPER_ADMIN` | 删除评分项覆盖 | `employeeId`、`month` | 空 |
| `GET` | `/api/v1/evaluation/monthly` | `evaluation:view`，按数据范围过滤 | 查询月度评价记录 | `employeeId` | 月评列表 |
| `POST` | `/api/v1/evaluation/adjustments` | `evaluation:manage` | 新增加扣分（按月度流水，兼容旧入口） | `employeeId`、`month`、`type=BONUS|DEDUCTION`、`points`、`reason`、`evidenceFileId`、可选 `categoryId` | 调整 ID |
| `POST` | `/api/v1/evaluation/summaries/generate-month` | `evaluation:manage` | 生成月度汇总 | `month` | 生成数量 |
| `POST` | `/api/v1/evaluation/summaries/generate-quarter` | `evaluation:manage` | 按已发布季度方案生成季度汇总草稿 | `year`、`quarter` | 生成数量 |
| `GET` | `/api/v1/evaluation/summaries` | `evaluation:view`，按数据范围过滤 | 查询月度与季度汇总 | `employeeId` | 汇总列表（`summary_type=MONTH/QUARTER`） |
| `GET` | `/api/v1/evaluation/summaries/roster` | `evaluation:view`，排除 `EMPLOYEE`，按当前账号数据范围过滤 | 结果中心「按场次浏览」：返回该周期范围内全部在职员工的最新结果，未生成汇总记 `NOT_STARTED`；只读，不改算分与已发布数据 | `period=MONTH|QUARTER`，季度传 `quarter=2026-Q4`，月度传 `month=2026-12`；可选 `batchId`、`businessUnitId`、`classId`、`keyword`（姓名/工号） | 员工列表，按工号升序：`employeeId`、`employeeNo`、`employeeName`、`batchName`、`businessUnitName`、`className`、`summaryId`、`version`、`status=NOT_STARTED|DRAFT|PUBLISHED|SUPERSEDED`、`finalScore`、`grade`、`missingItems`、`waived`、`waiverReason`、`waiverScore`、`components[{code,enabled,weight,fullScore,sourceScore,effectiveScore,overrideScore,weightedScore}]` |
| `PUT` | `/api/v1/evaluation/summaries/{id}/waiver` | `evaluation:manage`（管理员 / 培训管理员，另需数据范围内员工） | 缺项豁免：为草稿写入豁免原因与人工核定总分（`final_score` 同步为核定分）；核定后结果页、绩效预览与 `/publish` 立即放行。无缺项返回 400「无缺项的成绩请通过分项评分调整」；缺 `DEFENSE` 返回 400 要求先发布答辩成绩 | `reason`（≤1000 字）、`score`（0~100，两位小数） | `id`、`status`、`final_score`、`missing_items`、`waiver_reason`、`waiver_score` |
| `POST` | `/api/v1/evaluation/summaries/{id}/publish` | `evaluation:manage` | 发布月度或季度汇总，并在同一事务里结算该批次该期间的 A/B/C 等级（全员不齐则连同成绩整批回滚）。缺项时要求「豁免原因 + 人工核定总分」齐备（可先调豁免端点，也可在请求里带 `waiverReason`+`overrideScore`），否则 400「存在缺失评分，必须填写豁免原因和人工核定总分」；缺 `DEFENSE` 一律拒绝 | 可选 `waiverReason`、`overrideScore`（留空表示沿用已核定的豁免结果）、`scoreOnly`、`scoreOnlyReason` | 空 |
| `POST` | `/api/v1/evaluation/summaries/{id}/reopen` | `ADMIN` 或 `SUPER_ADMIN` | 重开已发布月度或季度汇总 | `reason` | 新汇总 ID |
| `POST` | `/api/v1/evaluation/summaries/publish-batch` | `evaluation:manage`，排除 `EMPLOYEE`，按当前账号数据范围过滤 | 结果中心「一键发布」：按 `/summaries/roster` 的同一批筛选条件，一次发布范围内全部草稿。逐人复用单份发布的完整链路（重算、版本、修订组、缺项豁免、答辩缺项、ABC 绩效），**整批一个事务**：只要有一人不可发布就整批回滚，返回 400 与逐条清单「以下 N 人不可发布，本批次整批未发布：」+ 每行「序号. 姓名（工号）：原因」；已发布的人跳过、不算失败。成绩全部落地后按批次结算 A/B/C，任一批次不齐则等级与成绩一起回滚 | `period=MONTH\|QUARTER`，季度传 `quarter`、月度传 `month`；可选 `batchId`、`businessUnitId`、`classId`、`keyword`、`scoreOnly`、`scoreOnlyReason` | `published`（本次发布数）、`skipped`（已发布跳过数）、`notStarted`（未生成草稿数）、`gradeSettlements[]`（`groupId`/`periodType`/`period`/`participantCount`/`targets`/`actual`/`tieExpanded`） |
| `POST` | `/api/v1/evaluation/summaries/backfill-grades` | `ADMIN` 或 `SUPER_ADMIN`，排除 `EMPLOYEE` | 历史期间「补算等级」：给「已发布但没有等级」的指定期间补 A/B/C，按「培养批次 + 期间」整批结算，任一人本期成绩未发布即整批不补算，不自动回填 | `period=MONTH\|QUARTER`，季度传 `quarter`、月度传 `month`；可选 `batchId` | `backfilled`（补算批次数）、`gradeSettlements[]`（结构同上） |
| `GET` | `/api/v1/evaluation/summaries/roster/export` | `evaluation:manage`（管理员 / 培训管理员），排除 `EMPLOYEE`，按当前账号数据范围过滤 | 结果中心「按场次浏览」导出 Excel，筛选条件与 `/summaries/roster` 完全一致；只读，不改算分与已发布数据 | 同 `/summaries/roster`：`period`、`month` 或 `quarter`，可选 `batchId`、`businessUnitId`、`classId`、`keyword` | `.xlsx` 文件流，列顺序见下方「评价结果导出列」 |

> 自动化说明：发布评分方案（含 `templates/apply` 的 `publish=true`）会自动补齐当期评价草稿与评分任务：月度写入 `evaluation_rating_task`，季度写入 `evaluation_quarter_rating_task`，并按默认关系自动指派评分人。每月 1 日定时任务也会补上月草稿/任务并预生成当月任务。首次提交评分时若没有草稿会自动补建。以上流程均幂等：重复触发不会产生重复草稿、任务或评分人。

#### 整场统一截止时间（V81）

评分任务的截止时间按「整场」口径生成，同一方案同一期生成的**全部**评分任务（含定性评价）共用一个 `due_at`：

1. 优先级：接口显式传入的截止时刻（如日历窗口「调整时限」）> 方案 `score_scheme.due_at` > 本周期最后一天 `23:59:59` 兜底。
2. `due_at` 是**具体年月日时分**（如 `2026-03-20T18:00:00`），不再接受「当月第 N 日 / 季末月第 N 日」这类相对语义；校验只要求不早于本周期开始。
3. `due_at=NULL`：月度按当月最后一天、季度按季末月最后一天 `23:59:59` 兜底；历史方案不回填，行为逐字不变。
4. 截止时间只挂在方案上：模板不保存默认截止时间，只在 `templates/apply` 时传 `dueAt`；草稿方案可用 `PUT /schemes/{id}/deadline` 改。
5. 只影响新任务：`due_at` 变化不追溯更新已生成任务的 `due_at`，也不触发重算；已发布方案要延后只能对具体评分任务「调整时限／个人补评分」。
6. `score_scheme.due_day` 停止读写（保留列不 DROP，历史值不参与任何计算）；定性评价私有截止日 `evaluation_template.qualitative_due_day` 与 `score_scheme.qualitative_due_day` 同样废弃。
7. 方案 `due_at` **已过期**（早于当前时刻）时不再静默沿用：
   - **自动生成**（发布方案联动、每月 1 日定时任务）回落到该周期最后一天 `23:59:59`，并在 `operation_log` 写一条 `action='DUE_AT_EXPIRED_FALLBACK'`、`target_type='SCORE_SCHEME'`、`target_id=<方案 id>` 的告警，`detail` 写明原截止时刻、回落时刻与处理建议；同一份方案同一周期一次生成只写一条。
   - **手动生成**（`generate` / `generate-quarter` / 汇总生成）直接返回 400「方案截止时间 {原时刻} 已过期，请先重设整场截止时间后再生成」，不产生任何任务。
   - 接口显式传入截止时刻时不参与过期判定，按操作人指定值生成。

#### 模板与方案职责拆分（V84 `score_scheme.name`）

| 内容 | 模板 `evaluation_template*` | 方案 `score_scheme*`（生成方案时确定） |
| --- | --- | --- |
| 名称、周期类型（MONTH / QUARTER）、启用哪些维度 + 维度权重 | 是 | 快照复制 |
| 定性四维子权重 | 是（作为生成方案时的默认值，可在生成时调整） | 是（`score_scheme_qualitative_dimension`） |
| 具体考试场次 / 任务成果 | 否（模板不接收、不保存、不返回） | 是（按本场选择，`score_scheme_source_weight`） |
| 定性推送角色 / 调整系数 k / 画像标签能力 | 否 | 是（`score_scheme_qualitative_role` + `score_scheme.qualitative_adjust_k`） |
| 加减分上限、板块、整场截止时刻 | 否 | 是（`score_scheme.*` / `business_unit_id` / `due_at`） |

- 「应用模板」前端改称「生成方案」，可给方案命名（如「2026届新员工城轨板块2026年第四季度评价方案」）。
- `score_scheme.name` 只用于展示与检索，**允许重名**（同批次同期间同板块的重复生成仍由 409 拦截，跨板块可同名）；老方案该列为 `NULL`，回显为「未命名方案」。
- 提交哪类就校验哪类：生成方案时前端按已启用维度分别提交本场配置（`examSourceWeights` / `taskSourceWeights` / `qualitativeDimensions` + `qualitativeRoles`），某一类传了却是空列表、而对应维度已启用时返回 400 中文提示（「请选择参与的考试场次…」/「请选择参与的任务成果…」/「请填写四维子权重与推送角色…」）；没传的类不做要求，也不产生缺项。
- 模板侧不做旧版兼容：评价模板在生产库从未实际使用，模板不再为老调用预填旧配置；模板侧遗留列/子表（`evaluation_template_source_weight`、`evaluation_template_qualitative_role`、模板加扣分上限/`qualitative_adjust_k`）停止读写但**不 DROP**（`evaluation_template_source_weight` 仍被考试删除引用检查使用）。方案侧与已发布快照结构、字段、算分口径一律不变。
- 兼容保留：一个本场配置都不传的生成调用（历史测试与脚本）跳过上述校验，不报错也不从模板拷贝明细；老方案仍可照常算分与发布。

#### 方案所属板块（V83 `score_scheme.business_unit_id`）

- 模板仍然只是规则，不绑定板块；板块在「生成方案」时按次指定，落到方案上。老方案该字段为空 = 不限板块，行为与改造前逐字不变，不回填。
- 方案匹配（`schemeFor` / 季度同口径）按「板块方案优先」：员工先取 `business_unit_id = 员工所属板块` 的方案，没有时才回退到 `business_unit_id IS NULL` 的历史方案。
- 唯一性：同一批次 + 同期间 + 同板块只允许生成一次（返回 409，中文提示；留空板块不做该校验，保持既有可重复生成行为）；发布只退役**同板块**的旧方案，不同板块各生成一次互不影响。
- 过滤落点：评价草稿与评分任务生成、评分候选、结果列表（`/evaluation/summaries/roster`）、导出（`exportRoster`）都按员工所属板块与方案板块对齐；结果/导出也可继续用 `businessUnitId` 参数显式过滤。定性评价的「板块均值」样本仍是员工所属 `business_unit`，方案限定板块时该样本自然就是该板块。

月度评分项包括 `EXAM`、`TASK`、`MENTOR`、`STATION`、`TRAINING`、`DEFENSE`；关闭项权重必须为零。答辩只从对应任务当前已发布成绩取分，不能通过月度录分或覆盖接口修改；启用但缺少正式成绩时禁止发布月评，零分有效。每项原始得分允许使用自己的满分口径（最高 `999.99`），计算时换算为百分比后再乘综合权重，因此启用项权重之和必须为 `100%`。人工评分任务未全部提交时返回 `averageScore` 供过程查看，但 `finalAverageScore` 为空；全部当前评分人提交后才返回正式平均分。已发布月度汇总会锁定对应月份，除管理员重开外不可继续修改。

### 八维评价维度（V70 / V71）

评价模块统一使用八维，模板、方案、算分、指派与展示都不再有六维分支；`evaluation_template` 与 `score_scheme` 保留 `dimension_version` 列（新数据固定写 `2`），仅用于标识与历史数据审计。`dimension_version=1` 的旧六维方案与历史汇总只保留只读快照：不会参与方案匹配、评分任务生成、加减分任务发布与重开重算；继续评分前必须用八维模板重新应用并发布方案。

| 顺序 | code | 维度 | 类型 | 评分人来源 | 聚合方式 |
| --- | --- | --- | --- | --- | --- |
| 1 | `EXAM` | 考试成绩 | 自动 | 方案勾选的考试场次（`score_scheme_source_weight`，`source_kind=PLAN|LEGACY`） | 按考试内部权重归一；勾选但缺考按 0 分 |
| 2 | `TASK` | 任务成果 | 自动 | 方案勾选的任务成果（`score_scheme_source_weight`，`source_kind=TASK`） | 按任务内部权重归一；勾选但未提交按 0 分 |
| 3 | `STATION` | 站长评价 | 人工 | 员工当期在站站点的 `STATION_MANAGER` | 按在站天数加权或主站 |
| 4 | `SKILL_MENTOR` | 技能导师评价 | 人工 | `employee.skill_mentor_user_id`（账号需 `MENTOR` 角色） | 单人评分，任务可显式改派 |
| 5 | `TECH_MANAGER` | 技管老师评价 | 人工 | `employee.mentor_user_id`（账号需 `MENTOR` 角色） | 单人评分，任务可显式改派 |
| 6 | `AREA_MANAGER` | 区域经理评价 | 人工 | 管辖范围覆盖员工当期在站站点的 `AREA_MANAGER`（`area_manager_scope`） | 多人提交后取平均 |
| 7 | `CLASS_TEACHER` | 班主任评价 | 人工 | 员工 `employee.class_id` 对应班级绑定的培训管理员（`training_admin_class_scope`，账号需 `TRAINING_ADMIN` 角色） | 同一班级多位老师全部提交后取平均 |
| 8 | `DEFENSE` | 答辩成绩 | 自动 | 已发布答辩成绩 | 按满分折算 |

启用项权重必须合计 `100%`（含班主任评价）。旧 `MENTOR`（技术导师 + 技能导师平均）与 `TRAINING`（培训管理员平均）已下线：模板保存、人工核定与评分提交都不再接受这两个评分项。

### 考试维度取数口径（按勾选，不按月份）

- 取数只认方案快照 `score_scheme_source_weight` 里勾选的考试场次（`component_type='EXAM'`，`source_kind='PLAN'` 走 `exam_plan`，`'LEGACY'` 走 `legacy_exam`），**不再按 `score_month` / 期间过滤**：考试落在哪个月都算，只要被方案勾选。
- 没勾选的考试即使员工有成绩也不计入，也不会产生缺考，更不会作为「未配置来源」去均分剩余权重。
- 员工成绩仍按既有规则取：同一场多次作答取已发布成绩的最高分；历史导入只认已发布导入批次。
- 勾选的场次视为必须参加：考试已结束（`coalesce(exam_assignment.window_ends_at, exam_plan.ends_at)` 或 `legacy_exam.exam_date` 已过）仍无有效成绩时，该场按 `0` 分计入，明细 `status=ABSENT` 且 `note='缺考，按 0 分计入'`；考试未结束时该场是 `PENDING`（等待成绩），不会提前算 0。
- 维度启用但方案一场都没选：不静默算 0，`missing_items` 含 `EXAM`，明细组件带 `missingReason='方案未选择考试场次，考试成绩不计入综合分'`。
- 对历史结果的影响：已发布汇总读快照（`component_snapshot` / `quarter_snapshot`），分数不会因为本口径变化而改变；只有草稿（未发布）在重算时会按新口径变化。

### 任务成果维度取数口径（与考试一致：按勾选，不按月份）

- 取数只认方案快照里勾选的任务成果（`component_type='TASK'`、`source_kind='TASK'`），**不再按 `score_month` / `deadline` 落在周期过滤**：任务落在哪个月都算，只要被方案勾选。
- 没勾选的任务彻底不参与：既不取数、也不进明细，更不作为「未配置来源」去均分剩余权重（旧的兜底均分逻辑已删除）。勾选来源的权重按勾选合计归一为 100%。
- 勾选的任务视为必须完成：没有已通过审核的提交且任务 `deadline` 已过时，该任务按 `0` 分计入，明细 `status=ABSENT` 且 `note='未提交，按 0 分计入'`；`deadline` 未到则保持 `PENDING`，不提前算 0。
- 维度启用但方案一个任务都没选：`missing_items` 含 `TASK`，明细组件带 `missingReason='方案未选择任务成果，任务成绩不计入综合分'`，不静默算 0。
- 对历史结果的影响同考试：已发布读快照不变，草稿重算会按新口径变化。

班主任评价与培训管理员带班班级（V71）：

| 方法 | 路径 | 权限 | 说明 | 请求 | 响应 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/users/{id}/class-scope` | 用户运营身份管理（`user:ops:role:manage`）+ 账号可管理 | 查询某培训管理员已绑定的班级 | — | `{userId,classIds,classes}` |
| `PUT` | `/api/v1/users/{id}/class-scope` | 同上 | 整体替换绑定，传空数组即清空；账号必须已具备 `TRAINING_ADMIN` 角色 | `{classIds:[1,2]}` | 空 |
| `GET` | `/api/v1/users/class-scope?classId=` | 同上 | 班级维度查询：返回该班所有培训管理员（不传 `classId` 返回全部绑定） | — | `[{classId,className,userId,username,display_name,enabled}]` |

约束与联动：

- 关系表 `training_admin_class_scope(user_id, class_id)` 主键 `(user_id,class_id)`，支持一人带多个班、一个班多个培训管理员；班级取字典 `type_code='CLASS'`。
- 非培训管理员账号绑定返回 `400 仅具备培训管理员角色的账号可以绑定带班班级`；班级不存在返回 `400 所选班级不存在或不是有效班级`。
- 撤销账号的 `TRAINING_ADMIN` 角色时自动清除带班绑定；账号仍承担 `CLASS_TEACHER`/`TRAINING` 评分任务时先返回 `409` 要求先完成或转交。
- 账号列表新增 `class_scope_ids`、`class_scope_names`、`class_scope_count` 字段，便于在账号管理页查看已绑定班级。

历史数据规则：

- 已发布的历史 `score_summary` 快照保持不变，不重算、不改写。
- 若数据库中仍存在 `dimension_version<2` 的模板或方案：模板不可再应用（`400 该模板为旧六维口径…`），方案不可再发布（`400 该方案为旧六维口径…`），方案匹配查询会忽略它们（不会参与新的月度/季度算分）。
- 旧 `MENTOR`/`TRAINING` 列的写入值固定为关闭/0，仅作为历史快照列保留。

数据库迁移：`V70__eight_dimension_evaluation.sql`（八维字段与 `score_summary` 四项新分列）、`V71__training_admin_class_scope.sql`（培训管理员带班班级关系表），幂等由 Flyway 版本控制保证；模板/方案唯一键不变。

### 定性评价（第九维，V78–V79）

定性评价是模板里的可选维度，与考试成绩、任务成果、答辩成绩平级参与综合权重与 ABC 分级；它内部再分四个百分制打分项（`PROFESSIONAL` 专业技术 / `SITE_SERVICE` 现场服务 / `INNOVATION` 改善创新 / `HSE` 健康与安全管理，子权重合计 100%）。月度与季度同构，靠 `task_type=MONTH|QUARTER` 区分，两条链路各自独立打分、独立算分，互不复用。

| 方法 | 路径 | 权限 | 说明 | 请求 | 响应 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/evaluation/qualitative/task` | `evaluation:submit` | 定性打分页取数：任务、四维子权重、我这名评分人已填的分、是否可打标签 | `taskId`、`period=MONTH|QUARTER` | `taskId`、`period`、`employeeId/Name/No`、`dueAt`、`locked`、`taskStatus`、`reviewer`、`submittable`、`tagEnabled`、`dimensions[{dimensionCode,label,weight,score}]`、`availableTags[{tagItemId,tagKind,label}]`、`myTags`、`comment`、`totalScore`、`revision`、`submittedAt` |
| `PUT` | `/api/v1/evaluation/qualitative/task/scores` | `evaluation:submit` + 必须是该任务 `ACTIVE` 评分人 | 提交四维得分；四项必须齐全且 0~100，子权重在提交时快照进明细；截止前重复提交覆盖写并 `revision+1` | `taskId`、`period`、`scores[{dimensionCode,score}]`、可选 `comment` | `reviewId`、`totalScore`、`revision` |
| `PUT` | `/api/v1/evaluation/qualitative/task/tags` | `evaluation:submit` + 评分人 + 命中角色 `tag_enabled=true` + 已提交四维得分 | 打画像标签：正/反向各最多 5 个、正反不互斥、非必填，整体覆盖写；**只写标签，不改四维得分与综合分** | `taskId`、`period`、`tags[{tagKind=POSITIVE|NEGATIVE,tagItemId}]`（空数组=清空） | `reviewId`、`positive`、`negative`、`tags` |
| `GET` | `/api/v1/evaluation/qualitative/detail` | `evaluation:view`，排除 `EMPLOYEE`，按数据范围校验 | 定性明细：聚合口径 + 各评分人四维与标签。非 `evaluation:manage` 只返回本人那一条 | `employeeId`、`period`，以及 `month` 或 `quarter` | `rawScore`、`classAverage`、`sampleCount`、`submittedCount`、`requiredCount`、`adjustK`、`finalScore`、`reviewers[{reviewerName,totalScore,dimensions,tags,comment,revision}]` |
| `GET` | `/api/v1/evaluation/qualitative/portrait` | `employee:portrait:view` + 按数据范围校验 | 画像「综合评价」页的定性评价与标签，按周期倒序；数据范围 `SELF`（员工本人）只返回已发布周期 | `employeeId`、可选 `limit`（默认 6，上限 24） | `[{period,periodKey,published,adjustK,businessUnitName,rawScore,classAverage,finalScore,sampleCount,submittedCount,requiredCount,dimensions,positiveTags,negativeTags}]` |
| `GET`/`POST`/`PUT` | `/api/v1/evaluation/qualitative/tags`（`PUT /{id}`） | `evaluation:manage` | 维护两个标签字典（培训管理员可用，**不放开 `master:manage`**），只允许改这两个 `type_code` | `GET` 可选 `includeDisabled`；`POST {kind=POSITIVE|NEGATIVE,label,sortOrder,enabled}`；`PUT /{id} {label,sortOrder,enabled}` | `[{id,kind,label,sortOrder,enabled}]` / 新建 ID / 空 |

口径与联动：

- 存储：模板侧 `evaluation_template(*, qualitative_enabled/weight/max_score/adjust_k/due_day)` + `evaluation_template_qualitative_dimension` + `evaluation_template_qualitative_role(tag_enabled)`；运行侧 `score_scheme` 同名列 + `score_scheme_qualitative_dimension` + `score_scheme_qualitative_role`，明细写 `qualitative_review` / `qualitative_review_score` / `qualitative_review_tag`，汇总列 `score_summary.qualitative_score`。
- 算分：`raw` = 已提交评分人的四维加权总分平均（**只算交了的**，与既有维度"必须交齐"不同）；`final = 板块均值 + k × (raw − 板块均值)`，板块取 `employee.business_unit_id`（与考试成绩排名同口径，为空归"未分配板块"）；进综合分前按 `final × 100 / qualitative_max_score` 归一后乘权重。N=1 时 `classAvg = raw`、`final = raw`。
- 标签：字典 `type_code` 为 `QUALITATIVE_POSITIVE_TAG` / `QUALITATIVE_NEGATIVE_TAG`，都落 `dictionary_item`；标签挂在"谁打的"那条 `qualitative_review` 上，**完全不影响分数**。
- 任务复用：`evaluation_rating_task`（月度）/ `evaluation_quarter_rating_task`（季度），`component_type='QUALITATIVE'`、`scope_id=0`；两张表自增 id 会撞号，因此 `qualitative_review.task_type` 必须一起参与查询条件。
- 冲突矩阵：模板里"定性勾选的推送角色"不能与同一批评分人的既有维度同时启用，保存模板时 400 阻断并一次列全冲突（站长→站长评价、区域经理→区域经理评价、技能导师→技能导师评价、技管导师→技管老师评价、培训管理员→班主任评价）。
- 无标签能力的评分人提交标签返回 `403 当前角色只做四维打分，不能打画像标签`；未提交四维得分先打标签返回 `409 请先提交四维得分，再打画像标签`。

### 评价结果导出列

`GET /api/v1/evaluation/summaries/roster/export` 与页面筛选同口径，列顺序固定：

1. 基础列：周期、工号、姓名、批次、板块、班级、评价状态、综合分、绩效等级、缺项、豁免、核定标注。「豁免」列只在缺项已按豁免口径核定时输出「豁免核定 {核定分}（{豁免原因}）」，否则留空。「核定标注」列列出分项人工核定的维度与核定值（如「定性评价核定 66」），多个维度用「、」分隔——九维得分列仍输出来源分，核定结果体现在综合分与这两列上。
2. 九维成对列（顺序 `EXAM`、`TASK`、`STATION`、`SKILL_MENTOR`、`TECH_MANAGER`、`AREA_MANAGER`、`CLASS_TEACHER`、`QUALITATIVE`、`DEFENSE`）：每维两张表——「{维度}得分」「{维度}权重(%)」。
3. 定性评价补充列：定性原始分(raw)、定性板块均值、定性调整系数k、定性平衡后得分、正向标签、反向标签。标签按方向合并去重后用「、」连接，只做展示列，不参与算分。

没有生成汇总的员工也要出现（状态 `未完成`，分数与标签留空）；导出不改变任何数据，权限沿用评价管理（管理员 / 培训管理员）。

#### 分项得分字段（sourceScore，V82）

- 明细与快照的分项统一用 `sourceScore` 表达来源分，导出「{维度}得分」列只读该字段。
- `effectiveScore` 保留同值，仅用于兼容旧前端页面；等到全部页面迁移到 `sourceScore` 后再移除该字段。
- 定性评价分项另有 `rawScore` / `classAverage` / `adjustK` / `balancedScore`，其中 `sourceScore` 等于平衡后得分。
- 月度人工核定的组件分不体现在分项字段里，请读汇总的 `finalScore` 与分项的 `overrideScore` / `overrideReason`；导出把它们写进「核定标注」列。
- **历史兼容只针对 V4 及更早的快照**：那批行的组件对象没有 `sourceScore` 键，只有 `effectiveScore`（见 `V4__evaluation_components.sql` 回填的 `{'legacy':true,components:[{code,weight,effectiveScore}]}`）。判断方式就是「组件对象是否含 `sourceScore` 键」：键存在就严格用它的值（哪怕为 `null`，导出留空），键缺失才回退读 `effectiveScore`。新数据一律不回退。
- 月度、季度与定性明细对已发布周期都读快照（月度 `score_summary.component_snapshot`、季度 `quarter_snapshot`），并返回 `scoreSource='SNAPSHOT'|'LIVE'`；重开期间（存在更新的草稿版本）仍是 `SNAPSHOT`，另返回 `draftExists=true` 与 `notice='当前存在草稿，以下为上次发布口径'`，不会切回实时口径。
- 从未发布过、或只有草稿时按实时口径返回 `scoreSource='LIVE'`：此时明细里的加分/扣分按当前流水实时求和，并仍按方案上限截断（`min(合计, 上限)`）。也就是说已发布周期不会因为事后补录加减分而变分，草稿才会跟着变。

### 月度 / 季度模板分层（V64）

`evaluation_template` 与 `score_scheme` 都带 `period_type`（`MONTH` / `QUARTER`）。月度方案只从 `period_type='MONTH'` 且生效月份不晚于目标月份的方案中匹配；季度方案只从 `period_type='QUARTER'` 且生效月份不晚于季度首月的方案中匹配，两种情况互不兜底。发布方案时只退役同批次、同周期类型的已发布方案。

季度评价按季度方案**独立算分**，不读取也不合成三个月度结果：`EXAM`、`TASK` 取本季度内已发布来源的加权结果，`MENTOR`、`STATION`、`TRAINING` 取 `quarter_evaluation` 中本季度评分，`DEFENSE` 取对应季度场次已发布成绩，最后 `+ 季度加分 − 季度扣分`（按季度模板上限封顶），综合分截断 `0～100`。任一启用项缺分的季度汇总不计算综合分，需补分或管理员豁免发布。季度方案没有计算季度月度权重，不再使用 `quarter_month1~3_weight`。季度加减分写入 `score_adjustment.period_type='QUARTER'` 且 `period_key='2026-Q1'`；月度汇总求和只统计 `period_type='MONTH'`，季末月的季度流水不会重复计入月度分。

人员范围规则的匹配优先级为 `BUSINESS_UNIT > BATCH > ALL`，每项员工任务只采用命中的最高优先级规则；同一规则可包含多名对应角色的评分人。保存、删除规则或重新生成月份任务时都会重新展开未锁定任务，已发布月份不被改写。

### 自动指派与例外清单（V68）

发布方案（或调用 `generate` / `generate-quarter` 兜底）时，系统按默认关系自动生成当期评分任务并指派评分人：`MENTOR` 指派员工的技术导师与技能导师；`STATION` 指派该员工在当期实际在站的每个站点的启用站点负责人；`TRAINING` 指派所有启用的培训管理员。评分人必须启用且具备对应角色，否则不会写入。`EXAM`、`TASK`、`DEFENSE` 不需要人工打分，按现有规则自动汇总，不产生评分任务或待分配项。

例外清单只包含两类任务：`UNASSIGNED`（按默认关系完全匹配不到评分人）与 `CONFLICT`（已有评分人但账号停用或角色已变更，`eligible=false`）。自动指派成功的任务默认不返回；`includeAll=true` 时返回当期全部任务用于核对。例外任务可通过 `PUT /assignments/reviewers`（月度）或 `PUT /assignments/quarter/reviewers`（季度）就地补人或换人；季度任务调整后会立即按新的指派名单重算季度草稿，已发布季度不受影响。

## 月度答辩任务（V49–V50）

全部接口位于 `/api/v1/evaluation/defenses/tasks`，要求 `evaluation:manage` 并校验人员数据范围。月度答辩任务与季度答辩场次互相独立，成绩不会互用。

| 方法 | 相对路径 | 说明 |
| --- | --- | --- |
| GET / POST | `/` | 任务查询（month、batchId）/创建 |
| GET / PUT / DELETE | `/{id}` | 详情/草稿修改/草稿删除；修改传 version，删除用 version 查询参数 |
| POST | `/{id}/activate`、`/{id}/end`、`/{id}/cancel` | 传 `{version}`；启用锁定月份、满分和名单 |
| GET | `/employees` | batchId、month 必填；支持 taskId 排除本任务，以及 keyword/businessUnitId/classId/stationId；返回同月冲突任务 |
| GET | `/{id}/participants`、`/{id}/grades` | 名单与当前成绩 |
| POST | `/{id}/grades` | employeeId、score、comment；修订传 revisionOf 和 revisionReason |
| POST | `/grades/{gradeId}/publish` | 校验并发布单人成绩草稿 |
| GET | `/{id}/history?employeeId=…` | 成绩版本历史 |
| GET | `/template`、`/{id}/export` | 导入模板、成绩导出 |
| GET / POST | `/{id}/imports` | 查询导入批次/上传 file；修订参数 revision=true、revisionReason |
| GET | `/{id}/imports/{batch}` | 导入预览和逐行错误 |
| PUT | `/{id}/imports/{batch}/rows/{row}` | 修正 employeeNo、employeeName、score、comment |
| POST | `/{id}/imports/{batch}/validate`、`/{id}/imports/{batch}/publish` | 重新校验/整批原子发布 |

任务创建/修改参数：name、batchId、month（YYYY-MM）、fullScore、employeeIds、version，选填 defenseDate、note。月份与满分以任务为准；同一员工同月仅占用一个未取消任务（含草稿）。导入按任务和文件 SHA256 幂等，正式成绩必须明确修订且来源版本仍有效。

新方案使用 TASK_MONTH_V1，答辩贡献 = 成绩 / 任务满分 × 月度权重。已发布旧方案和结果快照不重算。新方案从管理员选择的月份起沿用；无答辩月份须显式应用关闭答辩并重新配置权重的方案。

### 季度答辩场次（V64 恢复）

| 方法 | 相对路径（前缀 `/api/v1/evaluation/defenses`） | 说明 |
| --- | --- | --- |
| GET | `/sessions?batchId=` | 每届第一至第四季度场次及对应 `period_key` |
| PUT | `/sessions/{batchId}/{stage}` | 设置或调整场次对应季度：`periodKey`、`version` |
| GET | `/` | 场次参评名单与成绩，支持 businessUnitId/classId/keyword/status |
| POST | `/` | 保存成绩草稿；修订传 `revisionOf` |
| POST | `/{id}/publish` | 校验并发布成绩，写入对应季度评价答辩项并触发季度关联修订 |
| POST | `/sessions/{sessionId}/publish` | 按场次一键发布：把本场「已录入但未发布」的成绩整批校验并发布。未录入的人不阻塞也不算失败，只在返回的 `notEntered` 里按「姓名（工号）」列出；已有有效成绩的人跳过；任何一条已录成绩校验不通过则整场回滚，返回 400 与逐条清单「以下 N 条答辩成绩不可发布，本场次整批未发布：」+「序号. 姓名（工号）：原因」。返回 `published`、`skipped`、`notEntered[]`；导入批次里的草稿一并发布，整批行都进入 `PUBLISHED`/`SUPERSEDED` 后批次标记为已发布 |
| GET | `/history` | 按员工与场次查询成绩版本 |
| GET | `/template`、`/export` | 导入模板、导出成绩 |
| POST | `/imports`；PUT `/imports/{batch}/rows/{row}`；POST `/imports/{batch}/validate`、`/imports/{batch}/publish` | 导入、修正、校验与整批发布 |

场次接口要求 `evaluation:manage`。季度答辩分只参与同 `period_key` 的季度评价；季度评价已发布时，修改成绩会自动生成季度关联修订草稿。

## 加分减分任务（V65）

管理端接口要求 `evaluation:manage`；员工端要求 `evaluation:view`、角色 `EMPLOYEE` 且只能操作本人记录。旧手工登记 `POST /evaluation/adjustments` 保留。

手工登记（`POST /evaluation/adjustments`、`/period/adjustments`、`/quarter/adjustments`）写入前统一做两段校验，任一不满足直接 `400` 中文提示，不再依赖读分时截断：

1. **单类上限**：传 `categoryId` 时校验 `evaluation_adjustment_category.max_points`，超出提示「本次 X 分超过类别「Y」的单项上限 Z 分」。
2. **本期上限**：按方案 `bonus_cap` / `deduction_cap`（季度用 `quarter_bonus_cap` / `quarter_deduction_cap`）校验「已登记 + 本次」，超出提示「本期加分/扣分合计不能超过上限 X 分（已登记 Y 分，本次 Z 分）；如需更高额度请先调整方案上限」。

写入成功后 `operation_log` 的 `CREATE_SCORE_ADJUSTMENT` / `CREATE_QUARTER_ADJUSTMENT` 记录请求体与写入前已登记合计（`registeredBefore`）。读分侧仍保留 `min(合计, 上限)` 截断，用于兜住历史脏数据或绕过接口直接改库的情况。

已发布周期（含月度存在待处理修订、季度已锁定）不允许再登记加减分，直接 `409` 并提示「…无法再登记加减分；如需变更请走「修订与重开」」，避免出现「登记成功但已发布成绩不重算」的假象；任务化申报路径的评定同样受该限制。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET / POST / PUT / DELETE | `/api/v1/evaluation/adjustment-categories[/{id}]` | 加分/减分类别维护；被任务或申报引用时只能停用 |
| GET | `/api/v1/evaluation/adjustment-tasks` | 任务列表，支持 periodType/periodKey/status/batchId。列表同时返回两套统计口径：`claim_count`／`pending_count`／`approved_count` 是**项数**（申报条数），`claim_employee_count`／`pending_employee_count` 是**人数**（有申报的员工数／仍有未评完申报的员工数，只要有一条未评就算待评）；`participant_count` 是任务名单人数 |
| POST / PUT | `/api/v1/evaluation/adjustment-tasks[/{id}]` | 建/改草稿：title、adjustType、periodType、periodKey、batchId、deadline、maxClaimsPerEmployee、categoryIds、note、scope、version。`scope` 结构见下方说明 |
| GET | `/api/v1/evaluation/adjustment-tasks/{id}` | 详情：类别、参与人快照与应评/已评统计，并返回解析后的 `scope` 与 `scope_mode` |
| POST | `/{id}/publish`、`/{id}/close` | 发布（重新解析范围并固化参与人快照、校验参与人所在批次已有目标周期方案）/ 结束申报 |
| GET | `/api/v1/evaluation/adjustment-tasks/candidates?batchId=&businessUnitIds=&classIds=&keyword=` | 手动挑选参与员工，多值用逗号分隔 |
| GET | `/api/v1/evaluation/adjustment-tasks/scope-preview?batchId=&all=&batchIds=&businessUnitIds=&classIds=&employeeIds=&limit=` | 预览当前范围人数与样例员工，用于发起页实时显示已选人数 |
| GET | `/api/v1/evaluation/adjustment-tasks/{id}/claims` | 申报队列（按申报项平铺，供二级明细展开用），支持 status、keyword；前端「加减分明细」按 `employee_id` 聚合成员工行：行内 `申报数／已评数` 是项数，外层 `申报人数／待评人数` 用任务列表的人数口径 |
| POST | `/api/v1/evaluation/adjustment-tasks/{id}/claims` | 管理员直接登记（可多选员工，减分主入口） |
| POST | `/api/v1/evaluation/adjustment-claims/{id}/review` | 评定：`action=APPROVE` 或 `REJECT`、`awardedPoints`、`comment` |
| POST | `/api/v1/evaluation/adjustment-claims/{id}/revoke` | 仅 `ADMIN`/`SUPER_ADMIN` 撤销已计分 |
| GET | `/api/v1/evaluation/my-adjustment-tasks`、`/my-adjustment-claims` | 员工任务与申报结果 |
| POST / PUT | `/api/v1/evaluation/adjustment-claims[/{id}]` | 员工提交或修改申报（仅本人、已发布任务、未截止） |
| POST | `/api/v1/evaluation/adjustment-claims/{id}/withdraw` | 截止前撤回 |

`scope` 结构：`{ all: boolean, batchIds: [], businessUnitIds: [], classIds: [], employeeIds: [] }`。`all=true` 取任务所属批次全部在职员工；批次/板块/班级筛选按“同字段多值取并集、不同字段取交集”查询，未指定批次时默认限定任务所属批次，显式指定批次可跨批次；`employeeIds` 为手动挑选。各方式最终取并集，创建/编辑时写入 `scope_mode`（如 `ALL`、`FILTER+MANUAL`）与 `scope_snapshot`，发布时按最新范围重新解析并覆盖参与人快照。

评定通过或管理员直接登记时写入一条 `score_adjustment`：`period_type`、`period_key` 取任务周期，季度任务归集到季末月；`source` 为 `EMPLOYEE` 或 `ADMIN`，并回填 `category_id`、`task_id`、`claim_id`。写入前校验目标周期未发布（已发布须先重开），写入后自动刷新对应月度或季度草稿。同一任务同一员工同一类别只允许一条申报；单次给分不得超过类别 `max_points`；每人可申报类别数受任务 `maxClaimsPerEmployee` 限制；已计分申报不能重复评定。

### 绩效等级（A/B/C）与比例配置

绩效等级不再是独立发布步骤：**结果中心发布成绩时，同一事务里自动建组并按比例结算 A/B/C**。月度与季度同构（`monthly_performance_*` / `quarterly_performance_*` 表保留，语义降级为「内部结算表」）。参评范围＝本批次在培且本期已有汇总成绩的人；任一人本期成绩未发布就整批回滚（成绩也不发），接口返回中文清单「本批次「X」2026-10 绩效等级无法结算，本次整批未发布：1. 姓名（工号）：本月成绩未发布」。

| 方法 | 路径 | 权限 | 行为 |
| --- | --- | --- | --- |
| GET | `/api/v1/evaluation/performance/ratios` | `evaluation:manage` | 配置页数据：`defaults`（MONTH/QUARTER 各一套全局默认，含 `source=BATCH/CONFIG/DEFAULT`）与 `overrides`（批次覆盖行） |
| PUT | 同上 | `evaluation:manage` | `periodType`、`batchId`（空＝全局默认）、`ratioA/B/C`；校验 0～100、最多两位小数、合计 100%，成功写 `SAVE_PERFORMANCE_RATIO` 审计 |
| DELETE | 同上 | `evaluation:manage` | `periodType` + `batchId` 删除批次覆盖（回到全局默认），写 `DELETE_PERFORMANCE_RATIO`；全局默认不可删除 |

命中顺序固定为「批次覆盖 → 周期类型全局默认 → 内置 20/70/10」，`V85__performance_ratio_config` 落库（`talent_batch_id=0` 表示全局）。配置只影响之后新建的结算组：已存在的组继续用自身 `ratio_a/b/c`，已发布期间以 `distribution_snapshot` 为准，不回填、不重算。配置页为「配置 → 绩效等级比例」`/evaluation/config/performance-ratios`。

结果中心发布相关接口（均 `evaluation:manage`）：

| 方法 | 路径 | 关键入参与返回 |
| --- | --- | --- |
| POST | `/api/v1/evaluation/summaries/{id}/publish` | body 可选 `waiverReason`、`overrideScore`、`scoreOnly`、`scoreOnlyReason`；发布成绩后同事务结算该批次该期间等级 |
| POST | `/api/v1/evaluation/summaries/publish-batch` | 与「按场次浏览」同一批筛选（`period`、`month`/`quarter`、`batchId`、`businessUnitId`、`classId`、`keyword`），另有 `scoreOnly`、`scoreOnlyReason`；返回 `published`、`skipped`、`notStarted`、`gradeSettlements[]` |
| POST | `/api/v1/evaluation/summaries/backfill-grades` | 仅 `ADMIN`/`SUPER_ADMIN`：历史期间「补算等级」，入参 `period`、`month`/`quarter`、可选 `batchId`；按「培养批次 + 期间」整批结算，任一人成绩未发布即整批不补算，每批次写一条 `BACKFILL_PERFORMANCE_GRADE` 审计；返回 `backfilled`、`gradeSettlements[]` |

`gradeSettlements[]` 每项含 `groupId`、`periodType`、`period`、`participantCount`、`targets`、`actual`、`tieExpanded`，用于发布确认/结果页展示「目标人数 vs 实际人数 + 是否因并列扩档」。

默认不允许「只发成绩不发等级」：只有 `ADMIN`/`SUPER_ADMIN` 可显式传 `scoreOnly=true`，且 `scoreOnlyReason` 必填（不超过 1000 字），全程写 `PUBLISH_SCORE_WITHOUT_GRADE` 审计，等级留待后续补算。历史有成绩但没等级的期间在结果中心标「无等级（历史）」，不自动补，只能管理员逐期间「补算等级」。

名额采用最大余数法，小数余数相同时按 A/B/C 顺序；同分组以首位名次分档，允许扩入较高档，零名额档位跳过。等级是按批次与期间排名的相对量：任意一人分数变化都会改变全组等级，因此变更必须走「重开 → 重算 → 重新发布」。

以下绩效划分接口保留给历史版本查看、重开与排查（前端「评价打分 → 绩效结果（只读）」只调用列表、详情、导出与重开；手动建组、改比例、刷新名单、预览与发布入口已下线）：

| 方法 | 路径（前缀 `/api/v1/evaluation/performance`） | 入参 | 返回/行为 |
| --- | --- | --- | --- |
| GET | 空路径 | `batchId`、`month` | 该培养批次月份的全部绩效版本，版本倒序 |
| PUT | 空路径 | `batchId`、`month`、`ratioA`、`ratioB`、`ratioC` | 兼容保留：创建或更新当月草稿 |
| GET | `/{id}` | 绩效方案 ID | 比例、发布状态、版本、名单、成绩版本引用和正式分档快照 |
| POST | `/{id}/roster/refresh` | 无 | 兼容保留：首次发布前刷新名单 |
| PUT | `/{id}/members/{employeeId}` | `participating`、`reason` | 兼容保留：排除或恢复参评；排除原因必填，不计入分母 |
| POST | `/{id}/preview` | 无 | 兼容保留：`groups`、`revisionMembers`、`revisionIds`、`blockingMessages`、`canPublish`、`reviewToken` |
| POST | `/{id}/waivers` | `employeeId`、`reason`、`score` | 兼容保留：仅管理员核定缺项综合分 |
| POST | `/{id}/publish` | `reviewToken` | 兼容保留：整组发布；结果中心已不再依赖此入口 |
| POST | `/{id}/reopen` | `reason` | 仅管理员重开，返回新草稿；原正式版本继续有效 |
| GET | `/{id}/export` | 无 | Excel；包含比例、参评状态、分数、等级和版本，草稿明确标记 |

季度绩效使用同一套规则，数据独立存放在 `quarterly_performance_group` / `quarterly_performance_member`，`/api/v1/evaluation/quarter/performance` 前缀下接口与月度同构（`{id}/reopen`、`{id}/export` 一致）。`GET /defaults` 返回季度比例：批次覆盖 → 季度全局默认 → 20/70/10，含 `source`，不再借用「最近一个月度比例」。

组内任何参评人缺分时不输出部分等级，以免形成误导；零分正常参与排名。查询过滤与分页仅影响前端展示。结果查询 `/evaluation/summaries` 增加 `performance_grade`、`performance_version`、`performance_managed`、`performance_batch_id`、`performance_pending`；培养画像评价增加 `performanceGrade`、`performanceVersion`、`performancePending`（月度与季度均可见）。员工仅可读取本人已发布结果，导师和站点负责人继续按员工数据范围读取正式等级。

## 考试中心

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/exams/question-banks` | `exam:manage` | 查询独立题库及题目统计 | 无 | 题库、题目数、可用数和启停状态 |
| `POST` | `/api/v1/exams/question-banks` | `exam:manage` | 创建独立题库 | `name`、可选 `description` | 题库 ID |
| `PUT` | `/api/v1/exams/question-banks/{id}` | `exam:manage` | 编辑或启停题库 | `name`、`description`、`enabled` | 空 |
| `POST` | `/api/v1/exams/questions` | `exam:manage` | 创建题目 | `bankId`、`type=SINGLE|MULTIPLE|TRUE_FALSE`、`stem`、`options`、`answer`、`explanation`、`score`、可选 `tags` | 题目 ID |
| `PUT` | `/api/v1/exams/questions/{id}` | `exam:manage` | 编辑题目 | 同创建题目 | 空 |
| `GET` | `/api/v1/exams/questions` | `exam:manage` | 查询题目（全量，供试卷选择等场景） | 可选 `bankId`、`type`、`keyword`（题干） | 题目及所属题库列表 |
| `GET` | `/api/v1/exams/questions/page` | `exam:manage` | 分页查询题目（题库管理页） | 可选 `bankId`、`type`、`keyword`（题干或题库名）、`status=ENABLED|DISABLED`、`page`（默认 1）、`size`（默认 20，最大 100） | 分页结构：`records`、`total`、`page`、`size` |
| `GET` | `/api/v1/exams/questions/stats` | `exam:manage` | 题库总量与标签聚合 | 无 | `total`、`enabled`、`disabled`、`tags` |
| `PUT` | `/api/v1/exams/questions/{id}/enabled` | `exam:manage` | 启用或停用题目 | `enabled` | 空 |
| `DELETE` | `/api/v1/exams/questions/{id}` | `exam:manage` | 删除未被使用的题目 | 路径 `id` | 空 |
| `GET` | `/api/v1/exams/questions/template` | `exam:manage` | 下载题库导入模板 | 无 | Excel 文件 |
| `POST` | `/api/v1/exams/questions/import` | `exam:manage` | 导入到指定题库（单次上限 2 万行，按题型+题干去重，500 条一批写入） | `multipart/form-data` 字段 `bankId`、`file` | `imported`、`errorCount`、`skipped`、`errors`（最多前 100 条） |
| `POST` | `/api/v1/exams/papers` | `exam:manage` | 创建试卷 | `name`、`description`、`randomAssembly`、`dynamicAssembly`、`randomizeQuestions`、`randomizeOptions`、`questions` 或含 `tags`、`bankIds` 的 `randomRules` | 试卷 ID |
| `GET` | `/api/v1/exams/papers` | `exam:manage` | 查询试卷 | 无 | 试卷列表 |
| `GET` | `/api/v1/exams/papers/{id}` | `exam:manage` | 查看试卷结构详情 | 路径 `id` | 固定题目或随机抽题规则 |
| `DELETE` | `/api/v1/exams/papers/{id}` | `exam:manage` | 删除未被考试计划使用的试卷 | 路径 `id` | 空 |
| `GET` | `/api/v1/exams/plans/candidates` | `exam:manage` | 按批次、所属板块和关键字筛选可参加考试的员工 | 可选逗号分隔 `batchIds`、`businessUnitIds`、`keyword` | 启用状态员工列表，包含 `business_unit_name` |
| `POST` | `/api/v1/exams/plans` | `exam:manage` | 创建考试计划 | `paperId`、`name`、`batchIds`、`businessUnitIds`、`startsAt`、`endsAt`、`durationMinutes`、`maxAttempts`、`employeeIds` | 计划 ID |
| `POST` | `/api/v1/exams/plans/{id}/publish` | `exam:manage` | 发布考试计划 | 路径 `id` | 空 |
| `DELETE` | `/api/v1/exams/plans/{id}` | `exam:manage` | 删除考试（草稿可直接删除；已发布考试需零作答、零成绩且未被未删除的评价模板／评分方案引用，否则返回 409 与中文原因；已软删模板的残留引用随考试一并清理） | 路径 `id` | 空 |
| `POST` | `/api/v1/exams/plans/{id}/assign` | `exam:manage` | 补充分配考试 | `employeeIds` | 新增分配数量 |
| `GET` | `/api/v1/exams/plans` | 登录，按数据范围过滤 | 查询考试计划 | 无 | 计划列表；员工记录额外包含 `plan_phase`、`participation_status` 和 `attempt_count` |
| `POST` | `/api/v1/exams/plans/{id}/attempts` | 角色 `EMPLOYEE`，本人已分配 | 开始或继续考试 | 路径 `id` | 答题记录和题目 |
| `GET` | `/api/v1/exams/attempts/{id}` | `exam:manage` 或考生本人 | 查看答卷 | 路径 `id` | 答卷和题目 |
| `PUT` | `/api/v1/exams/attempts/{id}/answers` | 考生本人，进行中 | 保存答案 | `questionId`、`answer` | 空 |
| `POST` | `/api/v1/exams/attempts/{id}/events` | 考生本人，进行中 | 记录防作弊事件 | `type=BLUR|HIDDEN|EXIT_FULLSCREEN|RECONNECT`、唯一 `eventId`、`detail` | 违规次数、允许次数和自动交卷状态 |
| `GET` | `/api/v1/exams/attempts/{id}/status` | 考生本人 | 考试页面每 3 秒同步答卷状态、服务器时间和截止时间 | 路径 `id` | 状态、违规次数、`serverNowEpochMillis`、`deadlineEpochMillis` |
| `POST` | `/api/v1/exams/attempts/{id}/timeout` | 考生本人，且已到服务端截止时间 | 倒计时归零后立即执行超时交卷；后台约每 5 秒扫描过期答卷继续兜底 | 路径 `id` | 评分状态和提交类型；未到截止时间返回 `400` |
| `POST` | `/api/v1/exams/attempts/{id}/submit` | 考生本人，进行中 | 提交答卷并触发评分 | 路径 `id` | 状态和 `scoreAvailableAt`，不返回分数 |
| `GET` | `/api/v1/exams/review` | `exam:manage`，按数据范围过滤 | 查询阅卷与待发布队列 | 无 | 待阅卷/已评分答卷、总分和发布状态 |
| `PUT` | `/api/v1/exams/attempts/{attemptId}/questions/{questionId}/grade` | `exam:manage` | 主观题评分 | `score`、`comment` | 空 |
| `POST` | `/api/v1/exams/attempts/{id}/publish` | `exam:manage` | 已停用的人工发布接口 | 路径 `id` | `400`，提示等待考试结束自动发布 |
| `POST` | `/api/v1/exams/results/manage/plans/{planId}/publish` | `exam:manage` | 已停用的批量发布接口 | 路径 `planId` | `400`，提示等待考试结束自动发布 |
| `GET` | `/api/v1/exams/results/manage` | `exam:manage` | 查询管理端已评分答卷 | 无 | 答卷、考生、考试、分数、发布状态和违规次数 |
| `GET` | `/api/v1/exams/results/manage/plans` | `exam:manage` | 查询各考试计划成绩汇总 | 无 | 应考、完成、缺考、未完成、已发布数量和发布状态 |
| `GET` | `/api/v1/exams/results/manage/plans/{planId}` | `exam:manage` | 查询指定计划的人员成绩明细 | 路径 `planId` | 每名应考人员的参与状态、答卷、成绩和发布状态 |
| `GET` | `/api/v1/exams/results` | 登录，按数据范围过滤 | 查询已发布考试结果与已结束考试的缺考记录 | 可选 `employeeId` | 结果列表包含 `employee_no`、`exam_date`、`result_status=COMPLETED\|ABSENT`。缺考记录的 `total_score=0` |
| `GET` | `/api/v1/exams/results/export` | `exam:manage`，按数据范围过滤 | 导出已发布成绩 | 可选 `planId`、`month=yyyy-MM`、`major` | Excel 文件 |

题库新增、编辑和 Excel 导入仅允许 `SINGLE`、`MULTIPLE`、`TRUE_FALSE` 三类客观题；历史 `SHORT` 数据只保留答卷展示和人工阅卷兼容，不再提供新增入口。试卷总分必须等于 100 分。员工交卷后立即评分，管理员端可即时查看，员工端结果查询只返回 `published=true` 的成绩。`ExamScheduler` 约每 5 秒处理到期答卷，并每分钟将 `ends_at<=now()` 的已评分成绩统一标记为已发布。`dynamicAssembly=true` 时必须同时使用随机组卷；员工开始考试时，系统按员工档案 `major` 匹配题目 `tags`，无标签题作为公共题，每次答卷保存实际抽取题目。

动态试卷的题目集合以 `exam_attempt_question` 为准。开始考试后，查看答卷、保存答案、提交、自动评分和人工阅卷必须使用同一集合，不能重新按标签抽题。前端旧 `/exams` 地址只重定向到按角色可访问的拆分页面，不代表存在第二套考试 API。

## 历史考试成绩与综合评价导入

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/history-imports/templates` | `history:import` | 下载历史考试或综合评价单页签模板 | `type=EXAM\|EVALUATION` | Excel 文件 |
| `POST` | `/api/v1/history-imports` | `history:import` | 上传并创建导入草稿 | `multipart/form-data`：`type`、`metadata`、`file` | 批次 ID、行数、错误数、警告数 |
| `GET` | `/api/v1/history-imports` | `history:import` | 按类型、关键词和状态查询导入批次 | `type`、`keyword`、`status`、`size` | 批次列表 |
| `GET` | `/api/v1/history-imports/{id}` | `history:import` | 查看预览行和校验结果 | 路径 `id` | 批次概览、错误、警告和行数据 |
| `POST` | `/api/v1/history-imports/{id}/rows` | `history:import` | 人工新增导入行 | `rowType`、`data` | 行 ID |
| `PUT` | `/api/v1/history-imports/{id}/rows/{rowId}` | `history:import` | 修正导入行并重新校验 | `data` | 空 |
| `POST` | `/api/v1/history-imports/{id}/validate` | `history:import` | 重新校验批次 | 路径 `id` | 行数、错误数、警告数 |
| `POST` | `/api/v1/history-imports/{id}/submit` | `history:import` | 提交管理员审核 | 路径 `id` | 空 |
| `POST` | `/api/v1/history-imports/{id}/publish` | `history:import` 且管理员角色 | 发布历史数据 | 路径 `id` | 空 |
| `POST` | `/api/v1/history-imports/{id}/revoke` | `history:import` 且管理员角色 | 撤销已发布批次 | 路径 `id` | 空 |
| `POST` | `/api/v1/history-imports/{id}/revision` | `history:import` | 从已发布批次创建可编辑修订草稿 | 路径 `id` | 新批次 ID、校验统计 |

历史导入记录使用独立数据表，不创建在线考试答卷、题目答案或监考事件。考试模板只有“历史成绩”页签，工号和姓名均必填且须与员工台账匹配，发布前会重新核对，空成绩按缺考处理。综合评价模板只有“历史评价”页签，每行代表一个员工期间的评分项。发布后的考试成绩会合并到成绩查询、成绩导出和员工培养画像；历史评价会生成只读的 `score_summary` 快照。重复文件按 `type + SHA-256` 幂等，已发布记录通过修订批次形成新版本，不再使用来源系统字段。

## 文件管理

以下路径均以 `/api/v1/managed-files` 为前缀。文件中心与课件模块相互独立，复用同一文件存储和文档转换能力。

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/managed-files` | `file:manage` | 管理端分页查询文件 | 可选 `keyword`、`category`、`status`、`page`、`size` | 分页文件列表 |
| `GET` | `/api/v1/managed-files/summary` | `file:manage` | 文件管理统计 | 无 | 总数、待审批申请数等统计 |
| `POST` | `/api/v1/managed-files` | `file:manage` | 创建文件草稿并保存可见范围 | `originalName`、`contentType`、`size`、`category`、`description`、`requiresApproval`、`scopes` | 文件 ID |
| `POST` | `/api/v1/managed-files/{id}/content` | `file:manage` | 本地存储方式上传文件内容 | `multipart/form-data` 字段 `file` | 空 |
| `POST` | `/api/v1/managed-files/{id}/upload-ticket` | `file:manage` | 直传方式签发上传票据 | `originalName`、`contentType`、`size` | 上传票据 |
| `POST` | `/api/v1/managed-files/{id}/upload-complete/{ticketId}` | `file:manage` | 直传完成后确认入库 | 路径 `id`、`ticketId` | 空 |
| `GET` | `/api/v1/managed-files/{id}` | `file:manage` | 查看文件详情与全部可见范围 | 路径 `id` | 文件详情、范围行 |
| `PUT` | `/api/v1/managed-files/{id}` | `file:manage` | 修改文件信息、免审批开关和可见范围 | `category`、`description`、`requiresApproval`、`scopes` | 空 |
| `PUT` | `/api/v1/managed-files/{id}/status` | `file:manage` | 上架或归档 | `status=ACTIVE\|ARCHIVED` | 空 |
| `DELETE` | `/api/v1/managed-files/{id}` | `file:manage` | 归档文件 | 路径 `id` | 空 |
| `GET` | `/api/v1/managed-files/available` | `file:view` | 查询当前生效身份可见的文件 | 可选 `keyword`、`page`、`size` | 分页文件列表 |
| `GET` | `/api/v1/managed-files/{id}/preview/info` | `file:view` | 查询预览能力与总页数 | 路径 `id` | `previewable`、`pageCount` |
| `GET` | `/api/v1/managed-files/{id}/preview/pages/{pageNumber}` | `file:view` | 获取指定页 PNG（1 起，无水印） | 路径 `id`、`pageNumber` | `image/png`，`no-store` |
| `POST` | `/api/v1/managed-files/{fileId}/download-requests` | `file:view` | 发起下载申请；免审批文件自动通过 | `reason` 可选 | `id`、`status`、`reused` |
| `GET` | `/api/v1/managed-files/download-requests/mine` | `file:view` | 查询本人的下载申请 | 可选 `status`、`page`、`size` | 分页申请列表 |
| `POST` | `/api/v1/managed-files/download-requests/{id}/token` | `file:view` | 为已通过、未消费的申请签发一次性链接 | 路径 `id` | `token`、`url`、`expiresAt` |
| `POST` | `/api/v1/managed-files/download-requests/{id}/cancel` | `file:view` | 撤销本人待审批申请 | 路径 `id` | 空 |
| `GET` | `/api/v1/managed-files/download-requests` | `file:approve` | 审批列表 | 可选 `status`、`page`、`size` | 分页申请列表 |
| `POST` | `/api/v1/managed-files/download-requests/{id}/approve` | `file:approve` | 通过申请 | `comment` 可选 | 空；已被他人处理返回 409 |
| `POST` | `/api/v1/managed-files/download-requests/{id}/reject` | `file:approve` | 驳回申请 | `comment` 必填 | 空；已被他人处理返回 409 |
| `GET` | `/api/v1/managed-files/download/{token}` | `file:view` | 登录后消费一次性链接并下载文件流 | 路径 `token` | 文件流；无效或已使用返回 410 |

可见范围 `scopes` 为 `{type,value}` 数组，`type` 支持 `ALL`、`ROLE`、`BATCH`、`BUSINESS_UNIT`、`STATION`、`EMPLOYEE`；历史 `CLASS`、`CLASS_POSITION` 行保留在数据库中但不参与匹配。单文件上限 50MB，允许 pdf/doc/docx/xls/xlsx/ppt/pptx/ofd/png/jpg/jpeg/zip；PDF 最多 500 页，上传时校验 OLE 魔数、OOXML/OFD/zip 包结构和图片可解码。

审批通过或驳回按更新影响行数判定，只有真正更新到 `PENDING` 记录的一方成功，并发重复审批的另一方返回 409「该申请已被处理」，且不写审计。申请去重由 `file_download_request.active_key` 唯一键兜底：同一文件同一申请人并发提交时只有一条活跃申请，冲突方返回同一申请的 `reused=true`。令牌签发由 `file_download_token` 的活跃令牌唯一索引兜底（未使用且未撤销时取 `request_id`，否则为 NULL）：同一申请同一时刻最多一个未使用令牌，并发冲突返回 409。令牌有效期 24 小时，库中只保存 SHA-256，单次消费且绑定申请人。

`V60` 的历史数据去重按 `MAX(id)` 保留一条：同一文件+申请人只保留 `id` 最大的一条活跃申请，其余行的 `active_key` 保持 NULL；同一申请只保留 `id` 最大的一条未使用令牌，其余令牌标记为已撤销。

## 账号管理

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/users` | `user:employee:manage` | 查询账号 | 可选 `role`；按当前账号可管理角色返回，站点负责人含 `station_ids`、`station_names` | 账号列表 |
| `POST` | `/api/v1/users` | 运营角色需 `user:ops-role:manage`，管理员需 `user:admin:manage` | 创建非员工账号 | `username`、`displayName`、`role=MENTOR|STATION_MANAGER|AREA_MANAGER|TRAINING_ADMIN|ADMIN`、`stationIds` | `id`、`temporaryPassword` |
| `PUT` | `/api/v1/users/{id}/enabled` | 员工账号需 `user:employee:manage`，运营角色需 `user:ops-role:manage`，管理员角色需 `user:admin:manage` | 启停账号 | `enabled` | 空 |
| `PUT` | `/api/v1/users/{id}/role` | `user:admin:manage` | 设为唯一角色（会撤销其他身份） | 旧接口支持 `EMPLOYEE|MENTOR|STATION_MANAGER|AREA_MANAGER|TRAINING_ADMIN|ADMIN|SUPER_ADMIN`；关联员工档案的账号使用此接口时只允许设为 `EMPLOYEE`，兼任使用 `/roles` | 空 |
| `PUT` | `/api/v1/users/{id}/display-name` | `user:admin:manage` | 修改账号姓名 | `displayName`；关联员工档案的账号会同步更新员工姓名 | 空 |
| `PUT` | `/api/v1/users/{id}/username` | `user:admin:manage`（仅超级管理员） | 修改非超级管理员账号的用户名 | `username`，仅支持字母、数字、点、下划线、连字符；员工账号会同步更新工号并使原登录态失效 | 空 |
| `POST` | `/api/v1/users/{id}/reset-password` | 员工账号需 `user:employee:manage`，运营角色需 `user:ops-role:manage`，管理员角色需 `user:admin:manage` | 重置密码 | 路径 `id` | `temporaryPassword` |
| `PUT` | `/api/v1/users/{id}/stations` | `user:ops-role:manage` | 设置指定身份的服务站范围 | `role=STATION_MANAGER|AREA_MANAGER`、`stationIds` | 空 |
| `POST` | `/api/v1/users/bulk/preview` | 基础需 `user:employee:manage`；具体字段按目标账号角色再次校验 | 预览账号批量启停、角色或服务站范围修改 | `selection=IDS|FILTER`、`changes`、`syncLinkedEmployeeStatus` | `selectionHash`、匹配/变更/未变化数量 |
| `POST` | `/api/v1/users/bulk/execute` | 同预览接口 | 执行账号批量修改；整批事务和安全约束校验 | 预览返回的 `selectionHash`、`expectedCount`、`requestId` | `operationId`、执行数量 |

站点负责人必须至少绑定一个服务站。账号创建和重置密码返回临时密码，用户后续需要修改密码。
账号批量接口不提供批量重置密码；启停、角色和服务站范围修改均为整批事务，任一目标违反现有安全规则时整批拒绝。

### 单账号多身份与批量授予、撤销

- `POST /api/v1/auth/switch-role`：请求 `{role}`，只能切换到账号已拥有且配置完整的身份；返回当前身份的令牌、用户、`activeRole` 和 `availableRoles`。
- `PUT /api/v1/users/{id}/roles`：请求完整 `roles`、`primaryRole`；站长范围使用 `stationManagerStationIds`，区域经理范围使用 `areaManagerStationIds`，二者独立保存，与“站长与区域经理管理”共用对应的范围表；任一入口保存后，另一入口重新加载即可读到相同结果。省略某一范围表示保留，撤销某身份仅清除该身份的范围。保留范围身份时不接受空数组；需要解除职责时应撤销身份。旧 `stationIds` 仅兼容只有一种范围身份的请求，两种身份同时存在时必须分别传入。
- `PUT /api/v1/users/{id}/role` 是旧的“设为唯一角色”接口，会撤销其他身份；新页面及批量操作不调用它。
- 密码重置、账号启停和范围维护按目标账号的**全部身份**校验管理权限。只要拥有 `ADMIN` 或 `SUPER_ADMIN`（包括副身份），普通管理员就无权重置密码或启停。普通管理员的账号列表也不返回此类账号。
- `PUT /api/v1/users/{id}/stations`：请求 `{role: STATION_MANAGER|AREA_MANAGER, stationIds: [...]}`，只修改指定身份范围；双范围身份账号必须明确 `role`，不能用一组范围覆盖另一组。

批量接口的 `changes` 支持：

```json
{"roleAction":"GRANT","role":"TRAINING_ADMIN"}
{"roleAction":"REVOKE","role":"STATION_MANAGER"}
{"roleAction":"GRANT","role":"STATION_MANAGER","stationIds":[1]}
{"scopeRole":"AREA_MANAGER","stationIds":[1,2,3]}
```

授予已有身份（无论主副）和撤销未有身份都计入 `unchanged`，不改变主身份、范围、账号版本或登录状态。授予新身份保留原主身份；撤销主身份时，按现有身份顺序选择第一个剩余身份作为登录默认身份，不按权限高低排序。撤销后不得没有身份，关联员工档案必须保留 `EMPLOYEE`，不得更改当前账号身份或移除最后一个启用超管。撤销身份有未结请假责任或评价评分职责时先转交；其他身份的请假责任不阻止撤销。角色调整与账号启停分开执行；旧的单独 `{role: ...}` 批量请求返回 400。

预览和执行都重新校验完整身份集合、权限、职责及匹配版本；批量执行在同一事务中按账号 ID 加锁，任一目标不满足约束则整批回滚。切换身份不会合并不同身份的权限或人员范围。

## 文件与审计

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/files/{id}` | 登录，按任务所属员工范围校验 | 下载成果附件 | 路径 `id` | 本地文件流或 OSS 5 分钟签名跳转 |
| `GET` | `/api/v1/audit-logs` | `audit:read` | 查询审计日志 | `limit`，范围 1 到 500，默认 100 | 审计日志列表 |

审计日志记录操作人、动作、目标类型、目标 ID、请求 ID、变更前后值和创建时间。

## 阶段 3 培养计划与任务模板

| 方法 | 路径 | 权限 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/v1/training-plans` | `task:manage` | 查询培养计划 | 可选 `keyword` | 计划列表、任务数量和已下发数量 |
| `GET` | `/api/v1/training-plans/summary` | `task:manage` | 查询计划库统计 | 无 | 计划、任务、已启用和已下发数量 |
| `POST` | `/api/v1/training-plans` | `task:manage` | 创建草稿培养计划 | `name`、`description` | 计划 ID |
| `PUT` | `/api/v1/training-plans/{id}` | `task:manage` | 编辑培养计划 | `name`、`description` | 空 |
| `POST` | `/api/v1/training-plans/{id}/copy` | `task:manage` | 复制计划、全部编排任务及附件 | 新计划 `name` | 新计划 ID |
| `DELETE` | `/api/v1/training-plans/{id}` | `task:manage` | 删除从未下发的计划 | 路径 `id` | 空 |
| `PUT` | `/api/v1/training-plans/{id}/enabled` | `task:manage` | 启停培养计划 | `enabled` | 空；启用前至少有一项任务 |
| `GET` | `/api/v1/training-plans/{id}/tasks` | `task:manage` | 查询计划任务编排 | 路径 `id` | 编排列表 |
| `POST` | `/api/v1/training-plans/{id}/tasks` | `task:manage` | 新建计划任务 | `title`、`description`、`requirements` | 计划任务 ID |
| `PUT` | `/api/v1/training-plans/{planId}/tasks/{taskId}` | `task:manage` | 编辑计划任务 | `title`、`description`、`requirements` | 空 |
| `DELETE` | `/api/v1/training-plans/{planId}/tasks/{taskId}` | `task:manage` | 删除未下发的计划任务 | 路径 `planId`、`taskId` | 空 |
| `PUT` | `/api/v1/training-plans/{id}/tasks/order` | `task:manage` | 调整计划任务顺序 | `items: [{id, sortOrder}]` | 空 |
| `GET` | `/api/v1/training-plans/{planId}/tasks/{taskId}/attachments` | `task:manage` | 查询计划任务附件 | 路径参数 | 附件列表 |
| `POST` | `/api/v1/training-plans/{planId}/tasks/{taskId}/attachments` | `task:manage` | 上传计划任务附件 | `multipart/form-data` 字段 `file` | 附件 ID |
| `POST` | `/api/v1/training-plans/{planId}/tasks/{taskId}/attachments/upload-ticket` | `task:manage` | 为计划任务附件申请 OSS 直传票据 | `originalName`、`contentType`、`size` | 上传票据 |
| `POST` | `/api/v1/training-plans/{planId}/tasks/{taskId}/attachments/upload-complete/{ticketId}` | `task:manage` | 校验 OSS 对象并创建计划附件 | 路径参数 | 附件 ID |
| `DELETE` | `/api/v1/training-plans/{planId}/tasks/{taskId}/attachments/{attachmentId}` | `task:manage` | 删除计划任务附件 | 路径参数 | 空 |
| `POST` | `/api/v1/tasks/dispatch-plan/preview` | `task:manage` | 预览计划任务下发 | 与正式下发相同 | 覆盖人数、任务数、复用数、截止时间、任务名称及评分范围覆盖校验 |
| `POST` | `/api/v1/tasks/dispatch-plan` | `task:manage` | 从计划下发选定任务并生成附件快照 | `planId`、`planTaskIds`、可选 `taskTitle`、可选 `reviewerScopes`、`deadlineMode`，以及可组合的 `batchIds`、`classIds`、`classPositionIds`、`businessUnitIds`、`stationIds`；旧 `reviewerIds` 兼容统一评分人 | `targetEmployees`、`createdTasks`、`createdAssignments` |

培养计划新建后默认为草稿，至少编排一项任务才允许启用。培养计划编排任务标题、任务说明、成果要求、附件和执行顺序，不包含人员与截止时间；计划任务应在“任务下发”页面按需下发。已产生下发记录的计划只能停用，不能删除；已下发的计划任务也不能删除，以保证历史可追溯。目标人员不支持逐人指定，可按 `batchIds`（批次）、`classIds`（班级）、`classPositionIds`（班级职务）、`businessUnitIds`（所属板块）、`stationIds`（服务站）组合筛选 `ACTIVE` 员工；同一维度选择多项时按并集匹配，不同维度之间按交集匹配。任务分配会固化批次、板块、班级 ID 和名称快照。`taskTitle` 可选，留空时使用每个计划任务的名称，填写后作为本次下发任务的统一名称。`deadlineMode` 支持：`OFFSET`（`baseDate + offsetDays`）和 `ABSOLUTE`（`deadlineDate`）；均在当日 `23:59:59` 截止。下发结果关联 `training_plan_task_id`，同一计划任务和截止日期会复用任务，避免重复分配；复用任务已有不同评分范围配置时拒绝静默覆盖，并提示到任务评分页面处理。计划附件在下发时复制为任务附件快照，后续模板附件调整不会影响已下发任务。

### 人员相关导出字段约定

人员台账、任务提交情况、考试成绩、任务成绩导出均包含工号、批次、板块、班级；工号按文本写入，保留前导零。台账和考试成绩使用当前档案归属，任务导出使用下发时的归属快照。任务资料 ZIP（整任务及单次提交）在每个提交版本目录附带 `人员信息.txt`，记录上述字段。

`GET /api/v1/task-scoring/tasks/{taskId}/export`：沿用任务评分详情的访问权限及评分范围过滤，返回任务成绩 Excel，包含任务名称、人员信息、评分人、提交版本/时间、评分状态、已评分/应评分人数及最终平均分。导出本任务可见范围内全部人员，不受详情页临时筛选或排序影响；未评分保留空分数，零分保留数值 0。

### 账号管理与人员台账关联

`GET /api/v1/users` 通过 `employee.user_id = sys_user.id` 读取人员台账，增加 `employee_id`、`employee_no`、`employee_name`、`batch_id/batch_name`、`business_unit_id/business_unit_name`、`class_id/class_name` 字段。未关联档案的账号保留在列表中，人员字段为空；可见范围与操作权限按完整身份集合校验，管理员身份即使不是主身份也受到保护。

账号管理页面支持姓名、工号、用户名、人员归属及服务站关键词搜索，支持角色、启停状态、批次、板块、班级和台账关联状态组合筛选。筛选在完整的授权账号列表上执行后再分页，重置清空全部条件，启停操作后保留条件并重新加载数据。启停仅控制账号登录状态，不修改人员档案在职状态。

### 计划与题库文件夹

新增一级文件夹，两个模块独立管理：`domain=training-plans` 使用 `task:manage`，`domain=question-banks` 使用 `exam:manage`。模块内授权管理员共享分类，文件夹不构成新的数据权限范围。

- `GET /api/v1/organization-folders/{domain}`：文件夹列表及内容数量。
- `POST /api/v1/organization-folders/{domain}`：新建，正文 `{name}`，名称去除首尾空格，最多 80 字符，模块内不可重名。
- `PUT /api/v1/organization-folders/{domain}/{id}`：重命名，正文 `{name}`。
- `DELETE /api/v1/organization-folders/{domain}/{id}`：仅删除文件夹，原内容通过外键 `ON DELETE SET NULL` 回到未分类。
- `PUT /api/v1/organization-folders/{domain}/items`：批量移动，正文 `{itemIds, folderId}`；`folderId=null` 表示移出文件夹。每次最多 500 项，事务内校验全部内容与目标文件夹，任一不存在则拒绝整批操作。

计划列表、题库列表新增 `folder_id`。历史和新建内容默认未分类；页面提供全部、未分类、自定义文件夹，支持与原搜索/状态筛选组合。计划下的任务、已下发任务、题库内题目及组卷引用关系保持不变。数据库迁移为 `V38__organization_folders.sql`。

## 考试中心：每日随机推题

以下路径均以 `/api/v1/exam-daily` 为前缀，`/my` 与 `/sessions/**` 为学员端接口，其余要求 `exam:manage`。时间均按 `Asia/Shanghai` 计算；计划发布后题库、题型、标签、题数、分值、重复策略等规则锁定，只能延长结束日期、调整未来日期的推送/截止时刻、追加参与人。

### 计划管理

| 方法 | 路径 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- |
| `GET` | `/plans` | 计划列表 | 无 | 计划字段、题库名称、可用题数、参与人数、今日生成/提交数、今日状态 |
| `POST` | `/plans` | 新建草稿计划 | `name`、`bankIds`、`questionTypes`、`tags`、`dailyCount`、`scorePerQuestion`、`passScore`、`startDate`、`endDate`、`pushTime`、`deadlineTime`、`randomizeOptions`、`repeatPolicy`、`includeWeekends`，范围 `batchIds`/`businessUnitIds` 与勾选人员 `employeeIds` | 计划 ID |
| `GET` | `/plans/{id}` | 计划详情 | 路径 `id` | 计划字段、`batch_ids`、`business_unit_ids`、`employee_ids`、`participants`、`exclusions`、`today` |
| `PUT` | `/plans/{id}` | 编辑计划 | 同新建；发布后仅允许延长结束日期、追加参与人 | 空 |
| `DELETE` | `/plans/{id}` | 删除草稿 | 路径 `id` | 空；仅 `DRAFT` 可删 |
| `POST` | `/plans/{id}/publish` | 发布并固化参与人快照 | 路径 `id` | 空；没有可推送在职员工时 400 |
| `POST` | `/plans/{id}/pause` | 暂停生成 | 路径 `id` | 空 |
| `POST` | `/plans/{id}/resume` | 恢复生成 | 路径 `id` | 空 |
| `GET` | `/candidates` | 匹配候选人员 | `batchIds`、`businessUnitIds`（逗号分隔）、`keyword`（工号/姓名） | 在职且已开通账号的员工及批次、板块、班级展示字段 |
| `POST` | `/plans/{id}/participants/refresh` | 按当前范围补齐参与人 | 路径 `id` | 新增人数 |
| `PUT` | `/plans/{id}/participants/{employeeId}` | 停止/恢复单个参与人 | `active` | 空 |
| `POST` | `/plans/{id}/exclusions` | 新增排除日期 | `date`、`reason` | 空 |
| `DELETE` | `/plans/{id}/exclusions/{date}` | 删除排除日期 | 路径参数 | 空 |
| `GET` | `/plans/{id}/runs` | 每日生成记录 | 路径 `id` | 最近 90 天 `job_run`：日期、状态、生成/失败人数、错误摘要 |
| `POST` | `/plans/{id}/push` | 立即推送今天 | 路径 `id` | `practice_date`、`participant_count`、`generated`、`failed`、`message`；已生成或正在生成时 `generated=0`，缺人时只补缺失人员 |

范围筛选已下线班级/班级职务；历史计划中遗留的 `CLASS`、`CLASS_POSITION` 范围行会被忽略但不删除。没有批次/板块范围时，勾选人员会以 `EMPLOYEE` 范围保存，保证“刷新参与人”可用。

### 每日生成与状态

- `DailyPracticeScheduler` 每 30 秒扫描 `PUBLISHED` 且在有效期内的计划：周末（计划未含周末）、排除日期记 `SKIPPED`；未到 `push_time` 或已过 `deadline_time` 跳过；其余按 `exam_daily_job_run(plan_id, practice_date)` 唯一键抢占后逐人生成。
- 抽题按计划题库/题型/标签过滤，应用层排除本人已做题，随机种子由「计划 + 日期 + 员工」确定，同一天重跑不换题。题库不足由 `repeatPolicy` 决定：`ALLOW_REPEAT` 循环复用历史题、`REDUCE_COUNT` 能抽多少抽多少、`FAIL` 当天不生成并记录失败原因。
- 会话状态：`PENDING`（待开始）、`IN_PROGRESS`（作答中）、`SUBMITTED`（已提交）、`EXPIRED`（超过截止时刻未提交，由每 60 秒的过期扫描置位）。

### 学员端

| 方法 | 路径 | 用途 | 关键返回 |
| --- | --- | --- | --- |
| `GET` | `/my` | 今日任务与历史 | `is_employee`、`employee`、`today`（含 `remaining_seconds`、`deadline_epoch_ms`、`pass_score`）、`history`（不含今天） |
| `POST` | `/sessions/{id}/start` | 开始/继续作答 | 会话及题目；已提交时直接返回详情 |
| `GET` | `/sessions/{id}` | 取题 | 题目与已保存答案；未提交不返回正确答案与解析 |
| `PUT` | `/sessions/{id}/answers` | 保存单题答案 | `{questionId, answer}`，幂等 |
| `POST` | `/sessions/{id}/submit` | 提交判分 | 幂等；客观题即时判分，多选少选/多选/错选均不得分 |
| `GET` | `/sessions/{id}/result` | 提交后逐题结果 | 得分、正确数、逐题正确答案与解析 |

仅 `EMPLOYEE` 身份可作答；超过截止时刻提交返回 400 且会话置 `EXPIRED`。

### 成绩查询与导出

| 方法 | 路径 | 用途 | 关键入参 | 关键返回 |
| --- | --- | --- | --- | --- |
| `GET` | `/plans/{id}/results` | 分页查询成绩 | `dateFrom`、`dateTo`（`yyyy-MM-dd`）、`keyword`（工号/姓名）、`status`（`PENDING`/`IN_PROGRESS`/`SUBMITTED`/`EXPIRED`）、`page`（默认 1）、`size`（默认 20，最大 100） | 分页结构，`records` 含 `employee_no`、`employee_name`、`batch_name`、`practice_date`、`question_count`、`correct_count`、`total_score`、`status`、`submitted_at` |
| `GET` | `/plans/{id}/results/export` | 按当前筛选导出 Excel | 同上（不分页） | `.xlsx` 文件流，列：工号、姓名、批次、练习日期、题数、正确数、得分、状态、提交时间 |

导出没有匹配数据时返回 400「当前筛选条件下没有可导出的练习成绩」，不生成空文件；日期格式错误返回 400，结束日期早于开始日期返回 400。
