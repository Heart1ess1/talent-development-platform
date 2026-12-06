# 2026-12-06 请假多级审批与审批人外键调整发布

## 版本与行为

[PR #98](https://github.com/Heart1ess1/talent-development-platform/pull/98) 已合并，待发布提交为 `3e6f210593b04dd7647a284142ef14e9b744da32`（`Merge pull request #98 from Heart1ess1/feat/leave-approval-fixes`）。北京时间 **2026-12-06 22:23:31** 开始生产激活。

本次发布包含请假多级审批与或签、移除前端转交入口、审批阶段与审批人账号解耦。站长审批完成后不再阻塞账号停用，推进到末级审批前会复检末级审批人；删除账号时保留审批阶段时间线并将审批人外键置空；未销假责任查询排除 `FINAL_REVIEW` 记录。

数据库迁移新增三个版本，均为新增或约束调整，不修改 V1～V60：

- `V61__leave_multi_stage_approval.sql`
- `V62__leave_approval_stage_account_fk.sql`
- `V63__leave_approval_stage_fk_set_null.sql`

## 构建与迁移验证

- 构建环境平台编码为 GBK 时，既有 `TaskControllerTest` 两项中文字面量会出现乱码失败；本次仅在构建进程设置 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`（未改代码、未改 `pom.xml`），确认 Maven 输出 `platform encoding: UTF-8` 后构建通过。
- 后端 `mvn clean package`：372 项执行，失败 0、错误 0、跳过 127，`BUILD SUCCESS`。
- 前端 `pnpm install --frozen-lockfile`、`pnpm test`、`pnpm build` 全部通过，`frontend/dist/assets` 共 115 个文件。
- 生产激活时 Flyway 日志：`Successfully validated 63 migrations`；库中原版本为 60，依次应用 V61、V62、V63，`Successfully applied 3 migrations ... now at version v63`（执行 0.145 秒）。

## 备份与产物

| 项目 | 证据 |
| --- | --- |
| 待发布提交 | `3e6f210593b04dd7647a284142ef14e9b744da32` |
| 生产 JAR SHA-256 | `8ffea9c7428faac8d26b0fad7e0d4063a1ce51fb6666db799331044ff6c2698a` |
| 发布前 JAR SHA-256 | `2eda03fc8e712ab71451f1f0f08f601e434356e32554c4648c22f247ba992083` |
| 数据库备份 | `/data/talent-platform/backups/mysql/talent-platform-20261206-221436.sql.gz`（995,791 字节，2026-12-06 22:14:36） |
| 备份 SHA-256 | `794da5ee532b6195ac663c86a9faa3549fdf7f7de869ce87fe83255b8b8cea32`（`sha256sum -c` 通过） |
| 发布候选 | `/data/talent-platform/releases/staging/cdn-20261206-221516` |
| 原 JAR 与环境回退目录 | `/data/talent-platform/releases/history/cdn-activation-20261206222331-2222903`（含 `.env` 与旧 JAR） |
| CDN 主 JS | `https://static.yryhx.cn/assets/index-BhgVBOAJ.js` |

上传与服务器校验：`/tmp/talent-platform.jar` 的 SHA-256 与本机一致；`/tmp/talent-platform-assets` 共 115 个文件，目录下直接为资源文件，未多套一层 `assets/`。静态资源经既有准备脚本上传至 `oss://yryhx-talent-public-cn-shanghai/assets/`。

备份执行时为避免脚本按默认 14 天保留期清理既有备份，使用脚本支持的 `RETENTION_DAYS=3650`；旧备份均保留。

## 生产验收

- 激活脚本退出码 0，耗时约 8.6 秒；重建期间出现三次短暂 502（14:23:32/34/36 UTC，均为脚本自身的 `/actuator/health` 重试），随后恢复 `UP`，未触发回退。
- `docker compose ps`：`db` 为 `healthy`，`app`、`web` 为 `Up`；仅 `app` 被重建，`db`、`web` 未重建。
- 内部 `http://127.0.0.1/actuator/health` 与公网 `https://yryhx.cn/actuator/health` 均返回 `{"status":"UP"}`。
- `verify.sh` 通过：`/data` 挂载与容器挂载路径正确，Flyway 迁移 63 条、最新 `63 success=1`，`sys_user` 计数 287。
- 宿主 `/opt/talent-platform/talent-platform.jar` 与容器内 `/app/talent-platform.jar` 哈希均为 `8ffea9c7...c2698a`，与候选一致。
- `https://yryhx.cn/` 返回 200，`https://yryhx.cn/leave-requests` 返回 200；首页引用本次主 JS `index-BhgVBOAJ.js`；`https://yryhx.cn/api/v1/auth/me` 未登录返回 401。
- 切换前公网校验：CDN 主资源返回 200、`Content-Type: text/javascript`、`Cache-Control: max-age=31104000`；OSS 原始地址匿名访问 403。
- `yryhx.cn` 与 `static.yryhx.cn` 证书到期日均为 2027-01-31，剩余 55 天。
- `.env` 中 `CDN_BASE_URL=https://static.yryhx.cn` 由激活脚本写入，未人工修改。
- 激活后 10 分钟窗口内应用日志 `ERROR`/`Exception` 匹配数为 0；仅有 Flyway 对 MySQL 8.4 高于其已测试最高版本 8.1 的升级建议告警（既有、非本次引入）。
- 观察窗口：2026-12-06 22:23:31 至 22:26:15（CST），健康接口持续 `UP`。

## 未验证项

- 未使用生产授权账号完成多身份切换与请假审批的真实业务走查（本次仅完成健康、哈希、迁移、路由与匿名权限校验）。
- 未做数据库恢复演练；未确认云盘快照与异地备份策略。
- 观察窗口约 3 分钟，未覆盖完整 10～30 分钟业务高峰观察期，建议继续观察错误日志、审批与销假流程。

## 回退

应用回退可使用上述历史目录中的 JAR 与环境备份，仅回滚应用与 `.env`，不撤销 V61～V63 迁移。数据库恢复需先评估发布后新增业务数据，按受控流程单独执行，不得直接用旧备份覆盖线上库。
