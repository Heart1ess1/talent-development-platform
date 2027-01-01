# AI Agent 项目交接文档

面向下一个接手本仓库的 AI agent。读完本文应能直接：本地跑起来、改一个功能、按规则提 PR、按受控流程发布。本文所有结论均来自仓库代码与现有文档，不确定的地方标注「需确认」。

## 0. 先看结论（10 行速览）

- 仓库：<https://github.com/Heart1ess1/talent-development-platform>，主分支 `origin/main`，当前基线 `main@90260d4`（PR #104 圣诞主题）。
- 本地启动入口是 `D:\work\talent-platform-tools\start-talent-platform.ps1`（仓库外）：MySQL Docker → 后端 8080 → 前端 **5273** → 打开浏览器。
- 手工启动：`docker compose up -d` → `backend` 下 `mvn spring-boot:run` → `frontend` 下 `pnpm dev`（默认 5173，与启动器不同）。
- 构建生产包必须带 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`，否则 `TaskControllerTest` 中文断言乱码失败（`pom.xml` 未固定编码）。
- 数据库迁移在 `backend/src/main/resources/db/migration/`，当前最高 **V76**，共 76 个脚本；只能新增，不能改已执行的脚本（含注释）。
- 权限 = 权限点 + 数据范围（`SELF/MENTORED/STATION/AREA/ALL`），后端 `permissions.require()` + `permissions.requireEmployee()` 强制；前端菜单隐藏不是安全边界。
- 新增页面必须同时改 `SecurityConfig`（一级路径直链）与 `SpaController`（多段路径白名单），否则 401 / 404。
- 发布链路：本地构建 → scp 上传 → 数据库备份并校验 → 生成 CDN 候选 → 公网校验 → 激活 → `verify.sh` 核验。
- 硬红线：不删除/覆盖服务器既有文件；异常立即停止；必须先备份且校验通过；密钥与私钥由负责人线下提供。
- 当前工作区是 **detached HEAD**，且有 4 个未提交的 `docs/releases/*.md`（详见第 10 节），接手第一件事是处理它们。

## 1. 业务是什么

### 1.1 一句话定位

新员工"一人一画像"培养管理平台：把新员工从入职到定岗的培养过程（人员档案、课程签到、任务闯关、考试、每日练习、月/季度评价、请假、文件）集中管理，并按站点/板块/班级/导师的数据范围做权限隔离。

### 1.2 谁在用、解决什么问题

| 角色 | 真实身份 | 主要诉求 |
| --- | --- | --- |
| `EMPLOYEE` | 新员工 | 看本人培养画像与进度、签到、交任务、考试/每日练习、请假、申报加分、看本人已发布评价 |
| `MENTOR` | 技能导师 / 技管老师 | 只看所带员工，提交技能导师、技管老师两维评价 |
| `STATION_MANAGER` | 服务站站长 | 只看本站点员工，提交站长评价、审批本站点 0.5 天请假 |
| `AREA_MANAGER` | 区域经理 | 看管辖区域站点员工，提交区域经理评价、参与 1 天及以上请假或签 |
| `TRAINING_ADMIN` | 培训管理员（兼班主任/培训负责人） | 课程、签到、任务、题库考试、每日练习、评价配置、文件管理、下载审批、带班班级的班主任评价、培训口请假审批 |
| `ADMIN` | 管理员 | 人员台账与账号、基础数据、调站审批、审计、业务配置 |
| `SUPER_ADMIN` | 超级管理员 | 管理员全部能力 + 管理员账号、全站节日主题、删除类高危操作 |
| `TRAINING_DIRECTOR` | 历史角色 | 仅保留在 `KNOWN_ROLES`；后端只给人员只读、文件查看、请假查看、画像查看（**不含 `evaluation:view`**），前端只放行工作台/人员/流动/请假/个人资料/文件；`permissions-matrix.md` 未列该角色 |

权限细节和每一处特殊规则以 [permissions-matrix.md](permissions-matrix.md) 为唯一口径，不要凭角色名猜。

### 1.3 核心对象与落库表

| 业务对象 | 主要表 | 说明 |
| --- | --- | --- |
| 账号 / 多身份 | `sys_user`、`sys_user_role` | 一个账号可有多个角色，请求只使用"当前生效身份"；`security_version` 用于让旧 JWT 失效 |
| 员工画像 | `employee` + 各业务表聚合 | 画像不是一个物理表，由 `EmployeePortraitService` 聚合任务/课程/考试/评价/轨迹 |
| 培养批次 | `talent_batch` | 评价方案、绩效分组、考试范围的主要维度 |
| 所属板块 | `business_unit` | 画像考试排名、任务评分范围、考试范围的维度 |
| 服务站 | `service_station` | 站长范围、请假审批、调站申请的维度 |
| 班级 / 班级职务 | `dictionary_item`（`type_code=CLASS` / 班级职务） | 没有独立班级表；班主任评价按 `employee.class_id` + `training_admin_class_scope` |
| 导师 | `employee.mentor_user_id`（技管老师）、`employee.skill_mentor_user_id`（技能导师） | 两个维度分别计分 |
| 课程 / 场次 / 签到 / 课件 | `course`、`course_session`、`course_enrollment`、`attendance`、`course_material`、`course_material_view_session` | 课件只出水印预览，不提供原件下载 |
| 培养计划 / 任务 | `training_plan`、`training_plan_task`、`challenge_task`、`task_assignment`、`task_submission`、`task_attachment`、`task_reviewer`、`task_reviewer_scope(_member)` | 任务评分按批次/板块/班级范围匹配评分人，多评分人取平均 |
| 考试 / 题库 / 每日练习 | `exam_question_bank`、`exam_paper`、`exam_plan`、`exam_assignment`、`exam_attempt`、`exam_answer`、`exam_proctor_event`、`exam_daily_*` | 客观题自动判分；整场结束才对员工发布成绩；每日练习独立于考试计划 |
| 评价模板 / 方案 | `evaluation_template`、`score_scheme`、`evaluation_template_source_weight`、`score_scheme_source_weight`、`evaluation_template_qualitative_dimension/role`、`score_scheme_qualitative_dimension/role` | 均有 `period_type`（MONTH/QUARTER）与 `dimension_version`（1=旧六维，2=八维+可选定性第九维） |
| 评价任务 / 结果 | `evaluation_rating_task`、`evaluation_rating_reviewer`、`evaluation_reviewer_scope_rule(_member)`、`monthly_evaluation`、`quarter_evaluation`、`score_summary`、`monthly_station_weight` | 月评快照发布后锁定，重开才可改；`score_summary.qualitative_score` 是定性维度得分 |
| 定性评价（第九维） | `qualitative_review`、`qualitative_review_score`、`qualitative_review_tag` | 打分与标签明细；`task_type=MONTH|QUARTER` 区分 task_id 指向两张任务表。画像标签的字典值是 `dictionary_item` 的 `QUALITATIVE_POSITIVE_TAG` / `QUALITATIVE_NEGATIVE_TAG` |
| 答辩 | `defense_task`、`defense_session`、`defense_result` | 月度答辩任务与季度答辩场次 |
| 加扣分 | `evaluation_adjustment_category`、`adjustment_task`、`adjustment_claim`、`score_adjustment` | 也是按月/季度分层（`period_type` + `period_key`） |
| 绩效 ABC | `monthly_performance_group/scope/member`、`quarterly_performance_group/member`、`performance_ratio_config` | 组表降级为「内部结算表」：由结果中心发布成绩时自动建组结算，月度与季度同构；比例配置按周期类型全局默认 + 批次覆盖 |
| 请假 | `leave_request`、`leave_request_version`、`leave_action`、`leave_approval_stage`、`leave_reminder`、`leave_draft` | 半天制 + 多级审批 + 销假 |
| 位置报备 / 调站 | `employee_location_report`、`station_change_request` | 报备不改归属；调站审批通过才改 |
| 文件中心 | `managed_file`、`managed_file_scope`、`file_download_request`、`file_download_token`、`file_download_log`、`stored_file`、`object_upload_ticket` | 私有存储 + 一次性下载链接 |
| 历史成绩导入 | `history_import_batch`、`history_import_row`、`legacy_exam(_result)`、`legacy_evaluation(_component)` | 发布后只读 |
| 审计 / 设置 | `operation_log`、`app_setting`、`dictionary_item` | `app_setting` 目前主要存节日主题键值 |

## 2. 技术栈与目录

### 2.1 技术栈（以 `backend/pom.xml`、`frontend/package.json` 为准）

- 后端：Java 17、Spring Boot 3.5.15、Spring Security、MyBatis-Plus 3.5.16、Flyway（`flyway-mysql`）、JWT（jjwt 0.12.6）、EasyExcel 4.0.3、PDFBox 2.0.37、OFDRW 2.3.9、阿里云 OSS SDK 3.18.2。
- 前端：Vue 3.5.39、TypeScript 5.9.2、Vite 7.3.6、Pinia 3.0.3、Vue Router 4.5.1、Element Plus 2.14.2、ECharts 6.1.0、Vitest 3.2.7。
- 数据库：MySQL 8.4（本地 Docker Compose）。
- 桌面启动器：.NET 8 Windows Forms（`launcher/`）。
- 部署：阿里云 ECS + Docker Compose + Nginx + 私有 OSS + 公共 OSS/CDN（`deploy/aliyun/`）。

### 2.2 目录职责

```text
backend/                  Spring Boot 服务：/api/v1 接口 + 生产静态资源 + Flyway 迁移
  src/main/java/com/talent/platform/
    auth/ common/ security/            登录、统一响应、JWT、权限、审计、SPA 转发
    employee/ importer/ master/        人员、导入导出、批次/板块/站点/字典
    course/ training/ task/            课程签到、培养计划、任务与任务评分
    exam/                             题库、试卷、考试计划、作答、判分、每日练习
    evaluation/ history/              模板方案、月/季评价、加扣分、答辩、绩效、历史导入
    leave/ movement/ station/         请假、位置报备、调站申请与审批
    file/ storage/                    文件中心、私有存储抽象（本地/OSS）、上传票据
    dashboard/ schedule/ theme/ user/ 概览、排期、节日主题、账号
  src/main/resources/                 application.yml、db/migration、Excel 模板
  src/test/java/                      单元/切片测试 + 需环境变量门控的集成测试
frontend/                 Vue SPA；src/router.ts 是页面入口，src/api.ts 是请求层
launcher/                 .NET 8 Windows Forms 启动器源码（发布包一键启动）
deploy/aliyun/            ECS 部署：Dockerfile、Compose、Nginx、备份、候选、激活、验收脚本
docs/                     需求、API、权限、代码导览、发布记录、本交接文档
docker-compose.yml        本地 MySQL 8.4
CONTRIBUTING.md           Git / PR / 发版规则
```

- 后端 44 个 Controller，多数直接用 `JdbcTemplate` 写 SQL，账号实体走 MyBatis-Plus。
- 前端生产产物会被 `backend/pom.xml` 以 `../frontend/dist` → `static` 打进 JAR。
- `data/`、`outputs/`、`release/`、`frontend/dist/`、`backend/target/`、`launcher/bin|obj|publish/` 均为本地产物，已被 `.gitignore` 忽略。

## 3. 本地怎么跑起来

### 3.1 推荐方式：工具目录启动器（仓库外）

位置：`D:\work\talent-platform-tools\`

```powershell
# 启动（会在新窗口分别拉起后端与前端，日志写到 tools\logs）
powershell -ExecutionPolicy Bypass -File D:\work\talent-platform-tools\start-talent-platform.ps1

# 停止（停止 5273 与 8080 进程，并 docker compose stop；数据卷保留）
powershell -ExecutionPolicy Bypass -File D:\work\talent-platform-tools\stop-talent-platform.ps1
```

脚本实际做的事：

1. 检查 `8080/5273` 是否已在跑，已在跑且健康就只打开浏览器，不重复启动。
2. 检查前端端口是否可绑定；若落入 Windows 端口排除段，自动用管理员权限修复（见 10.1）。
3. 拉起 Docker Desktop，`docker compose up -d`，等待 MySQL `healthy`（最长 150 秒）。
4. 新窗口执行 `mvn.cmd -o spring-boot:run`（**离线模式**，依赖未缓存会失败）。
5. 新窗口执行 `npm.cmd run dev -- --port 5273 --strictPort`。
6. 等 `/actuator/health` 为 `UP` 与 `http://localhost:5273/` 返回 200，再打开浏览器。

访问：前端 `http://localhost:5273`，后端 `http://localhost:8080`。

**为什么是 5273 而不是 Vite 默认 5173**：这台机器上 `5173` 会被 Windows/Hyper-V（WinNAT）动态保留段占用，Vite 启动直接报 `listen EACCES: permission denied`。启动器因此固定 `5273` 且加 `--strictPort`（宁可失败也不静默换端口，避免与健康检查、浏览器地址不一致），并把 5273 登记为"受管端口排除"防止重启后被系统再次抢走。当前 `netsh int ipv4 show excludedportrange protocol=tcp` 中可见 `5273 *`（`*` 表示人工登记），该端口在登记后仍可被显式绑定；**不要删这条排除记录，也不要把脚本改回 5173**。

### 3.2 手工方式（不用启动器）

```powershell
# 1) 数据库（MySQL 8.4，库 talent_platform，账号 talent / talent_dev，root / root_dev）
cd D:\work\talent-platform
docker compose up -d

# 2) 后端（8080）
cd backend
$env:JAVA_TOOL_OPTIONS='-Dfile.encoding=UTF-8'
mvn spring-boot:run

# 3) 前端（新终端；vite.config.ts 默认 5173，/api 代理到 8080）
cd frontend
corepack pnpm install --frozen-lockfile
corepack pnpm run dev
```

- 前端包管理器以 `pnpm` 为准（仓库同时存在 `package-lock.json` 与 `pnpm-lock.yaml`，但 `build-production.ps1` 用 pnpm，别混用 npm 装依赖）。
- 开发环境的 CORS 默认只允许 `http://localhost:5173`；用 Vite 代理时是同源请求，不受影响。若直连 5273 调 API，需要设 `CORS_ORIGINS`。
- 演示账号（`DEMO_USERS_ENABLED=true` 时自动创建，仅本地）：`employee` / `admin` / `trainadmin` / `mentor`（密码 `12345678`）、`superadmin`（`superadmin`）。首次登录强制改密。

### 3.3 构建与编码（必读）

`backend/pom.xml` **没有**设置 `project.build.sourceEncoding`，Windows 默认平台编码是 GBK，编译含中文字面量的测试时会出现乱码断言失败（典型是 `TaskControllerTest` 里的"任务""提交记录""成果说明"）。因此所有构建/测试命令前都要设置：

```powershell
$env:JAVA_TOOL_OPTIONS='-Dfile.encoding=UTF-8'
$env:MAVEN_OPTS='-Dfile.encoding=UTF-8'
```

看到 Maven 输出 `platform encoding: UTF-8` 才算生效。根治办法是在 `pom.xml` 固定编码（见第 10 节待办），目前尚未做。

### 3.4 常用命令

```powershell
docker compose up -d                 # 起 MySQL
docker compose ps                    # 看容器与健康状态
docker compose logs mysql            # 看数据库日志
cd backend;  mvn test                # 后端测试（集成测试默认跳过）
cd frontend; pnpm run test           # 前端 Vitest
cd frontend; pnpm run build          # vue-tsc + vite build
dotnet build launcher/TalentPlatformLauncher.csproj -c Release   # 启动器
```

## 4. 数据库与迁移

### 4.1 现状

- 迁移目录：`backend/src/main/resources/db/migration/`，从 `V1` 到 **`V76`**，共 76 个脚本。
- 当前版本关键迁移：V52 月度绩效、V53 多角色、V55 每日练习、V59 文件中心、V61 请假多级审批、V64 季度模板与季度评价、V65 加减分工作流、V68 季度评分任务、V69 季度绩效、V70 八维评价、V71 带班班级、V74–V76 节日主题。
- 结构由 Flyway 在应用启动时自动执行；没有引入 flyway-maven-plugin 的常规流程，也没有 CLI 包装脚本。

### 4.2 迁移规则

1. **只新增，不改已合并的迁移**。Flyway 校验的是整个文件的 checksum，改一个空格、改一句注释都会导致 `Migration checksum mismatch`。
2. 需要改注释/索引/字段说明时，**新建** `V77__xxx.sql`。
3. 若某环境执行过被改写的迁移（历史案例：V75 在分支内被重写过），按 [README.md](../README.md) 的说明处理：先备份数据库，再 `DELETE FROM flyway_schema_history WHERE version='75';` 后重启，或临时用 flyway-maven-plugin `repair`。
4. 涉及删字段、清洗数据、不可逆操作，必须在 PR 里写风险和回滚方案。
5. **迁移一旦上生产就只能前滚**：库到 V76 后，不含 V74–V76 的旧 JAR 会因 Flyway 校验失败起不来（见 `docs/releases/2026-12-21-christmas-theme.md`）。

### 4.3 数据口径（容易算错的地方）

- **请假半天制**：按北京时间上午/下午各计 0.5 天，含周末节假日；结束时间恰为 12:00 不计下午，恰为 00:00 不计次日。0.5 天由站长审批；1 天及以上站长通过后，区域经理与培训管理员**同级或签**（任一通过即闭环）。未分配服务站的员工不限时长，自选培训管理员审批。详见 [leave-management-guide.md](leave-management-guide.md)。
- **评价八维**：`EXAM`（考试）、`TASK`（任务）、`STATION`（站长）、`SKILL_MENTOR`（技能导师）、`TECH_MANAGER`（技管老师）、`AREA_MANAGER`（区域经理）、`CLASS_TEACHER`（班主任）、`DEFENSE`（答辩）。以 `EvaluationService.EIGHT_COMPONENTS` 与 `frontend/src/evaluation/model.ts` 为准。
- **排名口径**：画像考试成绩名次按 `plan_id + employee.business_unit_id`（同场同**板块**）分区，按百分制降序、同分并列占位；板块为空归入同一"未分配板块"组；板块内只有 1 人时前端显示"暂无排名"。见 `EmployeePortraitQuery.publishedExamRanking/legacyExamRanking`。
- **评分人默认指派**：站长取当期实际在站站点的启用站长；技能导师/技管老师取员工档案字段；区域经理取覆盖在站站点的区域经理；班主任取 `class_id` 绑定的培训管理员；`EXAM/TASK/DEFENSE` 自动汇总不产生评分任务。显式任务优先于默认推导。
- **多评分人**：同一评分项多人全部提交后取平均；未齐不形成正式分。
- **绩效 ABC**：等级在结果中心发布成绩时同一事务结算（`PerformanceSettlementService`），月度/季度同构；参评范围＝本批次在培且本期已有汇总的人，任一人成绩未发布就整批回滚。比例命中「批次覆盖 → 周期类型全局默认 → 20/70/10」（`performance_ratio_config`，配置页 `/evaluation/config/performance-ratios`），只影响之后新建的组，已发布期间以 `distribution_snapshot` 为准。排名口径：同期间同批次综合分两位小数降序，目标人数按比例取整后按余数分配，同分同档进入较高档、零名额档跳过，`tieExpanded=true` 表示并列扩档。只发成绩不发等级需管理员显式勾选并填原因（`PUBLISH_SCORE_WITHOUT_GRADE` 审计）；历史「有成绩没等级」标「无等级（历史）」，由管理员逐期间补算（`BACKFILL_PERFORMANCE_GRADE` 审计）。

## 5. 权限模型

### 5.1 权限点 + 数据范围

- 权限点常量：`backend/.../security/Permissions.java`；角色→权限集合：`PermissionService.permissions(role)`。
- 数据范围：`SELF`（员工本人）、`MENTORED`（所带员工）、`STATION`（站长绑定站点）、`AREA`（区域经理绑定区域）、`ALL`（培训管理员/管理员/超管）。
- 账号可有多个身份，`sys_user_role` 记录，请求只用一个"当前生效身份"，身份之间不继承、不合并。
- 权限点清单与逐条特殊规则见 [permissions-matrix.md](permissions-matrix.md)（这是唯一权威表，本文不复制）。

### 5.2 后端怎么用

```java
// 1) 只校验权限点
permissions.require(Permissions.EMPLOYEE_READ);

// 2) 校验"这个员工在当前数据范围内"（ALL 直接放行）
permissions.requireEmployee(employeeId);

// 3) 列查询用 SQL 片段拼数据范围
var filter = permissions.employeeFilter("e");   // filter.sql() + filter.args()
```

真实写法（`EmployeePortraitController`）：

```java
private void access(long id){
  permissions.require(Permissions.EMPLOYEE_PORTRAIT_VIEW);
  permissions.requireEmployee(id);
}
```

要点：

- 两个方法都抛 `AccessDeniedException`，由 `GlobalExceptionHandler` 转成统一响应；不要自己写角色字符串判断绕过。
- `requireEmployee` 对 `EMPLOYEE` 只校验 `employee.user_id = 当前用户`；对 `MENTORED` 同时校验 `mentor_user_id` 或 `skill_mentor_user_id`。
- 前端 `meta.permission` 只是体验层；`routerAccess.ts` 里的 `allowedRoles` 是"没有该权限点但属于自助场景"的逃生口（例如员工访问 `/leave-requests`），**不要**据此认为后端也放开了。

### 5.3 SPA 路由白名单（高频 401/404 坑）

两处必须同时维护：

1. `security/SecurityConfig.java`：`permitAll()` 里逐个列出前端一级路径（`/dashboard`、`/employee-directory`、`/evaluation/**`、`/files/**`、`/my-portrait`、`/dictionaries` 等）。**新增一级页面不加这里 → 直链/刷新返回 401。**
2. `common/SpaController.java`：单段路径 `/{path}` 统一 forward 到 `index.html`；多段路径只白名单 5 个前缀：`/courses/**`、`/exams/**`、`/evaluation/**`、`/files/**`、`/training-plans/**`。**新增其它前缀的多段路由（如 `/reports/detail`）不加这里 → 404。** 改这里同时补 `SpaControllerTest`。

反向要求：`/api`、`/actuator`、`/assets` 不能被转发吞掉，未知深层路径仍应走前端路由（返回 `index.html`）而不是 500。

## 6. Git 与协作流程

### 6.1 分支与提交

```powershell
git switch main
git pull
git switch -c feat/your-change        # 或 fix/、docs/、refactor/
# ...改代码...
git status
git diff
git add <只加本次相关文件>
git commit -m "Fix xxx"               # 一事一提交，说明"为什么改"
git push -u origin feat/your-change
```

- 不要直接向 `main` 提交；不要强制推送；不要用删除历史"试一试"。
- 只提交与本次任务相关的文件；`outputs/`、`data/`、`release/`、`dist/`、`target/`、`node_modules/`、`.env`、备份、真实用户数据一律不提交。
- 提交信息用英文动词或清晰中文，禁止 `update`、`fix`、`临时提交`。

### 6.2 PR

- 模板：`.github/PULL_REQUEST_TEMPLATE.md`（变更说明 / 验证方式 / 影响范围 / 合并前检查）。
- PR 描述必须写：为什么改、改了什么、怎么验证、是否涉及迁移/权限/安全/发布包/环境变量。
- **合并前做一次只读复核**：至少自己按 `outputs/PR合并前验证流程与模板.md` 的口径核对"改了什么、有没有多余文件、测试是否覆盖改动点"；同类历史报告在 `outputs/PR*9x-验证报告*.md`。
- **合并由项目负责人操作**，agent 不要自行 merge 到 `main`，也不要在未授权时推送发布分支。

## 7. 发布流程（生产）

生产域名 `https://yryhx.cn`，静态资源 `https://static.yryhx.cn`，ECS 上应用目录 `/opt/talent-platform`，数据盘 `/data/talent-platform`。服务器地址、SSH 账号与私钥、数据库口令、OSS 凭证**由负责人线下提供**，本文不记录。

### 7.1 标准链路

```powershell
# 1) 本地构建（必须带 UTF-8 环境变量；产出 JAR + 前端 dist/assets + SHA256）
$env:JAVA_TOOL_OPTIONS='-Dfile.encoding=UTF-8'
$env:MAVEN_OPTS='-Dfile.encoding=UTF-8'
powershell -ExecutionPolicy Bypass -File deploy/aliyun/build-production.ps1 -AssetBase "https://static.yryhx.cn/"
```

```powershell
# 2) 上传（二进制先打归档再 scp，避免 PowerShell 管道损坏 tar 流）
scp <build-production.ps1 打印的 JAR 路径> root@<ECS>:/tmp/talent-platform.jar
tar -C frontend\dist\assets -cf assets.tar .
scp assets.tar root@<ECS>:/tmp/assets.tar
```

```bash
# 3) 服务器：备份 + 校验（备份脚本自带 gzip -t 与 .sha256）
cd /opt/talent-platform
sudo RETENTION_DAYS=3650 bash backup-mysql.sh
sha256sum -c /data/talent-platform/backups/mysql/<备份文件>.sql.gz.sha256
gzip -t /data/talent-platform/backups/mysql/<备份文件>.sql.gz

# 4) 解包静态资源并核对
mkdir -p /tmp/talent-platform-assets && tar -xf /tmp/assets.tar -C /tmp/talent-platform-assets
sha256sum /tmp/talent-platform.jar          # 必须与本机一致

# 5) 生成 CDN 候选（要求 /data 已挂载；上传静态资源到公共 OSS，并原子更新 staging/cdn-ready）
sudo bash prepare-cdn-release.sh /tmp/talent-platform.jar /tmp/talent-platform-assets cdn-$(date +%Y%m%d-%H%M)-pr<N>

# 6) 公网校验候选（切换前）
curl -sI https://static.yryhx.cn/assets/<新主JS>   # 200 + text/javascript + max-age=31104000
curl -sI https://yryhx.cn/actuator/health          # 200 {"status":"UP"}
curl -s -o /dev/null -w '%{http_code}' https://yryhx.cn/api/v1/auth/me   # 401

# 7) 激活（失败自动回滚；重建 app 期间会有 3 次左右短暂 502）
sudo bash activate-cdn-release.sh
#   或显式指定候选：sudo bash activate-cdn-release.sh /data/talent-platform/releases/staging/cdn-xxx

# 8) 核验（脚本会调 docker compose，按服务器权限决定是否加 sudo）
sudo bash verify.sh
docker compose ps
sha256sum /opt/talent-platform/talent-platform.jar      # 与候选一致
curl -fsS http://127.0.0.1/actuator/health
curl -fsS https://yryhx.cn/actuator/health
```

核验还要覆盖：首页引用的主 JS 是新哈希且公网 200；Flyway 版本与迁移条数；`docker compose ps` 只重建 `app`；应用日志近 10 分钟 `ERROR`/`Exception` 为 0；受影响的深层路由刷新 200。

### 7.2 硬红线（违反即停）

1. **不删除、不覆盖服务器既有文件**：旧候选目录、历史 JAR、`.env`、数据库备份一律保留；`prepare-cdn-release.sh` 只新增候选并原子改指 `cdn-ready`。
2. **任何异常立即停止**：备份校验失败、哈希不一致、健康检查不通过、迁移报错、候选校验失败，都停下来记录证据，不要"再试一次就上线"。
3. **必须先备份并校验**：`/data` 未挂载时脚本会拒绝执行；不要为了"快"跳过备份或用旧备份直接覆盖线上库。
4. **迁移只能前滚**：库版本高于 JAR 会导致启动失败；回退前先确认 JAR 是否包含对应迁移。
5. 不在文档、聊天、提交里出现密码、密钥、AccessKey、私钥内容或完整签名 URL。
6. 发布授权由负责人给；不要自行决定发布窗口、数据库结构变更或生产数据修复。

### 7.3 发布记录

- 每次发布在 `docs/releases/YYYY-MM-DD-<主题>.md` 写：待发布提交、JAR SHA-256、备份文件与哈希、候选目录、回退目录、验收结果、未验证项、回退方式。可参照 `docs/releases/2026-12-21-christmas-theme.md`。
- `outputs/` 已被忽略，仅作临时证据，**不要**把发布记录只写在 `outputs/`。

## 8. 测试策略

### 8.1 两类测试

| 类型 | 特征 | 运行方式 |
| --- | --- | --- |
| 单元/切片测试 | 直接 new 服务或 Mock Controller，不连库，绝大多数测试属于此类 | `cd backend; mvn test` |
| 集成测试 | `@SpringBootTest` + 真 MySQL，类上有 `@EnabledIfEnvironmentVariable(...)` 门控 | 需设置对应 `*_TEST_DB_URL` 才执行，否则**静默跳过** |

集成测试的环境变量（按测试类）：

```text
ADJUSTMENT_TEST_DB_URL        评价八维/评分人例外/模板周期/加减分/带班班级
AUTOMATION_TEST_DB_URL        评价自动化
ABC_TEST_DB_URL               月度绩效 ABC
QUARTER_TEST_DB_URL           季度评价
QUARTER_PERFORMANCE_TEST_DB_URL 季度绩效
DEFENSE_TEST_DB_URL           月度答辩、季度答辩按场次一键发布
LEAVE_TEST_DB_URL             请假、账号删除
ROLE_TEST_DB_URL              多角色、人员台账
PORTRAIT_TEST_DB_URL          画像考试名次
ASSIGNMENT_TEST_DB_URL        课程场次安排
STATION_IMPORT_TEST_DB_URL    站长/区域经理批量导入
EXAM_DELETE_TEST_DB_URL       考试删除的跨来源（PLAN/LEGACY）校验
QUALITATIVE_TEST_DB_URL       定性评价（第九维）：模板配置、推送解析、四维打分、板块平衡算分、画像标签、结果导出
EVALUATION_BATCH_TEST_DB_URL  结果中心一键发布（EvaluationBatchPublishIntegrationTest）
```

定性评价相关文件（都在 `evaluation/`）：`QualitativeEvaluationService/Controller`（打分、标签、画像、明细）、`QualitativeScoreService`（raw → 板块均值 → k 平衡）、`QualitativeTemplateRules`（四维/角色/冲突矩阵校验）、`QualitativeTagController`（标签字典维护，`evaluation:manage`）、`QualitativeAssignmentService`（多角色推送解析）、`QualitativeBalanceRules` 口径集中在方案 `outputs/定性评价方案.md`。前端在 `src/evaluation/qualitative.ts`（口径与请求）、`views/evaluation/MyEvaluationTasksView.vue`（四维打分 + 标签）、`views/evaluation/QualitativeTagSettingsView.vue`（标签维护）、`components/employeePortrait/PortraitEvaluationPanel.vue`（画像定性区块）。

示例（务必用一次性库，不要指向生产或本地开发库）：

```powershell
docker exec -i <mysql容器> mysql -uroot -proot_dev -e "CREATE DATABASE IF NOT EXISTS talent_it DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
$env:JAVA_TOOL_OPTIONS='-Dfile.encoding=UTF-8'
$env:ADJUSTMENT_TEST_DB_URL='jdbc:mysql://localhost:3306/talent_it?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
cd backend
mvn -q -Dtest=EightDimensionEvaluationIntegrationTest test
```

注意：

- 集成测试会写业务夹具（部分非事务、不自动清理），同一库重复跑可能相互干扰；跑完建议删库重建。
- 表结构由应用上下文启动时的 Flyway 自动建立；若复用一个已建表的库，Flyway 只做校验。
- 前端：`pnpm run test`（Vitest），`pnpm run build`（`vue-tsc` + 打包，会暴露类型错误）。

### 8.2 已知的既有失败（不要误判）

- `TaskControllerTest` 在未设置 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8` 的 GBK 环境下，2 处中文断言会乱码失败。这是**既有环境问题**，不是你的改动引入；设置环境变量后应通过。
- 前端构建会出现 `@vueuse/core` 的 PURE 注释位置警告与 chunk > 500 kB 警告，属已知、不影响产物。

## 9. 已知的坑与历史决策

1. **端口保留段**：Windows/Hyper-V（WinNAT）会随机把整段端口登记为排除段，应用监听时报 `EACCES`。启动器处理方式：检测 → 提权停 `winnat` → `netsh int ipv4 add excludedportrange protocol=tcp startport=<port> numberofports=1` → 重启 `winnat`；失败时给出的手工命令是 `net stop winnat; netsh ...; net start winnat`。前端因此固定 5273（见 3.1）。
2. **SPA 深层路径**：`SpaController` 只放行 5 个一级前缀的任意深度；新增多段路由必须同步白名单并补测试，否则刷新 404（历史事故：评价路由重构后 `/evaluation/config/templates` 等 8 条深链 404，PR #103 修复）。
3. **评价只支持八维**：六维（`MENTOR`/`TRAINING`）已下线。`dimension_version < 2` 的模板/方案在刷新草稿、发布、评分、加减分计分处都会被 400 拒绝；**存量六维草稿不能"刷新一下就好"，必须新建八维模板重新应用并发布**。历史 `score_summary` 快照保留旧语义，不改写。
4. **`evaluation_template` / `score_scheme` 的周期分层**：两者都有 `period_type`，季度只匹配 `QUARTER`，**不会回退到月度方案**；`score_adjustment` 也按 `period_type + period_key` 分层，月度求和必须带 `period_type='MONTH'`，否则季末月的季度流水会被重复计入月度分。
5. **多身份**：主身份由超管指定，登录默认用它；同一请求只用当前身份，切换身份等于换一套权限与数据范围。撤销身份前要处理未结职责（审批、评分、导师/站点范围）。
6. **账号与令牌**：停用、改角色、重置密码都会递增 `security_version`，旧 JWT 立即失效；`must_change_password` 由 `PasswordChangeFilter` 强制只能访问改密相关接口。
7. **人员导入**：整批校验，任一行错误整批不写；导入创建的员工账号默认停用、首次登录强制改密；批量导入不自动变更已有账号的姓名/启停/密码。
8. **请假的"半天"与"或签"**：最容易算错；前端展示的天数、审批层级都由后端按 4.3 的规则给，不要在页面上自己再算一遍。
9. **手机号数据质量（禅道式待补）**：`employee.phone` 是选填、无格式校验、员工可自助改；2026-12-27 生产只读统计为在职 103 人、非空 103、格式有效 102（1 人误填）。做短信/提醒类需求前必须先确认号码覆盖率并生成"待补手机号"名单。
10. **`frontend/dist` 与 CDN**：JAR 内也带一份 `static/`，但生产静态资源由 `static.yryhx.cn`（公共 OSS + CDN）承载，Nginx 只承载 HTML 与 API。所以生产必须用 `build-production.ps1 -AssetBase "https://static.yryhx.cn/"` 构建；随手 `mvn package` 出来的 JAR 会引用相对 `/assets`，上线后静态资源可能取不到。
11. **上传二进制**：PowerShell 直接把二进制管道给 scp/tar 会损坏流（历史事故：`tar: Cannot open: File exists`）。规则：本地打 tar → scp 归档 → 服务器 `tar -xf`。
12. **启动器离线 Maven**：工具脚本用 `mvn -o spring-boot:run`（离线模式）。本机 Maven 仓库缺依赖时会直接失败；先用在线命令补齐依赖（如 `mvn -q dependency:go-offline`），再按原脚本启动，不要擅自改脚本的启动方式。
13. **首页待办状态文案**：`frontend/src/views/DashboardView.vue` 的 `statusLabel` 是请假文案优先的映射，`PENDING` 显示为"待返回／销假"。每日练习的 `PENDING` 也套用这张表，因此首页标签文案是错的（见第 10 节待办）。
14. **`TRAINING_DIRECTOR`**：仍在 `KNOWN_ROLES`，但前端只放行少数页面、后端无管理权限；`permissions-matrix.md` 未列该角色，遇到它时以代码为准并补文档。
15. **文档漂移**：`docs/codebase-guide.md`、`README.md` 仍写 Vite 5173 与旧页面结构；以代码和本交接文档为准。
16. **定性评价的字典白名单**：两个标签 `type_code`（`QUALITATIVE_POSITIVE_TAG` / `QUALITATIVE_NEGATIVE_TAG`）必须注册在 `DictionaryController.types()` 里，否则 `definition()` 直接抛 404；培训管理员没有 `master:manage`，标签维护只能走 `/api/v1/evaluation/qualitative/tags`（`evaluation:manage`），**不要放开 `master:manage`**。
17. **定性评价月/季两条链路靠 `task_type` 区分**：`qualitative_review.task_id` 指向 `evaluation_rating_task`（月度）或 `evaluation_quarter_rating_task`（季度），两张表自增 id 会撞号，任何读 `qualitative_review` 的 SQL 都必须带 `task_type` 条件；月度与季度分互不复用。
18. **定性评价不影响既有八维口径**：标签只写 `qualitative_review_tag`，不改 `total_score` 与四维明细；`qualitative_review.score` 维度按"只算已提交的人"聚合（`raw`），**不能复用 `completedAverage`**（那是"必须交齐"的口径）。
19. **区域经理路由白名单**：`routerAccess.ts` 里区域经理只放行 `/evaluation`、`/evaluation/run/scoring`、`/evaluation/my-tasks`；新增评价页面（如 `/evaluation/config/qualitative-tags`）默认会被重定向回 `/dashboard`，属预期行为，别误判为路由 bug。
20. **整场统一截止时间（V81）**：`score_scheme.due_at`（DATETIME，可空）是「整场」口径——同一方案本期生成的**所有**评分任务（含定性评价）共用一个 `due_at`，取的是**具体年月日时分**，不再有「当月第 N 日 / 季末月第 N 日」的相对语义。优先级：接口显式传参（日历窗口）> 方案 `due_at` > 本周期最后一天 `23:59:59` 兜底。落点是 `EvaluationAssignmentService.dueOf(scheme,month,explicit)`（按员工方案在循环内算，不要退回循环外的一次性 `effectiveDue`）。
21. **模板不保存默认截止时间**：`evaluation_template` 不再写 `qualitative_due_day`，截止时刻只在 `POST /evaluation/templates/apply` 传 `dueAt` 落到方案上；草稿改截止时刻走 `PUT /evaluation/schemes/{id}/deadline`（仅 `DRAFT`，已发布返回 400 引导去「调整时限／个人补评分」）。`evaluation_template.qualitative_due_day`、`score_scheme.qualitative_due_day` 与 `score_scheme.due_day` 都是**停用列**：停止读写、保留不 DROP，任何新代码不要再引用。
22. **`due_at` 只影响新任务**：改方案截止时刻不会追溯更新已生成任务的 `due_at`，也不触发重算；`EvaluationAutomationService` 生成任务时传 `null`，让方案 `due_at` 生效，显式窗口仍由调用方传入。
23. **过期 `due_at` 的两条路径**：`dueOf` 现在区分自动/手动（第 4 个参数 `automatic`）。自动生成（`EvaluationAutomationService` 的两处调用）遇到已过期方案 `due_at` 回落到周期末并写 `operation_log` 告警（`DUE_AT_EXPIRED_FALLBACK`，一次生成一份方案只写一条）；手动生成（`EvaluationAssignmentController`）直接抛 400 要求重设截止时间，不要给它加兜底——否则又回到「静默改期」。
24. **豁免核定的统一判定**在 `EvaluationWaiverRules`，权限是 `evaluation:manage`（管理员 / 培训管理员），不要退回 `requireAdmin()`；预览（`MonthlyPerformanceService` / `QuarterlyPerformanceService`）、逐份发布、结果页 `waived`、导出「豁免」列全部调用同一套方法。
25. **季度明细的正式口径固定读快照**：`quarterDetailView` / `qualitativeDetail` 对已发布周期只读 `quarter_snapshot`，重开期间（存在草稿版本）仍是 `SNAPSHOT`，靠 `draftExists` + `notice` 提示「当前存在草稿，以下为上次发布口径」；不要再按「是否存在更新草稿」切回实时口径。
26. **`sourceScore` 的历史兼容边界**：只有 V4 及更早快照的组件对象缺 `sourceScore` 键时才回退 `effectiveScore`（判断依据是键是否存在，不是值是否为空）；新快照有键就严格用值，导出不做其它兜底。
27. **月度明细也固定读快照**：`monthlyDetailView`（`/monthly/detail` 与 `/period/detail` 的 MONTH 分支）与月度定性明细都走「已发布读 `component_snapshot` + 汇总行 bonus/deduction」、否则实时算；返回 `scoreSource` / `draftExists` / `notice`，与季度同口径。发布后补录的加减分不再影响明细展示。
28. **手工登记加减分的两道写前校验**：`EvaluationController.requireAdjustmentEditable` 拦已发布/待修订周期（409，提示走「修订与重开」），`requireAdjustmentWithinCap` 校验类别 `max_points` 与方案加分/扣分上限（400，中文提示含已登记与本次分值），审计写入 `registeredBefore`；读分侧 `min(合计, 上限)` 截断只是脏数据兜底，不要把它当主校验。
29. **综合评价菜单权限档必须与接口一致**：`加减分明细` 页面接口要求 `evaluation:manage`，菜单项也放在 manage 档（`menuSupport.ts`），否则站长/导师点进去 403；打分角色的菜单收敛为「评价打分」「我的评分（待办）」（站长加只读「结果中心」），断言在 `menuSupport.test.ts`，改权限档时同步测试。
30. **考试维度按「勾选」取数，不按月份**：`ExamSourceSelectionIntegrationTest` 锁死四条口径——别的月份的考试照样算分、没勾选的考试有成绩也不计入、勾选但缺考按 0 分并标注 `ABSENT`／`note=缺考，按 0 分计入`、一场未选时 `missingReason=方案未选择考试场次…` 而不是静默 0 分。旧的「按 `score_month` 过滤」写法会把整场静默剔除，改回去测试立刻失败。
31. **任务成果维度（TASK）已与考试完全同口径**：`taskAggregate` 只认方案勾选的任务（`source_kind='TASK'`），不再按 `score_month`/`deadline` 落在周期过滤；未勾选任务既不计分也不参与权重兜底（`EvaluationRules.allocateSourceWeights` 的均分兜底已删除，改为 `weightedConfiguredSources` 按勾选合计归一）；勾选但未提交且 `deadline` 已过按 0 分计入并标 `ABSENT`/`note=未提交，按 0 分计入`，未到期保持 `PENDING`；一项未勾时 `missingReason=方案未选择任务成果…`。反证用例 `TaskSourceSelectionIntegrationTest`（5 条）+ `EvaluationRulesTest`。已发布快照不变，草稿重算会变。
32. **方案板块（V83 `score_scheme.business_unit_id`）**：模板不绑定板块，生成方案时按次指定；匹配时板块方案优先、回退不限板块；发布只退役同板块旧方案；同批次+同期间+同板块重复生成 409。老方案为空字段行为不变、不回填。过滤落点在方案匹配、草稿/任务生成（`schemeFor` 按员工所属板块）、结果列表、导出与定性板块均值取样。
33. **模板与方案职责拆分（V84 `score_scheme.name`）**：模板只决定「名称 + 周期类型 + 勾选维度与维度权重 + 定性四维子权重」，考试场次/任务成果/推送角色/k/加减分上限/板块/整场截止时刻都在「生成方案」（原「应用模板」，`POST /evaluation/templates/apply`）这一步按本场配置落到方案快照。**模板侧不做旧版兼容**（评价模板在生产库从未实际使用）：模板接口不再接收/保存/返回考试场次与任务成果，也不再保存推送角色；模板侧遗留列与子表（`evaluation_template_source_weight`、`evaluation_template_qualitative_role`、模板加扣分上限与 `qualitative_adjust_k`）停止读写但不 DROP（前者仍被考试删除引用检查使用）。方案侧与已发布快照结构、字段、算分口径一律不动。`score_scheme.name` 只做展示检索、允许重名，唯一性仍由「批次+期间+板块」保证。勾选才要求配置：前端按已启用维度分别提交本场配置，某一类传了空列表而对应维度已启用时 `requireGeneratedSchemeConfig` 返回 400 中文提示，没传的类不做要求也不产生缺项；一个本场配置都不传的老调用跳过校验且不从模板拷贝明细。反证用例 `SchemeGenerationIntegrationTest`（5 条：未勾选不要求配置/空配置被拒/方案名与同名/模板明细不被拷贝且老快照可用/本场配置决定一切）。

34. **两个「一键发布」都是整批一个事务**：结果中心 `POST /evaluation/summaries/publish-batch` 按 `/summaries/roster` 的同一批筛选（`rosterParams()` 一处生成，浏览/导出/发布共用）逐个草稿调用单份发布的完整链路 `publishOne`（重算、版本、修订组、缺项豁免、答辩缺项、ABC 绩效全部复用，没有第二套判定）；答辩场次 `POST /evaluation/defenses/sessions/{id}/publish` 按场次发布本场已录未发布成绩。两者都**先全员校验、任一条不通过就抛 `BusinessException` 整批回滚**，阻断文案首行「以下 N 人不可发布，本批次整批未发布：」，后面每行「序号. 姓名（工号）：原因」，前端按 `\n` 拆行渲染；已发布跳过不算失败（`skipped`），答辩未录入不算失败（`notEntered`）。反证用例：`EvaluationBatchPublishIntegrationTest` / `QuarterDefenseBatchPublishIntegrationTest`，改成逐条提交后「有一人缺项」的用例会立刻失败（前面的可发布行会留在 `PUBLISHED`）。

35. **等级随发布一起结算，不再有独立发布步骤**：`publish` / `publish-batch` 在成绩落地后调用 `PerformanceSettlementService.settleMonth/settleQuarter` 自动建组并结算 A/B/C，任一人本期成绩未发布就整批回滚（成绩也不发），返回中文清单与 `gradeSettlements[]`（`targets`/`actual`/`tieExpanded`）。比例命中「批次覆盖 → 周期类型全局默认 → 20/70/10」（`performance_ratio_config` / `V85`，配置页 `/evaluation/config/performance-ratios`）；`scoreOnly=true` 仅管理员可传且原因必填（`PUBLISH_SCORE_WITHOUT_GRADE`）；历史「有成绩没等级」标「无等级（历史）」，只由管理员逐期间 `POST /evaluation/summaries/backfill-grades` 补算（`BACKFILL_PERFORMANCE_GRADE`）。绩效组接口与前端「绩效结果（只读）」页只保留查看/导出/重开。

36. **画像「综合评价」月度与季度共用一条读路径**：`GET /employees/{id}/portrait/evaluations?type=MONTH|QUARTER`（默认 `MONTH`）。季度行读 `score_summary.summary_type='QUARTER'` 与 `quarter_snapshot`，等级按 `type` 切到 `quarterly_performance_member`（月度仍是 `monthly_performance_member`），`performance_pending` 同理；可见性沿用画像规则（本人 `SELF` 只看到已发布，未发布返回空页，管理端按数据范围看到草稿并标「未发布」）。前端 `components/employeePortrait/PortraitEvaluationPanel.vue` 顶部切换周期，展开后的九维分/权重/贡献、定性 raw/板块均值/k/平衡后得分、缺项与季度答辩口径与结果中心一致。

## 10. 当前未完成 / 待办

### 10.1 仓库内可验证的待办

| 项 | 证据 | 状态 |
| --- | --- | --- |
| `pom.xml` 未固定 UTF-8 | `pom.xml` 的 `<properties>` 只有 `java.version` 等，无 `project.build.sourceEncoding` | 需修（加属性即可，但要重跑全量测试确认 `TaskControllerTest` 在无环境变量下也过） |
| 发布记录未提交 | `git status`：`docs/releases/2026-12-16-employee-self-portrait.md`、`2026-12-19-quarterly-evaluation-adjustments.md`、`2026-12-19-spa-evaluation-deep-link.md`、`2026-12-21-christmas-theme.md` 均未跟踪；`outputs/助手最新结果.md` 也写明"未提交、未 push" | 需提交并推 PR |
| 当前工作区 detached HEAD | `git status -sb` 输出 `## HEAD (no branch)`，HEAD=`90260d4`（与 `origin/main` 同点） | 接手先 `git switch -c <branch>` 再改 |
| 每日练习首页状态标签文案错误 | `DashboardView.vue` 的 `statusLabel` 把 `PENDING` 映射为"待返回／销假"，每日练习 `PENDING` 复用该标签 | 需按 `action.type` 区分文案 |
| 题库个别题干缺填空 | 仓库内未找到对应数据（题库在生产库） | **需确认**：可能是生产题目内容问题，不是代码缺陷 |
| 手机号 1 人格式错误 | `outputs/每日答题小程序与提醒方案.md`：103 人非空、102 人格式有效 | 需业务补录；代码侧无格式校验也应补 |
| 六维存量草稿不可用 | `EvaluationService`/`EvaluationController` 显式拒绝 `dimension_version<2` | 需业务侧用八维模板重新应用（数据/配置动作，不是代码） |
| 真实账号走查未做 | 最近三次发布记录均写"未用真实账号浏览器走查""非超管 403 未实测" | 需负责人在生产用真实账号复核 |

### 10.2 `docs/pending-tasks.md` 中的未完成项（摘要）

- `GO-LIVE-001`（In Progress）：正式域名全链路验收只剩"真实账号在生产走查考试/课件/附件"。
- `MPS-001`（Blocked）：公安联网备案，等负责人提供真实备案号，禁止占位。
- `SEC-001`、`SEC-002`（P1 Ready）：后端依赖漏洞扫描重跑；关闭公网 IP / 未知 Host 的反向代理入口。
- `CI-001`（P1 Ready）：给 PR 配 GitHub Actions 门禁（后端测试、前端测试/构建、依赖审计）。
- `BACKUP-001`、`BACKUP-002`（P1 Ready）：隔离库恢复演练；与数据盘故障域隔离的备份。
- `CERT-001`（P1 Recurring）：证书续签/替换；12-16 记录显示证书到期 2027-01-30。
- `QA-001/002`、`PERF-001`、`UX-001/002`（P2/P3 Backlog）：API 契约自动校验、E2E、前端分包、文案一致性、favicon。

## 11. 给下一个 agent 的操作建议

### 11.1 改功能前的固定动作

1. 读顺序：`README.md` → 本文件 → [permissions-matrix.md](permissions-matrix.md) → [codebase-guide.md](codebase-guide.md) 中对应模块 → 目标 Controller/Service → 对应迁移 → 前端 `router.ts` 与页面。
2. 先确认改动落在哪一层：只改页面不用动迁移；动接口要同步 `docs/api-contract.md`；动权限要同步 `permissions-matrix.md`；动表结构只能新增迁移。
3. 看有没有正在进行的同名工作：`git log --oneline -10`、`docs/releases/`、`docs/task-board.md`。
4. 计划测试：涉后端接口/权限/迁移/评价考试 → `mvn test`（必要时加对应集成测试）；涉页面/路由/状态 → `pnpm run test` + `pnpm run build`。
5. 有迁移时，先在一次性库上跑一遍应用启动，确认 Flyway 从当前版本顺利升到新版本。

### 11.2 必须问负责人

- 任何生产发布授权（何时发、发哪个提交、能否停机窗口）。
- 任何数据库结构变更、数据修复、历史数据迁移。
- 生产账号、生产数据导出、真实员工信息处理。
- 服务器地址/SSH 私钥、数据库与 OSS 凭证（一律线下获取）。
- 涉及权限放宽、认证流程、文件上传、考试防作弊、评价锁定、审计的边界调整。
- 业务口径不清（半天制、或签、绩效比例、评分人默认指派）时先确认，不要"按直觉实现"。

### 11.3 可以自主决定

- 代码结构内的实现方式、命名、注释（保持现有风格：Controller 直接 `JdbcTemplate`，不要引入新框架）。
- 补单元测试、修明确的 bug、改清晰的中文文案（不改变口径）。
- 更新与本次改动直接相关的文档（同一 PR 内）。
- 本地调试、临时脚本（放仓库外或 `outputs/`，不要提交）。

### 11.4 提交前自检清单

```text
[ ] 只改了与任务相关的文件；没有 data/ outputs/ release/ dist/ target/ node_modules/ .env
[ ] 新增迁移是 V+1 且没有改动历史迁移
[ ] 新页面已加 SecurityConfig（一级）与 SpaController（多段）+ 测试
[ ] 新接口已加权限点并更新 permissions-matrix.md / api-contract.md
[ ] 设置了 JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8 并跑过相关测试
[ ] PR 描述写了为什么改、怎么验证、影响范围
[ ] 没有自行合并、没有自行发布
```

## 12. 参考文档索引

| 文档 | 用途 |
| --- | --- |
| [README.md](../README.md) | 项目能力、环境、启动、验证、Flyway 修复、安全注意 |
| [CONTRIBUTING.md](../CONTRIBUTING.md) | 分支、提交、PR、合并、发版规范 |
| [requirements.md](requirements.md) | MVP 需求口径与目标用户 |
| [api-contract.md](api-contract.md) | `/api/v1` 接口、认证、错误码、分页 |
| [permissions-matrix.md](permissions-matrix.md) | 角色、权限点、数据范围、特殊规则、前端路由条件 |
| [codebase-guide.md](codebase-guide.md) | 逐文件职责与业务链路（部分内容偏旧） |
| [aliyun-deployment.md](aliyun-deployment.md) | ECS/OSS/CDN/域名/迁移/回退与验收细节 |
| [pending-tasks.md](pending-tasks.md) | 未完成任务、历史部署证据、阻塞项 |
| [task-board.md](task-board.md) | 轻量任务表 |
| [leave-management-guide.md](leave-management-guide.md) | 请假半天制、多级审批、销假与导出 |
| [monthly-performance.md](monthly-performance.md) | 绩效等级（A/B/C）口径：发布即结算、比例配置、只发成绩、历史补算 |
| [exam-daily-push-design.md](exam-daily-push-design.md) | 每日练习设计与表结构 |
| [docs/releases/](releases/) | 每次生产发布的提交、哈希、备份、验收、回退 |
| [deploy/aliyun/README.md](../deploy/aliyun/README.md) | 每个部署脚本的职责 |
