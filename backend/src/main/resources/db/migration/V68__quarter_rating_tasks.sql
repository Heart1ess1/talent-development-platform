-- 季度评价也需要可追踪的评分任务与评分人：按导师/技能导师、站点负责人、培训管理员自动指派，
-- 只有自动匹配不到或匹配失效的任务才进入“调整评分人”例外清单。
CREATE TABLE evaluation_quarter_rating_task (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  employee_id BIGINT NOT NULL,
  period_key VARCHAR(7) NOT NULL,
  component_type VARCHAR(20) NOT NULL,
  scope_id BIGINT NOT NULL DEFAULT 0,
  due_at DATETIME,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_by BIGINT NOT NULL,
  updated_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_quarter_rating_task(employee_id, period_key, component_type, scope_id),
  KEY idx_quarter_rating_task_period(period_key, component_type, status),
  CONSTRAINT fk_eqrt_employee FOREIGN KEY(employee_id) REFERENCES employee(id),
  CONSTRAINT fk_eqrt_created_by FOREIGN KEY(created_by) REFERENCES sys_user(id),
  CONSTRAINT fk_eqrt_updated_by FOREIGN KEY(updated_by) REFERENCES sys_user(id)
);

CREATE TABLE evaluation_quarter_rating_reviewer (
  task_id BIGINT NOT NULL,
  reviewer_user_id BIGINT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  assigned_by BIGINT NOT NULL,
  assigned_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  removed_at DATETIME,
  PRIMARY KEY(task_id, reviewer_user_id),
  KEY idx_quarter_rating_reviewer_user(reviewer_user_id, status),
  CONSTRAINT fk_eqrr_task FOREIGN KEY(task_id) REFERENCES evaluation_quarter_rating_task(id) ON DELETE CASCADE,
  CONSTRAINT fk_eqrr_reviewer FOREIGN KEY(reviewer_user_id) REFERENCES sys_user(id),
  CONSTRAINT fk_eqrr_assigned_by FOREIGN KEY(assigned_by) REFERENCES sys_user(id)
);
