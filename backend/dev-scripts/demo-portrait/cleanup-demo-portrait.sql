-- =====================================================================================
-- 【仅限本地开发库】清理员工培养画像演示数据（一键回滚）
-- 目标实例：本机 Docker 容器 talent-platform-mysql-1，localhost:3306，库 talent_platform
-- 严禁在生产库（139.224.51.21 或任何线上实例）执行本脚本。
--
-- 执行方式（项目根目录，PowerShell）：
--   docker cp backend\dev-scripts\demo-portrait\cleanup-demo-portrait.sql talent-platform-mysql-1:/tmp/cleanup-demo-portrait.sql
--   docker exec talent-platform-mysql-1 mysql --default-character-set=utf8mb4 -uroot -proot_dev -e "SET @demo_portrait_confirmed=1; source /tmp/cleanup-demo-portrait.sql"
-- 注意：脚本开头的护栏要求 DATABASE() 为 talent_platform 且已显式传入 @demo_portrait_confirmed=1，
--       任一条件不满足会直接报错中止，不会执行任何删除。
--
-- 删除范围：
--   1) 名称带 [DEMO] 前缀的课程/场次/课件/培养计划/闯关任务/试卷/考试计划及其全部子数据；
--   2) 工号 DEMO2026% 演示员工的评分任务、评价、绩效名单、调站申请、位置报备等过程数据；
--   3) 把演示员工的 station_id / mentor_user_id / skill_mentor_user_id 还原为 NULL。
-- 不影响：既有 employee 1「新员工」的 7 条位置报备与 1 条调站申请、题库、字典、账号等既有数据。
-- =====================================================================================
USE talent_platform;
SET NAMES utf8mb4;

-- -------------------------------------------------------------------------------------
-- 0. 环境护栏：必须是本地演示库且调用方显式确认；
--    任一条件不满足时下面的动态语句会引用不存在的表而报错，mysql 客户端随即中止脚本。
-- -------------------------------------------------------------------------------------
SET @demo_guard := IF(DATABASE() = 'talent_platform' AND IFNULL(@demo_portrait_confirmed, 0) = 1,
                      'SELECT 1',
                      'SELECT 1 FROM `ABORT_非本地演示库或未显式确认_脚本已中止`');
PREPARE demo_guard_stmt FROM @demo_guard;
EXECUTE demo_guard_stmt;
DEALLOCATE PREPARE demo_guard_stmt;

SET @admin := 3;

-- 绩效分组只删“成员全部是演示员工”的组：先把这些组 id 落到临时表，再按 id 删成员和分组；
-- 含真实成员的分组保持不动（成员表 group_id 外键为 RESTRICT，必须先删成员再删分组）。
DROP TEMPORARY TABLE IF EXISTS demo_perf_group_ids;
CREATE TEMPORARY TABLE demo_perf_group_ids (id BIGINT PRIMARY KEY);
INSERT INTO demo_perf_group_ids(id)
SELECT g.id FROM monthly_performance_group g
 WHERE g.talent_batch_id = 1 AND g.version = 1 AND g.created_by = @admin
   AND g.period_month BETWEEN '2026-07-01' AND '2026-11-01'
   AND EXISTS (SELECT 1 FROM monthly_performance_member m JOIN employee e ON e.id = m.employee_id
                WHERE m.group_id = g.id AND e.employee_no LIKE 'DEMO2026%')
   AND NOT EXISTS (SELECT 1 FROM monthly_performance_member m JOIN employee e ON e.id = m.employee_id
                    WHERE m.group_id = g.id AND e.employee_no NOT LIKE 'DEMO2026%');

DELETE m FROM monthly_performance_member m
  JOIN demo_perf_group_ids d ON d.id = m.group_id;

DELETE g FROM monthly_performance_group g
  JOIN demo_perf_group_ids d ON d.id = g.id;

DROP TEMPORARY TABLE demo_perf_group_ids;

DELETE m FROM monthly_performance_member m
  JOIN employee e ON e.id = m.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%';

DELETE ss FROM score_summary ss
  JOIN employee e ON e.id = ss.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%' AND ss.summary_type = 'MONTH'
   AND ss.period_key BETWEEN '2026-07' AND '2026-11';

DELETE r FROM task_submission_review r
  JOIN task_submission s ON s.id = r.submission_id
  JOIN task_assignment a ON a.id = s.assignment_id
  JOIN employee e ON e.id = a.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%';

DELETE s FROM task_submission s
  JOIN task_assignment a ON a.id = s.assignment_id
  JOIN employee e ON e.id = a.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%';

DELETE a FROM task_assignment a
  JOIN employee e ON e.id = a.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%';

DELETE a FROM task_assignment a
  JOIN challenge_task t ON t.id = a.task_id
 WHERE t.title LIKE '[DEMO]%';

DELETE m FROM task_reviewer_scope_member m
  JOIN task_reviewer_scope rs ON rs.id = m.scope_id
  JOIN challenge_task t ON t.id = rs.task_id
 WHERE t.title LIKE '[DEMO]%';

DELETE rs FROM task_reviewer_scope rs
  JOIN challenge_task t ON t.id = rs.task_id
 WHERE t.title LIKE '[DEMO]%';

DELETE FROM challenge_task WHERE title LIKE '[DEMO]%';
DELETE FROM training_plan WHERE name LIKE '[DEMO]%';

DELETE at FROM exam_attempt at
  JOIN employee e ON e.id = at.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%';

DELETE at FROM exam_attempt at
  JOIN exam_plan p ON p.id = at.plan_id
 WHERE p.name LIKE '[DEMO]%';

DELETE ea FROM exam_assignment ea
  JOIN employee e ON e.id = ea.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%';

DELETE ea FROM exam_assignment ea
  JOIN exam_plan p ON p.id = ea.plan_id
 WHERE p.name LIKE '[DEMO]%';

DELETE eq FROM exam_paper_question eq
  JOIN exam_paper p ON p.id = eq.paper_id
 WHERE p.name LIKE '[DEMO]%';

DELETE FROM exam_plan WHERE name LIKE '[DEMO]%';
DELETE FROM exam_paper WHERE name LIKE '[DEMO]%';

DELETE s FROM exam_daily_session s
  JOIN exam_daily_plan p ON p.id = s.plan_id
 WHERE p.name LIKE '[DEMO]%';

DELETE pt FROM exam_daily_participant pt
  JOIN exam_daily_plan p ON p.id = pt.plan_id
 WHERE p.name LIKE '[DEMO]%';

DELETE FROM exam_daily_plan WHERE name LIKE '[DEMO]%';

DELETE a FROM attendance a
  JOIN course_session s ON s.id = a.session_id
 WHERE s.title LIKE '[DEMO]%';

DELETE ce FROM course_enrollment ce
  JOIN course_session s ON s.id = ce.session_id
 WHERE s.title LIKE '[DEMO]%';

DELETE v FROM course_material_view_session v
  JOIN course_material m ON m.id = v.material_id
  JOIN course c ON c.id = m.course_id
 WHERE c.name LIKE '[DEMO]%';

DELETE m FROM course_material m
  JOIN course c ON c.id = m.course_id
 WHERE c.name LIKE '[DEMO]%';

DELETE s FROM course_session s
  JOIN course c ON c.id = s.course_id
 WHERE c.name LIKE '[DEMO]%';

DELETE FROM course WHERE name LIKE '[DEMO]%';

DELETE r FROM station_change_request r
  JOIN employee e ON e.id = r.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%';

DELETE l FROM employee_location_report l
  JOIN employee e ON e.id = l.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%';

UPDATE employee SET station_id = NULL, mentor_user_id = NULL, skill_mentor_user_id = NULL
 WHERE employee_no LIKE 'DEMO2026%';

-- 清理结果自检：以下计数应全部为 0，且 employee 1 的既有数据不受影响
SELECT 'course' t, COUNT(*) c FROM course WHERE name LIKE '[DEMO]%'
UNION ALL SELECT 'course_session', COUNT(*) FROM course_session WHERE title LIKE '[DEMO]%'
UNION ALL SELECT 'course_material', COUNT(*) FROM course_material m JOIN course c ON c.id=m.course_id WHERE c.name LIKE '[DEMO]%'
UNION ALL SELECT 'course_enrollment', COUNT(*) FROM course_enrollment ce JOIN course_session s ON s.id=ce.session_id WHERE s.title LIKE '[DEMO]%'
UNION ALL SELECT 'attendance', COUNT(*) FROM attendance a JOIN course_session s ON s.id=a.session_id WHERE s.title LIKE '[DEMO]%'
UNION ALL SELECT 'material_view', COUNT(*) FROM course_material_view_session v JOIN course_material m ON m.id=v.material_id JOIN course c ON c.id=m.course_id WHERE c.name LIKE '[DEMO]%'
UNION ALL SELECT 'training_plan', COUNT(*) FROM training_plan WHERE name LIKE '[DEMO]%'
UNION ALL SELECT 'challenge_task', COUNT(*) FROM challenge_task WHERE title LIKE '[DEMO]%'
UNION ALL SELECT 'task_assignment', COUNT(*) FROM task_assignment a JOIN employee e ON e.id=a.employee_id WHERE e.employee_no LIKE 'DEMO2026%'
UNION ALL SELECT 'task_submission', COUNT(*) FROM task_submission s JOIN task_assignment a ON a.id=s.assignment_id JOIN employee e ON e.id=a.employee_id WHERE e.employee_no LIKE 'DEMO2026%'
UNION ALL SELECT 'exam_paper', COUNT(*) FROM exam_paper WHERE name LIKE '[DEMO]%'
UNION ALL SELECT 'exam_plan', COUNT(*) FROM exam_plan WHERE name LIKE '[DEMO]%'
UNION ALL SELECT 'exam_attempt', COUNT(*) FROM exam_attempt at JOIN exam_plan p ON p.id=at.plan_id WHERE p.name LIKE '[DEMO]%'
UNION ALL SELECT 'score_summary', COUNT(*) FROM score_summary ss JOIN employee e ON e.id=ss.employee_id WHERE e.employee_no LIKE 'DEMO2026%'
UNION ALL SELECT 'perf_group', COUNT(*) FROM monthly_performance_group WHERE talent_batch_id=1 AND version=1 AND created_by=@admin AND period_month BETWEEN '2026-07-01' AND '2026-11-01'
UNION ALL SELECT 'perf_member', COUNT(*) FROM monthly_performance_member m JOIN employee e ON e.id=m.employee_id WHERE e.employee_no LIKE 'DEMO2026%'
UNION ALL SELECT 'station_change', COUNT(*) FROM station_change_request r JOIN employee e ON e.id=r.employee_id WHERE e.employee_no LIKE 'DEMO2026%'
UNION ALL SELECT 'location_report', COUNT(*) FROM employee_location_report l JOIN employee e ON e.id=l.employee_id WHERE e.employee_no LIKE 'DEMO2026%'
UNION ALL SELECT 'daily_practice_plan', COUNT(*) FROM exam_daily_plan WHERE name LIKE '[DEMO]%'
UNION ALL SELECT 'daily_practice_participant', COUNT(*) FROM exam_daily_participant pt JOIN exam_daily_plan dp ON dp.id=pt.plan_id WHERE dp.name LIKE '[DEMO]%'
UNION ALL SELECT 'daily_practice_session', COUNT(*) FROM exam_daily_session s JOIN exam_daily_plan dp ON dp.id=s.plan_id WHERE dp.name LIKE '[DEMO]%'
UNION ALL SELECT 'employee1_location_kept', COUNT(*) FROM employee_location_report WHERE employee_id = 1
UNION ALL SELECT 'employee1_station_change_kept', COUNT(*) FROM station_change_request WHERE employee_id = 1;
