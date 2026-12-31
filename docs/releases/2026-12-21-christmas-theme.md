# 2026-12-21 圣诞限时主题皮肤发布

## 版本与行为

[PR #104](https://github.com/Heart1ess1/talent-development-platform/pull/104) 已合并，待发布提交为 `90260d4b82fec6128f5707e2f3d0b69654cc5300`（`Merge pull request #104 from Heart1ess1/feat/christmas-theme`，功能提交 `54fcf8e`、`87bf5fc`、`e28ff48`）。北京时间 **2026-12-21 00:03:36** 开始生产激活。

本次为前端节日主题（圣诞限时皮肤）：新增全局键值设置表 `app_setting` 与主题读写接口，登录页与主站共用同一主题状态，超管可切换主题与失效时间；到 `2026-12-25 23:59:59`（Asia/Shanghai）自动回退经典皮肤。不参与算分、审批与任何业务数据流转。

## 迁移 V74–V76

| 迁移 | 内容 |
| --- | --- |
| V74 `holiday_theme_setting` | `CREATE TABLE IF NOT EXISTS app_setting`（主键 `setting_key`），并 `INSERT IGNORE` 写入 `theme.holiday.active=CLASSIC`、`theme.holiday.christmas.expires_at=2026-12-25 23:59:59` |
| V75 `holiday_theme_default_christmas` | `INSERT ... ON DUPLICATE KEY UPDATE` 把 `theme.holiday.active` 置为 `CHRISTMAS` |
| V76 `drop_hardcoded_holiday_theme_expiry` | 删除值恰好等于硬编码默认值的 `theme.holiday.christmas.expires_at` 记录，有效期改由配置 `app.holiday-theme.default-expires-at` 唯一提供 |

- **升级路径（发布前只读实测）**：生产 `flyway_schema_history` 最高 V73、`version IN (74,75,76)` 记录数 0、`app_setting` 不存在 → 纯增量路径，启动时顺序执行 V74→V75→V76。
- **发布后实测**：`74/75/76` 均 `success=1`、`installed_on=2026-12-21 00:03:39`，最新版本 **V76**；`app_setting` 仅剩一行 `theme.holiday.active = CHRISTMAS`（V76 已按设计删除硬编码有效期行）。

## 构建与产物

- 构建前设置 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`、`MAVEN_OPTS=-Dfile.encoding=UTF-8`；`deploy/aliyun/build-production.ps1 -AssetBase "https://static.yryhx.cn/"`。
- 前端 `pnpm test`/`build` 与后端 `mvn clean package` 均通过，23:57:10 产出 JAR；surefire 报告 73 个，无失败/错误。
- 抽取核对：JAR 内包含 `db/migration/V74/V75/V76`、`theme/ThemeController.class`、`theme/ThemeService.class`、`static/index.html`。

| 项目 | 证据 |
| --- | --- |
| 待发布提交 | `90260d4b82fec6128f5707e2f3d0b69654cc5300` |
| 生产 JAR SHA-256 | `9ef6c436a99670a736a805fef28457697cdb6c6f0081f927d29215b2196c2c15`（102,154,355 字节） |
| 发布前 JAR SHA-256 | `57f2ed15f1ee65712e3944ea6d9859651acd7a4dd97f32d8a7e609fd2a43d923`（PR #103 版本） |
| 数据库备份 | `/data/talent-platform/backups/mysql/talent-platform-20261221-000109.sql.gz`（1,200,715 字节） |
| 备份 SHA-256 | `5e5e9d631a061b11fe347358956913c0beddf95248449df7fb083dd8c3ed22f9`（`sha256sum -c` 输出 `OK`，`gzip -t` 通过） |
| 发布候选 | `/data/talent-platform/releases/staging/cdn-20261221-0005-pr104` |
| 原 JAR 与环境回退目录 | `/data/talent-platform/releases/history/cdn-activation-20261221000336-329273` |
| CDN 主 JS | `https://static.yryhx.cn/assets/index-BfKIw_iX.js`（1,110,065 字节，SHA-256 `747cbde0…f9e6`） |

- 静态资源 140 个文件、3,774,962 字节；`/tmp/talent-platform.jar` 服务器侧哈希与本机一致，`/tmp/talent-platform-assets` 重建后 140 个文件，`sha256sum -c` 140/140 `OK`。
- 备份使用 `RETENTION_DAYS=3650` 执行，避免默认 14 天保留期清理既有备份。

## 生产验收

- 激活脚本退出码 0：重建期 3 次短暂 502（脚本自身健康重试），随后 `{"status":"UP"}`；输出 `CDN_RELEASE_ACTIVE=9ef6c436…2c15`、`CDN_ASSET=https://static.yryhx.cn/assets/index-BfKIw_iX.js`，未触发回退。
- `docker compose ps`：`db` healthy、`app` Up（仅 app 重建，Created 19 秒前）、`web` Up；`RestartCount=0`。
- 宿主 `/opt/talent-platform/talent-platform.jar` 与容器内 `/app/talent-platform.jar` 均为 `9ef6c436…2c15`。
- 内网 `http://127.0.0.1/actuator/health` 与公网 `https://yryhx.cn/actuator/health` 均 `{"status":"UP"}`（公网 200）。
- `verify.sh` 退出码 0：Flyway 76 条、最新 `76 success=1`、`sys_user` 287、`LOGIN_SKIPPED`。
- 首页已引用 `assets/index-BfKIw_iX.js`，该资源公网 200；`/evaluation/**` 8 条深链仍全部 200 且响应体为 `index.html`（含新主资源）。
- 未登录 `/api/v1/auth/me` → 401。

### 主题接口

- `GET /api/v1/theme`（未登录）→ 200：`{"theme":"CHRISTMAS","requestedTheme":"CHRISTMAS","expiresAt":"2026-12-25T23:59:59+08:00","expired":false,"defaultExpiresAt":"2026-12-25T23:59:59+08:00"}`，与 `app_setting`、`app.holiday-theme.default-expires-at` 一致。
- `PUT /api/v1/theme`（未登录）→ 401。
- 非超管登录用户的 403 校验**未执行**：没有可用的非超管生产账号凭据；权限点 `theme:manage` 由 `ThemeController.update` 调用 `permissions.require` 强制，代码层已确认，角色级实测待人工。

## 观察窗口

- 激活时间 2026-12-21 00:03:36 CST；应用启动正常；激活后 10 分钟内应用日志 `ERROR`/`Exception` 匹配 0 条。

## 已知风险与待验项

- **只能前滚**：库已到 V76，旧 JAR（`57f2ed15…`）不含 V74–V76，启动会因“数据库版本高于代码”的 Flyway 校验失败；即回退 JAR 不可行，出问题只能前滚修复。这是与前两次发布（无迁移/仅路由修复）不同的关键差别。
- **V75 被改写过**：分支内先有旧版 V75 后被重写。生产从未执行过任何 V74–V76，无 `checksum mismatch`；但任何曾用早先提交启动过的本地/开发库升级后会报 version 75 校验和不符，需按仓库文档 `flyway repair` 或删除 `version=75` 历史行（仅影响开发环境）。
- **主题到期**：圣诞皮肤只生效到 `2026-12-25 23:59:59`，之后自动回退经典皮肤；如需延长，须在到期前用超管账号 `PUT /api/v1/theme` 或设置环境变量 `HOLIDAY_THEME_DEFAULT_EXPIRES_AT` 后重启。
- 未用真实账号在浏览器走查圣诞皮肤在登录页、主站与移动端断点的实际渲染。
- 未执行非超管账号 `PUT /api/v1/theme` 的 403 实测。

## 回退

应用回退材料为 `/data/talent-platform/releases/history/cdn-activation-20261221000336-329273` 中的旧 JAR 与 `.env`。但**本次迁移不可回退**：库已到 V76，旧 JAR 无法通过 Flyway 校验，恢复旧 JAR 会导致应用起不来；正确处置是前滚修复或发布新版本。数据库恢复需先评估发布后新增业务数据，按受控流程单独执行，不得直接用旧备份覆盖线上库。
