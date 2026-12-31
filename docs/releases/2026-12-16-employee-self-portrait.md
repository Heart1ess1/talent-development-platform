# 2026-12-16 员工端个人培养画像发布

## 版本与行为

[PR #100](https://github.com/Heart1ess1/talent-development-platform/pull/100) 已合并，待发布提交为 `d973d6a7f5dcfa9a01afa17b8007fc30c1d94299`（`Merge pull request #100 from Heart1ess1/feat/employee-self-portrait`）。北京时间 **2026-12-16 21:54:06** 开始生产激活。

本次发布内容：

- 员工在个人中心可查看本人培养画像，新增 `/my-portrait` 路由与前端页面（`MyPortraitView.vue`），画像共用组件抽离为 `EmployeePortraitContent.vue`，弹窗与页面共用同一份数据口径。
- 后端放开 EMPLOYEE 的 `employee:portrait:view` 权限；`SecurityConfig` 增加 `/my-portrait` 直链白名单，保证刷新与直达不被拦截。
- 考试成绩趋势增加名次（库内 `RANK` 聚合、百分制换算）；练习趋势改为取场次快照满分。
- 本次无新增数据库迁移，迁移最高版本仍为 V63，Flyway 无变化。

## 构建与迁移验证

- 构建前设置 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`，避免 `TaskControllerTest` 因 GBK 编码出现中文断言失败。
- 前端 `pnpm install --frozen-lockfile`、`pnpm test`、`pnpm build`（含 `vue-tsc`）全部通过，`frontend/dist/assets` 共 119 个文件（3,622,148 字节）。
- 后端 `mvn clean package`：380 项执行，失败 0、错误 0、跳过 127，`BUILD SUCCESS`。
- 激活后 Flyway 日志：`Current version of schema talent_platform: 63`、`Schema talent_platform is up to date. No migration necessary.`；应用启动耗时 4.045 秒。

## 备份与产物

| 项目 | 证据 |
| --- | --- |
| 待发布提交 | `d973d6a7f5dcfa9a01afa17b8007fc30c1d94299` |
| 生产 JAR SHA-256 | `bf6993781fc8fbef844f661f0014dbd3e08a643370e6eaa11cc21f82db3b5274`（101,988,290 字节） |
| 发布前 JAR SHA-256 | `1722faa9aecc185308fce08110e1eee191886f42d0d3b4832def855b93f9a323` |
| 数据库备份 | `/data/talent-platform/backups/mysql/talent-platform-20261216-214521.sql.gz`（1,169,444 字节，2026-12-16 21:45:21） |
| 备份 SHA-256 | `e4ac2722e6fac5b84246b8f5465b1872782e928740cfb2b8b5273e99e1d8fa66`（`sha256sum -c` 输出 OK） |
| 发布候选 | `/data/talent-platform/releases/staging/cdn-20261216-214547`（`cdn-ready` 已指向该目录） |
| 原 JAR 与环境回退目录 | `/data/talent-platform/releases/history/cdn-activation-20261216215406-3853829` |
| CDN 主 JS | `https://static.yryhx.cn/assets/index-BK9G3JFE.js` |

上传与服务器校验：`/tmp/talent-platform.jar` 的 SHA-256 与本机一致（`bf699378…5274`）；`/tmp/talent-platform-assets` 共 119 个文件，与本地文件数一致，目录下直接为资源文件，未多套一层 `assets/`。静态资源经 `prepare-cdn-release.sh` 上传至 `oss://yryhx-talent-public-cn-shanghai/assets/`（119 objects）。

备份执行使用 `RETENTION_DAYS=3650`，未按默认 14 天保留期清理既有备份；目录内 19 份备份全部保留（最早 2026-12-01 仍在）。

## 生产验收

- 激活脚本退出码 0；`CDN_RELEASE_ACTIVE=bf6993781fc8fbef844f661f0014dbd3e08a643370e6eaa11cc21f82db3b5274`，`CDN_ASSET=https://static.yryhx.cn/assets/index-BK9G3JFE.js`。
- 重建期间出现三次短暂 502（脚本自身 `/actuator/health` 重试），随后恢复 `UP`，未触发回退。
- `docker compose ps`：`db` 为 `healthy`，`app`、`web` 为 `Up`；仅 `app` 被重建，`db`、`web` 未重建。
- 内部 `http://127.0.0.1/actuator/health` 与公网 `https://yryhx.cn/actuator/health` 均返回 `{"status":"UP"}`。
- `verify.sh` 通过：Flyway 迁移 63 条、最新 `63 success=1`，`sys_user` 计数 287（`LOGIN_SKIPPED`，未做 bootstrap 登录）。
- 宿主 `/opt/talent-platform/talent-platform.jar` 与容器内 `/app/talent-platform.jar` 哈希均为 `bf699378…5274`，与候选一致。
- Flyway 查询：`flyway_schema_history` 63 条，最新 `63 success=1`、次新 `62 success=1`；`employee` 186、`sys_user` 287，与发布前一致（本次无迁移，数据条数不应变化）。
- 路由验收：`https://yryhx.cn/` 返回 200，`https://yryhx.cn/my-portrait` 返回 200；首页引用的主 JS 为本次 `index-BK9G3JFE.js`。
- 未登录访问 `https://yryhx.cn/api/v1/auth/me` 返回 401。
- 切换前公网校验：CDN 主资源返回 200、`Content-Type: text/javascript`、`Cache-Control: max-age=31104000`、`Content-Length: 1099203`；OSS 原始地址匿名访问 403（`x-oss-ec: 0003-00000001`）。
- `yryhx.cn` 与 `static.yryhx.cn` 证书到期日均为 2027-01-30 23:59:59 GMT，剩余约 45 天。
- `.env` 中 `CDN_BASE_URL=https://static.yryhx.cn` 由激活脚本写入，未人工修改。

## 观察窗口

- 激活时间：2026-12-16 21:54:06 CST；应用启动 2026-12-16 21:54:11，耗时 4.045 秒，无重启。
- 观察窗口：2026-12-16 21:54:06 至 22:04:29 CST（约 10 分 23 秒），公网与内部健康接口持续 `UP`，容器状态稳定（`app` Up 10 分钟，`db` healthy，`web` Up）。
- 应用日志 `ERROR`/`Exception` 匹配 0 条；`web` 日志 502 计数 3，均在容器重建窗口内，此后无新增。

## 未验证项

- 未使用生产授权员工账号登录走查本人培养画像页面，也未核对考试趋势名次与练习趋势满分的实际展示数据（本次只验证了路由 200、主资源一致、未登录 401 与后端/迁移/哈希一致性）。
- 未做越权抽查（如低权限账号访问他人画像接口的拒绝行为）。
- 未做数据库恢复演练；未确认云盘快照与异地备份策略。

## 回退

应用回退可使用 `/data/talent-platform/releases/history/cdn-activation-20261216215406-3853829` 中的旧 JAR 与 `.env`，仅回滚应用与环境变量；本次无新迁移，数据库结构无需回退。回退后需执行 `docker compose up -d --no-deps --force-recreate app` 并复核健康接口。数据库恢复需先评估发布后新增业务数据，按受控流程单独执行，不得直接用旧备份覆盖线上库。
