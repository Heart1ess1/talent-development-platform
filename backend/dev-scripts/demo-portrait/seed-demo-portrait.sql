-- =====================================================================================
-- 【仅限本地开发库】员工培养画像演示数据（覆盖七个页签）
-- 目标实例：本机 Docker 容器 talent-platform-mysql-1，localhost:3306，库 talent_platform
-- 严禁在生产库（139.224.51.21 或任何线上实例）执行本脚本。
--
-- 执行方式（项目根目录，PowerShell；已在本地验证）：
--   docker cp backend\dev-scripts\demo-portrait\seed-demo-portrait.sql talent-platform-mysql-1:/tmp/seed-demo-portrait.sql
--   docker exec talent-platform-mysql-1 mysql --default-character-set=utf8mb4 -uroot -proot_dev -e "SET @demo_portrait_confirmed=1; source /tmp/seed-demo-portrait.sql"
-- 注意：脚本开头的护栏要求 DATABASE() 为 talent_platform 且已显式传入 @demo_portrait_confirmed=1，
--       任一条件不满足会直接报错中止，不会执行任何删除或写入。
--
-- 幂等性：脚本第 1 段先删除自己上次写入的数据（[DEMO] 前缀的课程/任务/考试实体 +
--         DEMO2026* 演示员工的过程数据），再重新生成；重复执行不会产生重复或错乱数据。
--         清理脚本与之等价：backend\dev-scripts\demo-portrait\cleanup-demo-portrait.sql
--
-- 可识别性：所有新建的课程、场次、课件、培养计划、闯关任务、试卷、考试计划、每日练习计划名称统一带 [DEMO] 前缀；
--           所有过程数据只落在工号形如 DEMO2026% 的演示员工上（不含既有 employee 1「新员工」，
--           其 7 条位置报备和 1 条调站申请保持原样）。
--
-- 副作用：会为演示员工补齐 station_id / mentor_user_id / skill_mentor_user_id（原本为 NULL），
--         清理脚本会把这三个字段还原为 NULL。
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

SET @ref    := '2026-12-16 00:00:00';   -- 演示数据参照“今天”
SET @admin  := 3;                        -- sys_user: 培训管理员，作为创建人/签到操作人
SET @mentor := 4;                        -- sys_user: 导师，作为评分人与调站审批人

-- -------------------------------------------------------------------------------------
-- 1. 删除本脚本上次写入的数据（与 cleanup-demo-portrait.sql 完全一致）
--    绩效分组只删“成员全部是演示员工”的组：先把这些组 id 落到临时表，再按 id 删成员和分组；
--    含真实成员的分组保持不动（成员表 group_id 外键为 RESTRICT，必须先删成员再删分组）。
-- -------------------------------------------------------------------------------------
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

-- -------------------------------------------------------------------------------------
-- 2. 服务站与导师归属（页签「服务站与位置」与画像头部依赖）
-- -------------------------------------------------------------------------------------
UPDATE employee
   SET station_id = (SELECT id FROM service_station WHERE name = '机动车'),
       mentor_user_id = @mentor,
       skill_mentor_user_id = @mentor
 WHERE employee_no LIKE 'DEMO2026%';

-- -------------------------------------------------------------------------------------
-- 3. 课程学习：3 门课程 / 6 个场次（4 场已结束 + 2 场未开始）/ 4 份课件
-- -------------------------------------------------------------------------------------
INSERT INTO course(name, description, enabled, created_by) VALUES
 ('[DEMO] 岗位安全与作业规范', '演示数据：安全规章、作业标准与现场风险识别', 1, @admin),
 ('[DEMO] 城轨信号设备维护基础', '演示数据：信号设备巡检、常见故障判断与基础维护', 1, @admin),
 ('[DEMO] 服务礼仪与应急处置', '演示数据：服务话术、乘客沟通与突发情况处置', 1, @admin);

SET @c1 := (SELECT id FROM course WHERE name = '[DEMO] 岗位安全与作业规范');
SET @c2 := (SELECT id FROM course WHERE name = '[DEMO] 城轨信号设备维护基础');
SET @c3 := (SELECT id FROM course WHERE name = '[DEMO] 服务礼仪与应急处置');

INSERT INTO course_session(course_id, title, location, delivery_mode, hours, starts_at, ends_at, checkin_starts_at, checkin_ends_at, checkin_code, created_by) VALUES
 (@c1, '[DEMO] 安全作业规范（上）', '机动车服务站 3F 培训室', 'OFFLINE', 2.0, '2026-08-05 09:00:00', '2026-08-05 11:00:00', '2026-08-05 08:40:00', '2026-08-05 09:30:00', 'DEMO9001', @admin),
 (@c2, '[DEMO] 信号设备巡检基础', '城轨一号线车辆段培训室', 'OFFLINE', 2.5, '2026-09-16 14:00:00', '2026-09-16 16:30:00', '2026-09-16 13:40:00', '2026-09-16 14:30:00', 'DEMO9002', @admin),
 (@c3, '[DEMO] 服务礼仪与沟通演练', '机动车服务站 2F 演练室', 'OFFLINE', 2.0, '2026-10-21 09:30:00', '2026-10-21 11:30:00', '2026-10-21 09:10:00', '2026-10-21 10:00:00', 'DEMO9003', @admin),
 (@c1, '[DEMO] 安全作业规范（下）', '机动车服务站 3F 培训室', 'OFFLINE', 2.0, '2026-11-18 14:00:00', '2026-11-18 16:00:00', '2026-11-18 13:40:00', '2026-11-18 14:30:00', 'DEMO9004', @admin),
 (@c2, '[DEMO] 信号设备故障处置', '城轨一号线车辆段培训室', 'OFFLINE', 2.5, '2026-12-23 09:00:00', '2026-12-23 11:30:00', '2026-12-23 08:40:00', '2026-12-23 09:30:00', 'DEMO9005', @admin),
 (@c3, '[DEMO] 应急处置情景演练', '机动车服务站 2F 演练室', 'OFFLINE', 2.0, '2027-01-14 14:00:00', '2027-01-14 16:00:00', '2027-01-14 13:40:00', '2027-01-14 14:30:00', 'DEMO9006', @admin);

INSERT INTO course_material(course_id, original_name, content_type, size, storage_key, uploaded_by) VALUES
 (@c1, '[DEMO] 安全作业规范讲义.pdf', 'application/pdf', 1048576, 'demo/portrait/safety-handbook.pdf', @admin),
 (@c1, '[DEMO] 现场风险识别清单.xlsx', 'application/vnd.ms-excel', 204800, 'demo/portrait/risk-list.xlsx', @admin),
 (@c2, '[DEMO] 信号设备巡检手册.pdf', 'application/pdf', 3145728, 'demo/portrait/signal-manual.pdf', @admin),
 (@c3, '[DEMO] 服务话术示例.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', 512000, 'demo/portrait/service-script.docx', @admin);

-- 全员报名 6 个场次
INSERT INTO course_enrollment(session_id, employee_id, assigned_by)
SELECT s.id, e.id, @admin
  FROM course_session s
  JOIN course c ON c.id = s.course_id AND c.name LIKE '[DEMO]%'
  JOIN employee e ON e.employee_no LIKE 'DEMO2026%';

-- 已结束场次签到：约 4/5 出勤，其余形成 ABSENT，让课程参与图有分布
INSERT INTO attendance(session_id, employee_id, status, source, checked_at, operator_user_id, remark)
SELECT s.id, e.id, 'PRESENT', 'IMPORT', DATE_ADD(s.starts_at, INTERVAL 15 MINUTE), @admin, '演示数据：现场签到'
  FROM course_session s
  JOIN course c ON c.id = s.course_id AND c.name LIKE '[DEMO]%'
  JOIN employee e ON e.employee_no LIKE 'DEMO2026%'
 WHERE s.starts_at < @ref
   AND (MOD(e.id + DAYOFMONTH(s.starts_at), 5) <> 0 OR e.employee_no = 'DEMO2026110020');

-- 课件阅读：每人读 3/4 份
INSERT INTO course_material_view_session(material_id, employee_id, user_id, started_at, last_seen_at, ended_at, duration_seconds)
SELECT m.id, e.id, e.user_id,
       DATE_ADD('2026-11-25 19:00:00', INTERVAL MOD(e.id, 7) DAY),
       DATE_ADD('2026-11-25 19:35:00', INTERVAL MOD(e.id, 7) DAY),
       DATE_ADD('2026-11-25 19:40:00', INTERVAL MOD(e.id, 7) DAY),
       1500 + MOD(e.id, 20) * 60
  FROM course_material m
  JOIN course c ON c.id = m.course_id AND c.name LIKE '[DEMO]%'
  JOIN employee e ON e.employee_no LIKE 'DEMO2026%'
 WHERE MOD(e.id + CHAR_LENGTH(m.original_name), 4) <> 0;

-- -------------------------------------------------------------------------------------
-- 4. 闯关任务：1 个培养计划 / 4 个任务（3 个已通过 + 1 个进行中）
-- -------------------------------------------------------------------------------------
INSERT INTO training_plan(name, description, enabled, created_by)
VALUES ('[DEMO] 2026届岗位闯关计划', '演示数据：入职首年闯关任务编排', 1, @admin);

SET @plan := (SELECT id FROM training_plan WHERE name = '[DEMO] 2026届岗位闯关计划');

INSERT INTO challenge_task(title, description, requirements, deadline, created_by, training_plan_id, starts_at, schedule_mode, schedule_version) VALUES
 ('[DEMO] 安全规程学习笔记', '演示数据：完成安全规程学习并输出学习笔记', '不少于 800 字，包含风险点与对应措施', '2026-08-25 23:59:59', @admin, @plan, '2026-08-05 00:00:00', 'IMMEDIATE', 0),
 ('[DEMO] 信号设备巡检实操记录', '演示数据：跟随导师完成一次设备巡检并记录', '提交巡检记录与问题清单', '2026-09-30 23:59:59', @admin, @plan, '2026-09-01 00:00:00', 'IMMEDIATE', 0),
 ('[DEMO] 服务案例复盘报告', '演示数据：复盘一次现场服务案例', '包含经过、处置与改进建议', '2026-11-10 23:59:59', @admin, @plan, '2026-10-20 00:00:00', 'IMMEDIATE', 0),
 ('[DEMO] 冬季作业风险自查', '演示数据：结合冬季作业特点完成风险自查', '提交自查表与整改计划', '2026-12-30 23:59:59', @admin, @plan, '2026-12-10 00:00:00', 'IMMEDIATE', 0);

INSERT INTO task_reviewer_scope(task_id, batch_id, batch_name, status, created_by, updated_by)
SELECT t.id, 1, '2026届', 'ACTIVE', @admin, @admin
  FROM challenge_task t WHERE t.title LIKE '[DEMO]%';

INSERT INTO task_reviewer_scope_member(scope_id, reviewer_user_id, assigned_by)
SELECT rs.id, @mentor, @admin
  FROM task_reviewer_scope rs
  JOIN challenge_task t ON t.id = rs.task_id
 WHERE t.title LIKE '[DEMO]%';

INSERT INTO task_assignment(task_id, employee_id, batch_id_snapshot, batch_name_snapshot, business_unit_id_snapshot, business_unit_name_snapshot, scoring_scope_id, status, assigned_by, assigned_at, score_month)
SELECT t.id, e.id, 1, '2026届', e.business_unit_id, bu.name, rs.id, 'NOT_SUBMITTED', @admin, t.starts_at, DATE_FORMAT(t.deadline, '%Y-%m-01')
  FROM challenge_task t
  JOIN task_reviewer_scope rs ON rs.task_id = t.id
  JOIN employee e ON e.employee_no LIKE 'DEMO2026%'
  LEFT JOIN business_unit bu ON bu.id = e.business_unit_id
 WHERE t.title LIKE '[DEMO]%';

-- 已完成的三个任务：提交 + 通过 + 评分
INSERT INTO task_submission(assignment_id, submission_version, content, status, submitted_at, reviewed_by, reviewed_at, review_comment, score)
SELECT a.id, 1, CONCAT('演示数据：已完成「', t.title, '」并提交成果附件'), 'APPROVED',
       DATE_SUB(t.deadline, INTERVAL 3 DAY), @mentor, DATE_SUB(t.deadline, INTERVAL 1 DAY),
       '完成质量符合要求，材料完整，可继续保持',
       ROUND(78 + MOD(e.id, 5) * 2 + (CASE t.title WHEN '[DEMO] 安全规程学习笔记' THEN 0 WHEN '[DEMO] 信号设备巡检实操记录' THEN 3 ELSE 6 END), 2)
  FROM task_assignment a
  JOIN challenge_task t ON t.id = a.task_id
  JOIN employee e ON e.id = a.employee_id
 WHERE t.title IN ('[DEMO] 安全规程学习笔记', '[DEMO] 信号设备巡检实操记录', '[DEMO] 服务案例复盘报告')
   AND e.employee_no LIKE 'DEMO2026%'
   -- 郭婉的复盘报告单独造「退回 → 修改通过」两个版本，这里排除
   AND NOT (t.title = '[DEMO] 服务案例复盘报告' AND e.employee_no = 'DEMO2026110020');

UPDATE task_assignment a
  JOIN task_submission s ON s.assignment_id = a.id AND s.submission_version = 1
   SET a.status = 'APPROVED', a.final_score = s.score
 WHERE s.status = 'APPROVED';

INSERT INTO task_submission_review(submission_id, scoring_scope_id, reviewer_user_id, status, decision, score, comment, submitted_at)
SELECT s.id, a.scoring_scope_id, @mentor, 'SUBMITTED', 'PASS', s.score,
       '评分意见：符合评分标准，细节表达可再精炼', s.reviewed_at
  FROM task_submission s
  JOIN task_assignment a ON a.id = s.assignment_id
  JOIN employee e ON e.id = a.employee_id
 WHERE e.employee_no LIKE 'DEMO2026%' AND s.status = 'APPROVED';

-- 郭婉（DEMO2026110020）：服务案例复盘报告先被退回、修改后通过，形成完整版本历史
INSERT INTO task_submission(assignment_id, submission_version, content, status, submitted_at, reviewed_by, reviewed_at, review_comment, score)
SELECT a.id, 1, '演示数据：初版复盘报告', 'RETURNED', '2026-11-03 20:10:00', @mentor, '2026-11-05 09:30:00',
       '缺少数据支撑，请补充处置前后对比后重新提交', NULL
  FROM task_assignment a
  JOIN challenge_task t ON t.id = a.task_id
  JOIN employee e ON e.id = a.employee_id
 WHERE t.title = '[DEMO] 服务案例复盘报告' AND e.employee_no = 'DEMO2026110020';

INSERT INTO task_submission(assignment_id, submission_version, content, status, submitted_at, reviewed_by, reviewed_at, review_comment, score)
SELECT a.id, 2, '演示数据：补充数据对比后的复盘报告', 'APPROVED', '2026-11-08 21:05:00', @mentor, '2026-11-09 10:15:00',
       '补充材料完整，复盘结论清晰', 92.00
  FROM task_assignment a
  JOIN challenge_task t ON t.id = a.task_id
  JOIN employee e ON e.id = a.employee_id
 WHERE t.title = '[DEMO] 服务案例复盘报告' AND e.employee_no = 'DEMO2026110020';

UPDATE task_assignment a
  JOIN task_submission s ON s.assignment_id = a.id
   SET a.status = 'APPROVED', a.final_score = s.score
 WHERE s.status = 'APPROVED' AND s.submission_version = 2;

INSERT INTO task_submission_review(submission_id, scoring_scope_id, reviewer_user_id, status, decision, score, comment, submitted_at)
SELECT s.id, a.scoring_scope_id, @mentor, 'SUBMITTED', 'PASS', s.score,
       '评分意见：数据支撑充分，结论可落地', s.reviewed_at
  FROM task_submission s
  JOIN task_assignment a ON a.id = s.assignment_id
  JOIN challenge_task t ON t.id = a.task_id
  JOIN employee e ON e.id = a.employee_id
 WHERE t.title = '[DEMO] 服务案例复盘报告' AND e.employee_no = 'DEMO2026110020'
   AND s.submission_version = 2;

-- 郭婉：冬季作业风险自查已提交待评分（进行中）
INSERT INTO task_submission(assignment_id, submission_version, content, status, submitted_at)
SELECT a.id, 1, '演示数据：冬季作业风险自查表与整改计划', 'PENDING_REVIEW', '2026-12-14 18:40:00'
  FROM task_assignment a
  JOIN challenge_task t ON t.id = a.task_id
  JOIN employee e ON e.id = a.employee_id
 WHERE t.title = '[DEMO] 冬季作业风险自查' AND e.employee_no = 'DEMO2026110020';

UPDATE task_assignment a
  JOIN task_submission s ON s.assignment_id = a.id AND s.status = 'PENDING_REVIEW'
   SET a.status = 'PENDING_REVIEW'
 WHERE s.submission_version = 1;

-- -------------------------------------------------------------------------------------
-- 5. 考试成绩：1 份试卷（5 题 × 20 分）/ 3 次已发布考试，分数逐次上升
-- -------------------------------------------------------------------------------------
INSERT INTO exam_paper(name, description, assembly_mode, randomize_questions, randomize_options, created_by)
VALUES ('[DEMO] 岗位基础理论卷', '演示数据：5 道题，每题 20 分，满分 100 分', 'MANUAL', 0, 0, @admin);

SET @paper := (SELECT id FROM exam_paper WHERE name = '[DEMO] 岗位基础理论卷');

INSERT INTO exam_paper_question(paper_id, question_id, score, sort_order)
SELECT @paper, q.id, 20, q.rn
  FROM (SELECT id, ROW_NUMBER() OVER (ORDER BY id) rn FROM question_bank ORDER BY id LIMIT 5) q;

INSERT INTO exam_plan(paper_id, name, batch_id, starts_at, ends_at, duration_minutes, max_attempts, score_month, status, created_by) VALUES
 (@paper, '[DEMO] 2026年8月岗位基础考试', 1, '2026-08-20 09:00:00', '2026-08-20 10:00:00', 60, 2, '2026-08-01', 'PUBLISHED', @admin),
 (@paper, '[DEMO] 2026年10月技能提升考试', 1, '2026-10-15 14:00:00', '2026-10-15 15:00:00', 60, 2, '2026-10-01', 'PUBLISHED', @admin),
 (@paper, '[DEMO] 2026年12月综合能力考试', 1, '2026-12-05 09:00:00', '2026-12-05 10:00:00', 60, 2, '2026-12-01', 'PUBLISHED', @admin);

INSERT INTO exam_assignment(plan_id, employee_id, assigned_by, score_month)
SELECT p.id, e.id, @admin, p.score_month
  FROM exam_plan p
  JOIN employee e ON e.employee_no LIKE 'DEMO2026%'
 WHERE p.name LIKE '[DEMO]%';

INSERT INTO exam_attempt(plan_id, employee_id, attempt_no, status, started_at, deadline_at, submitted_at, objective_score, subjective_score, total_score, published)
SELECT p.id, e.id, 1, 'GRADED', p.starts_at, DATE_ADD(p.starts_at, INTERVAL p.duration_minutes MINUTE),
       DATE_ADD(p.starts_at, INTERVAL 50 MINUTE),
       LEAST(98.00, 58 + m.seq * 14 + MOD(e.id, 5) * 2),
       0,
       LEAST(98.00, 58 + m.seq * 14 + MOD(e.id, 5) * 2),
       1
  FROM exam_plan p
  JOIN (SELECT '[DEMO] 2026年8月岗位基础考试' AS n, 1 AS seq
        UNION ALL SELECT '[DEMO] 2026年10月技能提升考试', 2
        UNION ALL SELECT '[DEMO] 2026年12月综合能力考试', 3) m ON m.n = p.name
  JOIN employee e ON e.employee_no LIKE 'DEMO2026%'
 WHERE MOD(e.id + m.seq, 7) <> 0;   -- 少量缺考，形成真实完成率

-- -------------------------------------------------------------------------------------
-- 6. 综合评价：5 个月已发布月度评价 + 月度绩效等级（A/B/C）
-- -------------------------------------------------------------------------------------
INSERT INTO score_summary(employee_id, summary_type, period_key, version, source_type, status,
                          exam_score, task_score, mentor_score, station_score, training_score,
                          bonus, deduction, component_snapshot, final_score, generated_at, published_at)
SELECT e.id, 'MONTH', m.period, 1, 'ONLINE', 'PUBLISHED',
       ROUND(m.base + MOD(e.id, 5) * 0.8, 2),
       ROUND(m.base + MOD(e.id, 5) * 0.8 + 2.0, 2),
       ROUND(m.base + MOD(e.id, 5) * 0.8 + 1.0, 2),
       ROUND(m.base + MOD(e.id, 5) * 0.8 - 0.5, 2),
       ROUND(m.base + MOD(e.id, 5) * 0.8 - 1.5, 2),
       1.50, 0.50,
       '{"components":[{"code":"EXAM","label":"考试","enabled":true,"weight":30},{"code":"TASK","label":"任务","enabled":true,"weight":30},{"code":"MENTOR","label":"导师","enabled":true,"weight":20},{"code":"STATION","label":"服务站","enabled":true,"weight":10},{"code":"TRAINING","label":"培训","enabled":true,"weight":10},{"code":"DEFENSE","label":"答辩","enabled":false,"weight":0}]}',
       ROUND(m.base + MOD(e.id, 5) * 0.8 + 1.6, 2),
       CONCAT(m.period, '-28 18:00:00'), CONCAT(m.period, '-30 10:00:00')
  FROM employee e
  JOIN (SELECT '2026-07' AS period, 0 AS seq, 72 + 0 AS base
        UNION ALL SELECT '2026-08', 1, 74
        UNION ALL SELECT '2026-09', 2, 76
        UNION ALL SELECT '2026-10', 3, 79
        UNION ALL SELECT '2026-11', 4, 82) m
 WHERE e.employee_no LIKE 'DEMO2026%';

INSERT INTO monthly_performance_group(talent_batch_id, period_month, version, status, ratio_a, ratio_b, ratio_c, generation, participant_count, created_by, published_at) VALUES
 (1, '2026-07-01', 1, 'PUBLISHED', 30, 50, 20, 1, 11, @admin, '2026-08-03 10:00:00'),
 (1, '2026-08-01', 1, 'PUBLISHED', 30, 50, 20, 1, 11, @admin, '2026-09-03 10:00:00'),
 (1, '2026-09-01', 1, 'PUBLISHED', 30, 50, 20, 1, 11, @admin, '2026-10-03 10:00:00'),
 (1, '2026-10-01', 1, 'PUBLISHED', 30, 50, 20, 1, 11, @admin, '2026-11-03 10:00:00'),
 (1, '2026-11-01', 1, 'PUBLISHED', 30, 50, 20, 1, 11, @admin, '2026-12-03 10:00:00');

INSERT INTO monthly_performance_member(group_id, employee_id, employee_no, employee_name, participating, summary_id, summary_version, final_score, rank_no, grade)
SELECT g.id, e.id, e.employee_no, e.name, 1, ss.id, ss.version, ss.final_score,
       ROW_NUMBER() OVER (PARTITION BY g.id ORDER BY ss.final_score DESC, e.id),
       CASE WHEN ss.final_score >= 86 THEN 'A' WHEN ss.final_score >= 80 THEN 'B' ELSE 'C' END
  FROM monthly_performance_group g
  JOIN employee e ON e.employee_no LIKE 'DEMO2026%'
  JOIN score_summary ss ON ss.employee_id = e.id AND ss.summary_type = 'MONTH' AND ss.status = 'PUBLISHED'
                        AND ss.period_key = DATE_FORMAT(g.period_month, '%Y-%m')
 WHERE g.talent_batch_id = 1 AND g.version = 1 AND g.created_by = @admin;

-- -------------------------------------------------------------------------------------
-- 7. 服务站与位置：调站经历（含审批意见）+ 位置报备
-- -------------------------------------------------------------------------------------
-- 全员：入职后由培训期站点（城轨）统一调整到当前站点（机动车）
INSERT INTO station_change_request(employee_id, current_station_id, requested_station_id, status, review_comment, reviewed_by, reviewed_at, created_at, updated_at)
SELECT e.id,
       (SELECT id FROM service_station WHERE name = '城轨'),
       (SELECT id FROM service_station WHERE name = '机动车'),
       'APPROVED', '入职培训期结束，按岗位需求调整至机动车服务站',
       @mentor, '2026-08-15 10:20:00', '2026-08-12 09:00:00', '2026-08-15 10:20:00'
  FROM employee e WHERE e.employee_no LIKE 'DEMO2026%';

-- 郭婉：更早一次由未分配状态进入城轨站
INSERT INTO station_change_request(employee_id, current_station_id, requested_station_id, status, review_comment, reviewed_by, reviewed_at, created_at, updated_at)
SELECT e.id, NULL, (SELECT id FROM service_station WHERE name = '城轨'),
       'APPROVED', '新员工入职，先分配至城轨服务站跟岗学习',
       @mentor, '2026-07-05 09:30:00', '2026-07-02 14:00:00', '2026-07-05 09:30:00'
  FROM employee e WHERE e.employee_no = 'DEMO2026110020';

-- 每人 3 条位置报备（郭婉 4 条）
INSERT INTO employee_location_report(employee_id, from_location, to_location, reason, occurred_at, expected_return_at, report_source, reported_by, created_at, movement_kind)
SELECT e.id, '机动车服务站', r.to_location, r.reason, r.occurred_at, r.expected_return_at, 'MANUAL', e.user_id, DATE_SUB(r.occurred_at, INTERVAL 2 HOUR), 'ACTUAL'
  FROM employee e
  JOIN (SELECT '市交委培训中心' AS to_location, '参加安全生产复训' AS reason, '2026-10-12 08:30:00' AS occurred_at, '2026-10-12 17:30:00' AS expected_return_at
        UNION ALL SELECT '城轨一号线车辆段', '现场联动排查设备隐患', '2026-11-05 13:20:00', '2026-11-05 18:00:00'
        UNION ALL SELECT '机动车检测线', '配合设备联调与验收', '2026-12-03 09:10:00', '2026-12-03 12:00:00') r
 WHERE e.employee_no LIKE 'DEMO2026%';

INSERT INTO employee_location_report(employee_id, from_location, to_location, reason, occurred_at, expected_return_at, report_source, reported_by, created_at, movement_kind)
SELECT e.id, '机动车服务站', '城轨一号线车辆段', '支援信号设备季度巡检', '2026-12-11 08:00:00', '2026-12-11 17:00:00', 'MANUAL', e.user_id, '2026-12-10 18:20:00', 'ACTUAL'
  FROM employee e WHERE e.employee_no = 'DEMO2026110020';

-- -------------------------------------------------------------------------------------
-- 9. 每日练习（每人近一个月 12 次，供「近十次每日练习」曲线）
-- -------------------------------------------------------------------------------------
DELETE s FROM exam_daily_session s JOIN exam_daily_plan p ON p.id = s.plan_id WHERE p.name LIKE '[DEMO]%';
DELETE pt FROM exam_daily_participant pt JOIN exam_daily_plan p ON p.id = pt.plan_id WHERE p.name LIKE '[DEMO]%';
DELETE FROM exam_daily_plan WHERE name LIKE '[DEMO]%';

INSERT INTO exam_daily_plan(name, description, daily_count, score_per_question, pass_score, start_date, end_date,
                            push_time, deadline_time, timezone, randomize_options, repeat_policy, include_weekends,
                            status, published_at, version, created_by, created_at)
VALUES ('[DEMO] 每日练习计划', '演示数据：最近一个月每日练习记录', 20, 5.00, 60.00,
        '2026-11-01', '2027-06-30', '07:00:00', '23:00:00', 'Asia/Shanghai', 1, 'ALLOW_REPEAT', 1,
        'PUBLISHED', '2026-11-01 08:00:00', 0, @admin, '2026-11-01 08:00:00');
SET @practice_plan := LAST_INSERT_ID();

INSERT INTO exam_daily_participant(plan_id, employee_id, active, joined_at)
SELECT @practice_plan, e.id, 1, '2026-11-01 08:00:00'
  FROM employee e WHERE e.employee_no LIKE 'DEMO2026%';

-- 每人 12 次（参考日往前 1~12 天），正确题数 12~19 起伏 => 60~95 分，作答耗时 10~27 分钟
INSERT INTO exam_daily_session(plan_id, employee_id, practice_date, status, question_count, correct_count,
                               total_score, started_at, deadline_at, submitted_at, version, created_at)
SELECT @practice_plan, e.id,
       DATE_SUB(DATE(@ref), INTERVAL n.i DAY),
       'SUBMITTED', 20,
       12 + MOD(e.id * 2 + n.i * 5, 8),
       (12 + MOD(e.id * 2 + n.i * 5, 8)) * 5.00,
       TIMESTAMP(DATE_SUB(DATE(@ref), INTERVAL n.i DAY), '08:30:00'),
       TIMESTAMP(DATE_SUB(DATE(@ref), INTERVAL n.i DAY), '23:00:00'),
       TIMESTAMP(DATE_SUB(DATE(@ref), INTERVAL n.i DAY),
                 ADDTIME('08:30:00', SEC_TO_TIME((10 + MOD(e.id * 3 + n.i * 7, 18)) * 60))),
       0,
       TIMESTAMP(DATE_SUB(DATE(@ref), INTERVAL n.i DAY), '07:00:00')
  FROM employee e
  JOIN (SELECT 1 i UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6
        UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9 UNION ALL SELECT 10 UNION ALL SELECT 11 UNION ALL SELECT 12) n
 WHERE e.employee_no LIKE 'DEMO2026%';

-- -------------------------------------------------------------------------------------
-- 10. 执行结果自检
-- -------------------------------------------------------------------------------------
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
UNION ALL SELECT 'task_review', COUNT(*) FROM task_submission_review r JOIN task_submission s ON s.id=r.submission_id JOIN task_assignment a ON a.id=s.assignment_id JOIN employee e ON e.id=a.employee_id WHERE e.employee_no LIKE 'DEMO2026%'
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
UNION ALL SELECT 'guowan_practice_12', COUNT(*) FROM exam_daily_session s JOIN exam_daily_plan dp ON dp.id=s.plan_id JOIN employee e ON e.id=s.employee_id WHERE dp.name LIKE '[DEMO]%' AND e.employee_no='DEMO2026110020';
