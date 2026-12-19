-- =====================================================================================
-- 【仅限本地开发库】清理评价流程演示账号与关系（seed-evaluation-actors.sql 的回滚脚本）
-- 目标实例：本机 Docker 容器 talent-platform-mysql-1，库 talent_platform（端口以本地环境为准）
-- 严禁在任何线上实例执行本脚本。
--
-- 执行方式（项目根目录，PowerShell；root 密码从环境变量读取，不在仓库记录）：
--   $env:MYSQL_ROOT_PASSWORD = '<本地 root 密码>'
--   docker cp backend\dev-scripts\cleanup-evaluation-actors.sql talent-platform-mysql-1:/tmp/cleanup-evaluation-actors.sql
--   docker exec talent-platform-mysql-1 mysql --default-character-set=utf8mb4 -uroot -p"$env:MYSQL_ROOT_PASSWORD" -e "SET @demo_eval_actors_confirmed=1; source /tmp/cleanup-evaluation-actors.sql"
-- 护栏：DATABASE() 必须为 talent_platform 且显式传入 @demo_eval_actors_confirmed=1，否则直接报错中止。
--
-- 删除范围（只限本脚本创建的 [DEMO] 账号及其关系）：
--   1) 8 个 DEMO_* 演示账号的 sys_user 与 sys_user_role；
--   2) 它们的站长范围、区域经理范围、带班班级绑定；
--   3) 员工档案中被改成演示账号的 mentor_user_id / skill_mentor_user_id 还原为既有 mentor 账号
--      （若该账号不存在则置 NULL，避免悬空外键）。
-- 不删除：员工账号、用户自建的培训管理员账号及其班级绑定、任何评价/任务/汇总数据。
-- 注意：若曾用演示账号发布方案并生成评分任务，清理后这些任务会缺少评分人；
--       请先在“调整评分人”里换人，或重开/重新发布方案，再执行本脚本。
-- =====================================================================================
USE talent_platform;
SET NAMES utf8mb4;

SET @demo_guard := IF(DATABASE() = 'talent_platform' AND IFNULL(@demo_eval_actors_confirmed, 0) = 1,
                      'SELECT 1',
                      'SELECT 1 FROM `ABORT_非本地演示库或未显式确认_脚本已中止`');
PREPARE demo_guard_stmt FROM @demo_guard;
EXECUTE demo_guard_stmt;
DEALLOCATE PREPARE demo_guard_stmt;

DROP TEMPORARY TABLE IF EXISTS demo_eval_actor_user;
CREATE TEMPORARY TABLE demo_eval_actor_user(id BIGINT PRIMARY KEY);
INSERT INTO demo_eval_actor_user(id)
SELECT id FROM sys_user
WHERE username IN ('DEMO_TECH_01','DEMO_TECH_02','DEMO_SKILL_01','DEMO_SKILL_02',
                   'DEMO_AREA_01','DEMO_AREA_02','DEMO_STATION_01','DEMO_STATION_02');

-- 还原员工导师字段到既有 mentor 账号
SET @fallback_mentor := (SELECT id FROM sys_user
                         WHERE username='mentor' AND id NOT IN (SELECT id FROM demo_eval_actor_user)
                         LIMIT 1);
UPDATE employee SET mentor_user_id=@fallback_mentor
WHERE mentor_user_id IN (SELECT id FROM demo_eval_actor_user);
UPDATE employee SET skill_mentor_user_id=@fallback_mentor
WHERE skill_mentor_user_id IN (SELECT id FROM demo_eval_actor_user);

DELETE FROM station_manager_scope WHERE user_id IN (SELECT id FROM demo_eval_actor_user);
DELETE FROM area_manager_scope    WHERE user_id IN (SELECT id FROM demo_eval_actor_user);
DELETE FROM training_admin_class_scope WHERE user_id IN (SELECT id FROM demo_eval_actor_user);
DELETE FROM sys_user_role WHERE user_id IN (SELECT id FROM demo_eval_actor_user);
DELETE FROM sys_user      WHERE id      IN (SELECT id FROM demo_eval_actor_user);
DROP TEMPORARY TABLE IF EXISTS demo_eval_actor_user;

SELECT '剩余演示账号' AS 检查项, COUNT(*) AS 数量 FROM sys_user WHERE username LIKE 'DEMO\_%' AND username NOT LIKE 'DEMO2026%';
