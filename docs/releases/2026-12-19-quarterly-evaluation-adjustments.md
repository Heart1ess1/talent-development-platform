# 2026-12-19 季度评价与加减分调整发布

## 版本与行为

[PR #102](https://github.com/Heart1ess1/talent-development-platform/pull/102) 已合并，待发布提交为 `5e39ac2caeed0b21fd79d1f5ffae0ceacd81f9bd`（`Merge pull request #102 from Heart1ess1/feat/quarterly-evaluation-adjustments`，分支 HEAD `dd968fc`）。北京时间 **2026-12-19 14:30:26** 开始生产激活。

本次发布主体是评价模块的季度化与调整：季度模板/季度评价独立存储、加减分任务工作流与范围模式、评分方案发布器、季度评分任务与季度绩效评级、八维评价口径、培训管理员带班班级范围、评分人例外清理与评价备注对齐。数据库新增迁移 V64–V73，Flyway 从 V63 升到 V73。

## 构建与迁移验证

- 构建前设置 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`、`MAVEN_OPTS=-Dfile.encoding=UTF-8`。
- 前端 `pnpm install --frozen-lockfile`、`pnpm test`、`pnpm build` 通过；生产构建 `-AssetBase https://static.yryhx.cn/`，`frontend/dist/index.html` 只引用 `https://static.yryhx.cn/assets/...`（本地 `/assets` 引用 0 处）。
- 后端 `mvn clean package`：`BUILD SUCCESS`，耗时 40.2 秒。
- 生产启动 Flyway 日志：`Current version of schema talent_platform: 63` → 逐个执行 64–73 → `Successfully applied 10 migrations to schema talent_platform, now at version v73 (execution time 00:00.679s)`。

## 备份与产物

| 项目 | 证据 |
| --- | --- |
| 待发布提交 | `5e39ac2caeed0b21fd79d1f5ffae0ceacd81f9bd` |
| 生产 JAR SHA-256 | `918d3357e39d8a46d99fd5fb553f476bd2ae723b5746064b8220dd2aecdcc2f9`（102,133,128 字节） |
| 发布前 JAR SHA-256 | `5b1e648bd48db6308d56ffd3740b4c02a8c547cb8e1f682a37b3d7823835b7f5`（101,988,248 字节，2026-12-16 23:33 的 PR #101 版本） |
| 数据库备份 | `/data/talent-platform/backups/mysql/talent-platform-20261219-142627.sql.gz`（1,185,314 字节） |
| 备份 SHA-256 | `a81a3971f3e8cdc4ac3599dfec9aeb562245b46741134be4f3e92df97e8badb6`（`sha256sum -c` 输出 `OK`，`gzip -t` 通过） |
| 发布候选 | `/data/talent-platform/releases/staging/cdn-20261219-1435-pr102` |
| 原 JAR 与环境回退目录 | `/data/talent-platform/releases/history/cdn-activation-20261219143026-100953` |
| CDN 主 JS | `https://static.yryhx.cn/assets/index-Cl42HRRK.js` |

- 静态资源 140 个文件、3,741,347 字节；`/tmp/talent-platform.jar` 与 `/tmp/talent-platform-assets` 上传后服务器侧 `sha256sum -c` 140/140 全部 `OK`，文件数与本地一致，目录下直接为资源文件，未多套一层 `assets/`。
- 静态资源经 `prepare-cdn-release.sh` 上传至 `oss://yryhx-talent-public-cn-shanghai/assets/`（140 objects），候选 `ASSET-SHA256SUMS` 140 行、`SHA256SUMS` 指向的 JAR 哈希与上述一致。
- 备份按脚本默认 14 天保留期执行；当前目录有 20 个 `.sql.gz`（最新本次、最老 `2026-12-05`）。

## 生产验收

- 激活脚本退出码 0：重建期间出现 3 次短暂 502（脚本自身健康重试），随后 `{"status":"UP"}`；输出 `CDN_RELEASE_ACTIVE=918d3357…c2f9`、`CDN_ASSET=https://static.yryhx.cn/assets/index-Cl42HRRK.js`，未触发回退。
- `docker compose ps`：`db` 为 `healthy`（Up 3 weeks），`app`、`web` 为 `Up`；仅 `app` 被重建（Created 22 秒前），`db`、`web` 未重建。
- 宿主 `/opt/talent-platform/talent-platform.jar` 与容器内 `/app/talent-platform.jar` 哈希均为 `918d3357…c2f9`，与候选一致。
- 内部 `http://127.0.0.1/actuator/health` 与公网 `https://yryhx.cn/actuator/health` 均返回 `{"status":"UP"}`。
- `verify.sh` 通过：`/data` 挂载与容器挂载路径正确，Flyway 迁移 73 条、最新 `73 success=1`，`sys_user` 计数 287（`LOGIN_SKIPPED`，未做 bootstrap 登录）。
- Flyway 查询：63 → 73，最新三条 `73/72/71 success=1`，`installed_on` 均为 2026-12-19 14:30:30。
- 公网路由：`/`、`/evaluation`、`/evaluation/results`、`/evaluation/run`、`/evaluation/results/adjustments`、`/my-portrait` 均 200；未登录 `https://yryhx.cn/api/v1/auth/me` 返回 401。
- 公网首页已引用 `assets/index-Cl42HRRK.js`；切换前该资源 CDN 返回 200、`Content-Type: text/javascript`、`Cache-Control: max-age=31104000`，响应体 SHA-256 与本地产物一致（`951212c3…f1a4`）；OSS 原始域名匿名访问 403。
- 观察窗口：激活后应用启动 4.844 秒，重启次数 0；激活后 10 分钟内应用日志 `ERROR`/`Exception` 匹配 0 条。

## 已知缺陷（本次发现，未修复）

新评价路由为「`/evaluation` 下两段」结构，而 `SpaController` 只映射 `/evaluation/{一段}` 与 `/evaluation/results/{一段}`，导致以下地址**直接访问或刷新返回 404**（站内菜单点进去正常，属 SPA 深链刷新缺口）：

- `/evaluation/config/templates` 404
- `/evaluation/config/adjustment-categories` 404
- `/evaluation/run/scoring` 404
- `/evaluation/run/adjustments` 404
- `/evaluation/run/assignments` 404

对照：`/evaluation/run`、`/evaluation/workbench`、`/evaluation/results/adjustments` 均 200。该缺口由本次路由重构（`router.ts` 从 `evaluation/workbench|templates|...` 改为 `evaluation/config/*`、`evaluation/run/*`）引入，发布前版本不存在两段路径，因此属本次发布引入的行为回归，仅影响收藏直链与浏览器刷新，不影响站内导航。修复方向：在 `SpaController` 增补 `evaluation/config/**`、`evaluation/run/**` 的转发映射后重新构建发布。

## 迁移风险（发布前评估，发布后复核）

- **V64**：`ALTER` 三张评价相关表加列、建两个索引、新建 `quarter_evaluation`，并对 `score_adjustment` 全表回填 `period_key`。发布前实测 `score_adjustment` = 0 行、`score_summary` = 0 行、`evaluation_template` = 3 行、`score_scheme` = 2 行，回填实际影响 0 行，无长写锁；10 条迁移总执行 0.679 秒，与评估一致。
- **V72**：4 条 UPDATE 依赖 `evaluation_rating_task`/`evaluation_rating_reviewer`/`monthly_evaluation` 与 V68 新建的季度表。发布前这些表均为 0 行，实际影响 0 行；因此该清理逻辑**未能在生产数据上验证**，首次生成站长/区域经理评分任务时需抽查评分人范围与 `station_manager_scope`/`area_manager_scope` 是否一致。
- V64–V73 无 `DROP`/`DELETE`/`TRUNCATE`；V73 的 `MODIFY COLUMN` 只改注释与默认值。生产评价业务数据为空（`monthly_evaluation` 0、`score_adjustment` 0），激活无业务数据冲击，但功能同样只能在空数据下验证。

## 未验证项

- 未使用生产授权账号登录走查季度模板、评分方案发布、八维评分、加减分申报与结果中心的实际数据展示与权限边界（仅完成健康、哈希、迁移、路由与匿名权限校验）。
- 未验证 V72 在真实评分任务数据下的清理效果（原因见上）。
- 未做数据库恢复演练；未确认云盘快照与异地备份策略。

## 回退

应用回退可使用 `/data/talent-platform/releases/history/cdn-activation-20261219143026-100953` 中的旧 JAR 与 `.env`，仅回滚应用与环境变量；**数据库已迁移至 V73，回退 JAR 不会撤销迁移**，旧版 JAR 能否通过 Flyway 校验未演练，优先前滚修复。数据库恢复需先评估发布后新增业务数据，按受控流程单独执行，不得直接用旧备份覆盖线上库。
