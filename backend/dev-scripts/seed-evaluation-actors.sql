-- =====================================================================================
-- 【仅限本地开发库】评价流程演示账号与关系（技管导师 / 技能导师 / 区域经理 / 站长）
-- 目标实例：本机 Docker 容器 talent-platform-mysql-1，库 talent_platform（端口以本地环境为准）
-- 严禁在任何线上实例执行本脚本。
--
-- 执行方式（项目根目录，PowerShell；root 密码从环境变量读取，不在仓库记录）：
--   $env:MYSQL_ROOT_PASSWORD = '<本地 root 密码>'
--   docker cp backend\dev-scripts\seed-evaluation-actors.sql talent-platform-mysql-1:/tmp/seed-evaluation-actors.sql
--   docker exec talent-platform-mysql-1 mysql --default-character-set=utf8mb4 -uroot -p"$env:MYSQL_ROOT_PASSWORD" -e "SET @demo_eval_actors_confirmed=1; source /tmp/seed-evaluation-actors.sql"
-- 护栏：DATABASE() 必须为 talent_platform 且显式传入 @demo_eval_actors_confirmed=1，否则直接报错中止。
--
-- 幂等：账号按 username 唯一键先查后插并归一化密码/角色/状态；范围与班级绑定用 INSERT IGNORE；
--       员工导师字段按板块重新赋值。重复执行不会产生重复账号或重复关系。
-- 清理：backend\dev-scripts\cleanup-evaluation-actors.sql（只删本脚本创建的 [DEMO] 账号与关系）。
--
-- 演示账号初始密码由本地约定，仓库仅保留下方 BCrypt 哈希（不可逆），不在脚本中记录明文。
-- =====================================================================================
USE talent_platform;
SET NAMES utf8mb4;

-- -------------------------------------------------------------------------------------
-- 0. 环境护栏：必须是本地演示库且调用方显式确认
-- -------------------------------------------------------------------------------------
SET @demo_guard := IF(DATABASE() = 'talent_platform' AND IFNULL(@demo_eval_actors_confirmed, 0) = 1,
                      'SELECT 1',
                      'SELECT 1 FROM `ABORT_非本地演示库或未显式确认_脚本已中止`');
PREPARE demo_guard_stmt FROM @demo_guard;
EXECUTE demo_guard_stmt;
DEALLOCATE PREPARE demo_guard_stmt;

-- -------------------------------------------------------------------------------------
-- 1. 账号：8 个 [DEMO] 演示账号（初始密码为本地约定值，仓库不记录明文）
--    tech=技管导师(读 employee.mentor_user_id)，skill=技能导师(读 employee.skill_mentor_user_id)
-- -------------------------------------------------------------------------------------
SET @demo_pwd := '$2a$10$G/3M7nT2RTDR8o.huuHSs.kkETu2aAPtQga5z/sMzLGnLyHvGQRZu';

INSERT INTO sys_user(username,password_hash,display_name,role,enabled,must_change_password)
SELECT 'DEMO_TECH_01',@demo_pwd,'[DEMO]技管导师一','MENTOR',1,0
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username='DEMO_TECH_01');
INSERT INTO sys_user(username,password_hash,display_name,role,enabled,must_change_password)
SELECT 'DEMO_TECH_02',@demo_pwd,'[DEMO]技管导师二','MENTOR',1,0
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username='DEMO_TECH_02');
INSERT INTO sys_user(username,password_hash,display_name,role,enabled,must_change_password)
SELECT 'DEMO_SKILL_01',@demo_pwd,'[DEMO]技能导师一','MENTOR',1,0
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username='DEMO_SKILL_01');
INSERT INTO sys_user(username,password_hash,display_name,role,enabled,must_change_password)
SELECT 'DEMO_SKILL_02',@demo_pwd,'[DEMO]技能导师二','MENTOR',1,0
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username='DEMO_SKILL_02');
INSERT INTO sys_user(username,password_hash,display_name,role,enabled,must_change_password)
SELECT 'DEMO_AREA_01',@demo_pwd,'[DEMO]区域经理一','AREA_MANAGER',1,0
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username='DEMO_AREA_01');
INSERT INTO sys_user(username,password_hash,display_name,role,enabled,must_change_password)
SELECT 'DEMO_AREA_02',@demo_pwd,'[DEMO]区域经理二','AREA_MANAGER',1,0
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username='DEMO_AREA_02');
INSERT INTO sys_user(username,password_hash,display_name,role,enabled,must_change_password)
SELECT 'DEMO_STATION_01',@demo_pwd,'[DEMO]站长一','STATION_MANAGER',1,0
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username='DEMO_STATION_01');
INSERT INTO sys_user(username,password_hash,display_name,role,enabled,must_change_password)
SELECT 'DEMO_STATION_02',@demo_pwd,'[DEMO]站长二','STATION_MANAGER',1,0
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username='DEMO_STATION_02');

-- 已存在时归一化（保证密码、角色、启用状态、免改密与展示名一致）
UPDATE sys_user SET password_hash=@demo_pwd,enabled=1,must_change_password=0,security_version=security_version+1
WHERE username IN ('DEMO_TECH_01','DEMO_TECH_02','DEMO_SKILL_01','DEMO_SKILL_02',
                   'DEMO_AREA_01','DEMO_AREA_02','DEMO_STATION_01','DEMO_STATION_02');

-- 主角色行（sys_user_role 主键为 user_id+role_code，可重复执行）
INSERT IGNORE INTO sys_user_role(user_id,role_code,is_primary,assigned_by)
SELECT id,'MENTOR',true,id FROM sys_user WHERE username IN ('DEMO_TECH_01','DEMO_TECH_02','DEMO_SKILL_01','DEMO_SKILL_02');
INSERT IGNORE INTO sys_user_role(user_id,role_code,is_primary,assigned_by)
SELECT id,'AREA_MANAGER',true,id FROM sys_user WHERE username IN ('DEMO_AREA_01','DEMO_AREA_02');
INSERT IGNORE INTO sys_user_role(user_id,role_code,is_primary,assigned_by)
SELECT id,'STATION_MANAGER',true,id FROM sys_user WHERE username IN ('DEMO_STATION_01','DEMO_STATION_02');

-- -------------------------------------------------------------------------------------
-- 2. 关系：技管导师/技能导师按板块落到员工档案；站长/区域经理写入范围表
--    板块 1 → 一号；板块 2 → 二号；无板块员工归一号。
-- -------------------------------------------------------------------------------------
SET @tech01  := (SELECT id FROM sys_user WHERE username='DEMO_TECH_01');
SET @tech02  := (SELECT id FROM sys_user WHERE username='DEMO_TECH_02');
SET @skill01 := (SELECT id FROM sys_user WHERE username='DEMO_SKILL_01');
SET @skill02 := (SELECT id FROM sys_user WHERE username='DEMO_SKILL_02');
SET @area01  := (SELECT id FROM sys_user WHERE username='DEMO_AREA_01');
SET @area02  := (SELECT id FROM sys_user WHERE username='DEMO_AREA_02');
SET @st01    := (SELECT id FROM sys_user WHERE username='DEMO_STATION_01');
SET @st02    := (SELECT id FROM sys_user WHERE username='DEMO_STATION_02');
SET @station1 := (SELECT id FROM service_station ORDER BY id LIMIT 1);
SET @station2 := (SELECT id FROM service_station ORDER BY id LIMIT 1 OFFSET 1);

UPDATE employee SET mentor_user_id=@tech02        WHERE business_unit_id=2;
UPDATE employee SET mentor_user_id=@tech01        WHERE business_unit_id<>2 OR business_unit_id IS NULL;
UPDATE employee SET skill_mentor_user_id=@skill02 WHERE business_unit_id=2;
UPDATE employee SET skill_mentor_user_id=@skill01 WHERE business_unit_id<>2 OR business_unit_id IS NULL;

INSERT IGNORE INTO station_manager_scope(user_id,station_id) VALUES(@st01,@station1),(@st02,@station2);
-- 区域经理一：站点1；区域经理二：站点1、站点2（同一站点多人时评分取平均，用于演示多人评分）
INSERT IGNORE INTO area_manager_scope(user_id,station_id) VALUES(@area01,@station1),(@area02,@station1),(@area02,@station2);

-- -------------------------------------------------------------------------------------
-- 3. 班主任：沿用已有培训管理员绑定，只给“尚无任何班主任”的班级补绑定，不覆盖不删除
-- -------------------------------------------------------------------------------------
INSERT IGNORE INTO training_admin_class_scope(user_id,class_id,created_by)
SELECT t.id,c.id,t.id
FROM dictionary_item c
JOIN (SELECT MIN(u.id) AS id FROM sys_user u
      WHERE u.enabled=1 AND u.username NOT LIKE 'DEMO\_%'
        AND EXISTS (SELECT 1 FROM sys_user_role r WHERE r.user_id=u.id AND r.role_code='TRAINING_ADMIN')) t
WHERE c.type_code='CLASS' AND c.enabled=1
  AND NOT EXISTS (SELECT 1 FROM training_admin_class_scope s WHERE s.class_id=c.id);

-- -------------------------------------------------------------------------------------
-- 4. 执行后自检输出（覆盖率为 0 或存在 NULL 时需人工检查）
-- -------------------------------------------------------------------------------------
SELECT '演示账号' AS 检查项, COUNT(*) AS 数量 FROM sys_user WHERE username LIKE 'DEMO\_%' AND username NOT LIKE 'DEMO2026%';
SELECT '缺技管导师的员工' AS 检查项, COUNT(*) AS 数量 FROM employee WHERE mentor_user_id IS NULL OR mentor_user_id NOT IN (SELECT id FROM sys_user WHERE username LIKE 'DEMO\_%');
SELECT '缺技能导师的员工' AS 检查项, COUNT(*) AS 数量 FROM employee WHERE skill_mentor_user_id IS NULL OR skill_mentor_user_id NOT IN (SELECT id FROM sys_user WHERE username LIKE 'DEMO\_%');
SELECT '无站长的站点' AS 检查项, COUNT(*) AS 数量 FROM service_station s WHERE NOT EXISTS (SELECT 1 FROM station_manager_scope m WHERE m.station_id=s.id);
SELECT '无区域经理的站点' AS 检查项, COUNT(*) AS 数量 FROM service_station s WHERE NOT EXISTS (SELECT 1 FROM area_manager_scope m WHERE m.station_id=s.id);
SELECT '无班主任的班级' AS 检查项, COUNT(*) AS 数量 FROM dictionary_item c WHERE c.type_code='CLASS' AND c.enabled=1 AND NOT EXISTS (SELECT 1 FROM training_admin_class_scope s WHERE s.class_id=c.id);
