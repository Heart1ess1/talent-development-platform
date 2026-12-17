-- 月度模板与季度模板分层并存：季度模板独立覆盖一个季度，不再合成三个月度结果。
ALTER TABLE evaluation_template
  ADD COLUMN period_type VARCHAR(10) NOT NULL DEFAULT 'MONTH' AFTER description,
  ADD COLUMN quarter_bonus_cap DECIMAL(5,2) NOT NULL DEFAULT 10 AFTER bonus_cap,
  ADD COLUMN quarter_deduction_cap DECIMAL(5,2) NOT NULL DEFAULT 10 AFTER quarter_bonus_cap;

ALTER TABLE score_scheme
  ADD COLUMN period_type VARCHAR(10) NOT NULL DEFAULT 'MONTH' AFTER template_id,
  ADD COLUMN effective_quarter VARCHAR(7) NULL AFTER effective_month,
  ADD COLUMN quarter_bonus_cap DECIMAL(5,2) NOT NULL DEFAULT 10 AFTER bonus_cap,
  ADD COLUMN quarter_deduction_cap DECIMAL(5,2) NOT NULL DEFAULT 10 AFTER quarter_deduction_cap;

CREATE INDEX idx_evaluation_template_period ON evaluation_template(period_type,status,updated_at);
CREATE INDEX idx_score_scheme_period ON score_scheme(batch_id,period_type,status,effective_month);

-- 季度评分项由评价人逐项打分，沿用月度打分字段，但按季度独立存储。
CREATE TABLE quarter_evaluation (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  employee_id BIGINT NOT NULL,
  period_key VARCHAR(7) NOT NULL,
  evaluator_type VARCHAR(20) NOT NULL,
  evaluator_user_id BIGINT NOT NULL,
  scope_id BIGINT NOT NULL DEFAULT 0,
  score DECIMAL(7,2) NOT NULL,
  comment VARCHAR(1000) NOT NULL,
  submitted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_quarter_evaluation(employee_id,period_key,evaluator_type,evaluator_user_id,scope_id),
  KEY idx_quarter_evaluation_period(period_key,evaluator_type),
  CONSTRAINT fk_quarter_evaluation_employee FOREIGN KEY(employee_id) REFERENCES employee(id),
  CONSTRAINT fk_quarter_evaluation_user FOREIGN KEY(evaluator_user_id) REFERENCES sys_user(id)
);

-- 加减分流水区分周期：月度求和必须加 period_type='MONTH'，否则季末月的季度流水会被重复计入月度分。
ALTER TABLE score_adjustment
  ADD COLUMN period_type VARCHAR(10) NOT NULL DEFAULT 'MONTH' AFTER period_month,
  ADD COLUMN period_key VARCHAR(10) NOT NULL DEFAULT '' AFTER period_type,
  ADD COLUMN source VARCHAR(10) NOT NULL DEFAULT 'MANUAL' AFTER reason;

UPDATE score_adjustment SET period_key=date_format(period_month,'%Y-%m') WHERE period_key='';

CREATE INDEX idx_score_adjustment_period ON score_adjustment(employee_id,period_type,period_key);
