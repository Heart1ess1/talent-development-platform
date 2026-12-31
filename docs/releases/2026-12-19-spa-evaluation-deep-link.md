# 2026-12-19 评价模块深层路径刷新修复发布

## 版本与行为

[PR #103](https://github.com/Heart1ess1/talent-development-platform/pull/103) 已合并，待发布提交为 `e31499111b64ae3e3535ef273f3458e60498e5f1`（`Merge pull request #103 from Heart1ess1/fix/spa-evaluation-deep-link`，修复提交 `716dd73`）。北京时间 **2026-12-19 15:02:08** 开始生产激活。

本次修复上一版（PR #102）遗留的 SPA 深链缺陷：`SpaController` 原来只映射 `/evaluation/{一段}` 与 `/evaluation/results/{一段}`，新增的评价两段式路由直接访问或刷新返回 404。修复后改为白名单前缀多段转发：`/courses/**`、`/exams/**`、`/evaluation/**`、`/files/**`、`/training-plans/**` 任意深度均 `forward:/index.html`；`/api`、`/actuator`、`/assets` 不在白名单，继续由接口、Actuator 与静态资源处理。同时补充 `SpaControllerTest` 用例。

**本次无数据库迁移**，Flyway 保持 V73。

## 构建与迁移验证

- 构建前设置 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`、`MAVEN_OPTS=-Dfile.encoding=UTF-8`；`deploy/aliyun/build-production.ps1 -AssetBase "https://static.yryhx.cn/"`。
- `mvn clean package` 于 14:53:25 产出 JAR；surefire 报告 71 个，无 `FAILURE!`、无失败/错误计数。
- 抽取 JAR 内 `BOOT-INF/classes/com/talent/platform/common/SpaController.class`，确认包含新映射串 `evaluation/{first`，即打包的是修复版。
- 生产启动 Flyway 日志：`Successfully validated 73 migrations (execution time 00:00.053s)`；`Schema talent_platform is up to date. No migration necessary.`；`Started TalentPlatformApplication in 4.07 seconds`。

## 备份与产物

| 项目 | 证据 |
| --- | --- |
| 待发布提交 | `e31499111b64ae3e3535ef273f3458e60498e5f1` |
| 生产 JAR SHA-256 | `57f2ed15f1ee65712e3944ea6d9859651acd7a4dd97f32d8a7e609fd2a43d923`（102,133,049 字节） |
| 发布前 JAR SHA-256 | `918d3357e39d8a46d99fd5fb553f476bd2ae723b5746064b8220dd2aecdcc2f9`（PR #102 版本） |
| 数据库备份 | `/data/talent-platform/backups/mysql/talent-platform-20261219-145857.sql.gz`（1,188,632 字节） |
| 备份 SHA-256 | `5d5e5a9b299e3d71bfe6d27b87cdfe41a173c03d12cecbe82f7b089391ffa6f4`（`sha256sum -c` 输出 `OK`，`gzip -t` 通过） |
| 发布候选 | `/data/talent-platform/releases/staging/cdn-20261219-1500-pr103` |
| 原 JAR 与环境回退目录 | `/data/talent-platform/releases/history/cdn-activation-20261219150208-105866` |
| CDN 主 JS | `https://static.yryhx.cn/assets/index-Cl42HRRK.js` |

- 前端构建产物与上一版逐字节相同：140 个文件、3,741,347 字节，主资源 `assets/index-Cl42HRRK.js`（1,104,915 字节）。`ossutil cp --update` 对同名同内容跳过覆盖，CDN 响应体哈希 `951212c3…f1a4` 与本地产物一致。
- `/tmp/talent-platform.jar` 服务器侧 SHA-256 与本机一致；`/tmp/talent-platform-assets` 重建后 140 个文件，`sha256sum -c` 140/140 `OK`，`check_rc=0`，目录下直接为资源文件。
- 备份使用 `RETENTION_DAYS=3650` 执行，避免脚本按默认 14 天清理；备份目录由 20 个 `.sql.gz` 增至 21 个，未删除任何既有备份。

## 生产验收

- 激活脚本退出码 0：重建期间 3 次短暂 502（脚本自身健康重试），随后 `{"status":"UP"}`；输出 `CDN_RELEASE_ACTIVE=57f2ed15…d923`、`CDN_ASSET=https://static.yryhx.cn/assets/index-Cl42HRRK.js`，未触发回退。
- `docker compose ps`：`db` healthy、`app` Up（Created 20 秒前，仅 app 重建）、`web` Up；`RestartCount=0`。
- 宿主 `/opt/talent-platform/talent-platform.jar` 与容器内 `/app/talent-platform.jar` 均为 `57f2ed15…d923`，等于候选。
- 内网 `http://127.0.0.1/actuator/health` 与公网 `https://yryhx.cn/actuator/health` 均 `{"status":"UP"}`（公网 200）。
- `verify.sh` 通过：Flyway 73 条、最新 `73 success=1`、`sys_user` 287、`LOGIN_SKIPPED`。
- Flyway 查询：最新 `73/1/2026-12-19 14:30:30`（本次未新增迁移）。
- 首页引用 `assets/index-Cl42HRRK.js`；该资源公网 200。

### 深链修复验证（8 条此前 404 的路径）

`curl -s -o r.html -w "%{http_code}"` 取状态码后校验响应体含 `assets/index-Cl42HRRK.js`：

| 路径 | 状态 | 响应体 |
| --- | --- | --- |
| `/evaluation/config/templates` | 200 | index.html |
| `/evaluation/config/adjustment-categories` | 200 | index.html |
| `/evaluation/run/scoring` | 200 | index.html |
| `/evaluation/run/adjustments` | 200 | index.html |
| `/evaluation/run/assignments` | 200 | index.html |
| `/evaluation/run/defenses` | 200 | index.html |
| `/evaluation/results/revisions` | 200 | index.html |
| `/evaluation/results/adjustments` | 200 | index.html |

### 反向确认

- 未登录 `https://yryhx.cn/api/v1/auth/me` → 401（未被 SPA 转发吞掉）。
- `https://yryhx.cn/actuator/health` → 200 `{"status":"UP"}`。
- `https://yryhx.cn/assets/index-Cl42HRRK.js` → 200。
- 不存在的深层路径 `/evaluation/run/not-exist` → 200 且响应体为 index.html（走前端路由，不是 500）。
- 首页 `/` → 200。

## 观察窗口

- 激活时间 2026-12-19 15:02:08 CST；应用启动 4.07 秒；`RestartCount=0`。
- 激活后 10 分钟内应用日志 `ERROR`/`Exception` 匹配 0 条。

## 未验证项

- 未使用生产授权账号在浏览器里实际点击验证 8 条页面渲染与数据（仅验证 HTTP 状态、`index.html` 响应体与匿名权限边界）。
- 未做数据库恢复演练；未确认云盘快照与异地备份策略。

## 回退

应用回退可使用 `/data/talent-platform/releases/history/cdn-activation-20261219150208-105866` 中的旧 JAR（`918d3357…c2f9`）与 `.env`，恢复后执行 `docker compose up -d --no-deps --force-recreate app` 并复核健康接口。本次无 schema 变更（V73 不变），回退只影响路由转发行为，深链 404 会重新出现。数据库恢复需先评估发布后新增业务数据，按受控流程单独执行，不得直接用旧备份覆盖线上库。
