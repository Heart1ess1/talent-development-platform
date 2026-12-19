-- 撤销站长/区域经理身份或收窄服务站范围后，历史评分任务里仍保留旧评分人，
-- 导致新负责人全部提交后整体仍等待旧账号。这里一次性停用“已不在范围内且尚未提交”的分配：
-- 已提交的评分保留，避免回头改写历史平均分；被清空评分人的任务会落到例外清单的 UNASSIGNED。
UPDATE evaluation_rating_reviewer r
JOIN evaluation_rating_task t ON t.id = r.task_id
SET r.status = 'REMOVED', r.removed_at = NOW()
WHERE r.status = 'ACTIVE' AND t.status = 'ACTIVE'
  AND t.component_type = 'STATION' AND t.scope_id > 0
  AND NOT EXISTS (SELECT 1 FROM station_manager_scope s WHERE s.station_id = t.scope_id AND s.user_id = r.reviewer_user_id)
  AND NOT EXISTS (SELECT 1 FROM monthly_evaluation m WHERE m.employee_id = t.employee_id AND m.period_month = t.period_month
    AND m.evaluator_type = 'STATION' AND m.scope_id = t.scope_id AND m.evaluator_user_id = r.reviewer_user_id);

UPDATE evaluation_quarter_rating_reviewer r
JOIN evaluation_quarter_rating_task t ON t.id = r.task_id
SET r.status = 'REMOVED', r.removed_at = NOW()
WHERE r.status = 'ACTIVE' AND t.status = 'ACTIVE'
  AND t.component_type = 'STATION' AND t.scope_id > 0
  AND NOT EXISTS (SELECT 1 FROM station_manager_scope s WHERE s.station_id = t.scope_id AND s.user_id = r.reviewer_user_id)
  AND NOT EXISTS (SELECT 1 FROM quarter_evaluation q WHERE q.employee_id = t.employee_id AND q.period_key = t.period_key
    AND q.evaluator_type = 'STATION' AND q.scope_id = t.scope_id AND q.evaluator_user_id = r.reviewer_user_id);

UPDATE evaluation_rating_reviewer r
JOIN evaluation_rating_task t ON t.id = r.task_id
SET r.status = 'REMOVED', r.removed_at = NOW()
WHERE r.status = 'ACTIVE' AND t.status = 'ACTIVE'
  AND t.component_type = 'AREA_MANAGER'
  AND NOT EXISTS (SELECT 1 FROM area_manager_scope s WHERE s.user_id = r.reviewer_user_id)
  AND NOT EXISTS (SELECT 1 FROM monthly_evaluation m WHERE m.employee_id = t.employee_id AND m.period_month = t.period_month
    AND m.evaluator_type = 'AREA_MANAGER' AND m.evaluator_user_id = r.reviewer_user_id);

UPDATE evaluation_quarter_rating_reviewer r
JOIN evaluation_quarter_rating_task t ON t.id = r.task_id
SET r.status = 'REMOVED', r.removed_at = NOW()
WHERE r.status = 'ACTIVE' AND t.status = 'ACTIVE'
  AND t.component_type = 'AREA_MANAGER'
  AND NOT EXISTS (SELECT 1 FROM area_manager_scope s WHERE s.user_id = r.reviewer_user_id)
  AND NOT EXISTS (SELECT 1 FROM quarter_evaluation q WHERE q.employee_id = t.employee_id AND q.period_key = t.period_key
    AND q.evaluator_type = 'AREA_MANAGER' AND q.evaluator_user_id = r.reviewer_user_id);
