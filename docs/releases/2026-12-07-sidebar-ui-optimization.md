# 2026-12-07 侧栏与菜单 UI 优化发布

## 版本与行为

[PR #99](https://github.com/Heart1ess1/talent-development-platform/pull/99) 已合并，待发布提交为 `4f0840303c0d87dd0c1714f2d0df2eed4acc928f`（`Merge pull request #99 from Heart1ess1/feat/ui-optimization`）。北京时间 **2026-12-07 00:17:57** 开始生产激活。

本次发布为前端界面优化：侧栏与菜单支持键盘聚焦、回车激活，补齐菜单展开语义并修正长按空格的默认行为，补充侧栏尺寸与焦点样式变量。后端代码与数据库结构未变，无新增迁移。

## 构建与迁移验证

- 构建前设置 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`，Maven 输出 `platform encoding: UTF-8`。
- 后端 `mvn clean package`：372 项执行，失败 0、错误 0、跳过 127，`BUILD SUCCESS`。
- 前端 `pnpm install --frozen-lockfile`、`pnpm test`、`pnpm build` 全部通过，`frontend/dist/assets` 共 115 个文件。
- 生产激活时 Flyway 日志：`Successfully validated 63 migrations`；`Current version of schema talent_platform: 63`，`Schema is up to date. No migration necessary.`（本次无新迁移）。

## 备份与产物

| 项目 | 证据 |
| --- | --- |
| 待发布提交 | `4f0840303c0d87dd0c1714f2d0df2eed4acc928f` |
| 生产 JAR SHA-256 | `1722faa9aecc185308fce08110e1eee191886f42d0d3b4832def855b93f9a323` |
| 发布前 JAR SHA-256 | `8ffea9c7428faac8d26b0fad7e0d4063a1ce51fb6666db799331044ff6c2698a` |
| 数据库备份 | `/data/talent-platform/backups/mysql/talent-platform-20261207-001547.sql.gz`（996,019 字节，2026-12-07 00:15:47 +0800） |
| 备份 SHA-256 | `54064f0e0e23e04b348478e921b11a9f382bb5bada59d1e59f6092c2dd027971`（`sha256sum -c` 通过） |
| 发布候选 | `/data/talent-platform/releases/staging/cdn-20261207-001607` |
| 原 JAR 与环境回退目录 | `/data/talent-platform/releases/history/cdn-activation-20261207001757-2237195` |
| CDN 主 JS | `https://static.yryhx.cn/assets/index-V0UJ-XNo.js` |

上传与服务器校验：`/tmp/talent-platform.jar` 的 SHA-256 与本机一致；`/tmp/talent-platform-assets` 共 115 个文件，目录下直接为资源文件，未多套一层 `assets/`。静态资源经既有准备脚本上传至 `oss://yryhx-talent-public-cn-shanghai/assets/`。

备份执行使用 `RETENTION_DAYS=3650`，避免脚本按默认 14 天保留期清理既有备份；旧备份均保留。

## 生产验收

- 激活脚本退出码 0，耗时约 8 秒；重建期间出现三次短暂 502（16:17:57/59/18:01 UTC，均为脚本自身的 `/actuator/health` 重试），随后恢复 `UP`，未触发回退。
- `docker compose ps`：`db` 为 `healthy`，`app`、`web` 为 `Up`；仅 `app` 被重建，`db`、`web` 未重建。
- 内部 `http://127.0.0.1/actuator/health` 与公网 `https://yryhx.cn/actuator/health` 均返回 `{"status":"UP"}`。
- `verify.sh` 通过：`/data` 挂载与容器挂载路径正确，Flyway 迁移 63 条、最新 `63 success=1`，`sys_user` 计数 287。
- 宿主 `/opt/talent-platform/talent-platform.jar` 与容器内 `/app/talent-platform.jar` 哈希均为 `1722faa9...f9a323`，与候选一致。
- `https://yryhx.cn/` 返回 200，`https://yryhx.cn/leave-requests` 返回 200；首页引用的主 JS 为本次 `index-V0UJ-XNo.js`；`https://yryhx.cn/api/v1/auth/me` 未登录返回 401。
- 切换前公网校验：CDN 主资源返回 200、`Content-Type: text/javascript`、`Cache-Control: max-age=31104000`；OSS 原始地址匿名访问 403。
- `yryhx.cn` 与 `static.yryhx.cn` 证书到期日均为 2027-01-31，剩余 55 天。
- `.env` 中 `CDN_BASE_URL=https://static.yryhx.cn` 由激活脚本写入，未人工修改。

## 观察窗口

- 激活时间：2026-12-07 00:17:57 CST；应用启动耗时 3.814 秒，`app` 重启次数 0。
- 观察窗口：2026-12-07 00:17:57 至 00:28:40 CST（约 10 分 43 秒），公网健康接口持续 `UP`。
- 应用日志 `ERROR`/`Exception` 匹配 2 条，均为 Tomcat 对畸形 Host 头（`The host [_] is not valid`）的请求解析记录（00:24:04、00:25:01），属外部扫描流量，非业务异常；与发布前基线同类，无启动或迁移相关异常。
- `web` 日志 502 计数 3，均在 00:17:57/59、00:18:01 的容器重建窗口，此后无 502。

## 未验证项

- 未使用生产授权账号完成侧栏菜单键盘操作与业务页面走查（本次仅完成健康、哈希、迁移、路由与匿名权限校验）。
- 未做数据库恢复演练；未确认云盘快照与异地备份策略。

## 回退

应用回退可使用上述历史目录中的 JAR 与环境备份，仅回滚应用与 `.env`；本次无新迁移，数据库结构无需回退。数据库恢复需先评估发布后新增业务数据，按受控流程单独执行，不得直接用旧备份覆盖线上库。
