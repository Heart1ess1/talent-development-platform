-- 加分 / 减分任务化：类别、任务、参与人、申报、评定与撤销。
CREATE TABLE evaluation_adjustment_category (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  adjust_type VARCHAR(10) NOT NULL,
  name VARCHAR(64) NOT NULL,
  description VARCHAR(500),
  suggested_points DECIMAL(5,2),
  max_points DECIMAL(5,2),
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  sort_order INT NOT NULL DEFAULT 0,
  created_by BIGINT NOT NULL,
  updated_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_adjustment_category(adjust_type,name),
  CONSTRAINT fk_adjustment_category_creator FOREIGN KEY(created_by) REFERENCES sys_user(id),
  CONSTRAINT fk_adjustment_category_updater FOREIGN KEY(updated_by) REFERENCES sys_user(id)
);

CREATE TABLE adjustment_task (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  title VARCHAR(128) NOT NULL,
  adjust_type VARCHAR(10) NOT NULL,
  period_type VARCHAR(10) NOT NULL,
  period_key VARCHAR(10) NOT NULL,
  talent_batch_id BIGINT NOT NULL,
  scope_snapshot JSON NULL,
  deadline DATETIME NULL,
  max_claims_per_employee INT NOT NULL DEFAULT 3,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  note VARCHAR(1000),
  version INT NOT NULL DEFAULT 0,
  created_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_adjustment_task_period(period_type,period_key,status),
  CONSTRAINT fk_adjustment_task_batch FOREIGN KEY(talent_batch_id) REFERENCES talent_batch(id),
  CONSTRAINT fk_adjustment_task_creator FOREIGN KEY(created_by) REFERENCES sys_user(id)
);

CREATE TABLE adjustment_task_category (
  task_id BIGINT NOT NULL,
  category_id BIGINT NOT NULL,
  PRIMARY KEY(task_id,category_id),
  CONSTRAINT fk_adjustment_task_category_task FOREIGN KEY(task_id) REFERENCES adjustment_task(id),
  CONSTRAINT fk_adjustment_task_category_category FOREIGN KEY(category_id) REFERENCES evaluation_adjustment_category(id)
);

CREATE TABLE adjustment_task_participant (
  task_id BIGINT NOT NULL,
  employee_id BIGINT NOT NULL,
  employee_no_snapshot VARCHAR(64) NOT NULL,
  employee_name_snapshot VARCHAR(128) NOT NULL,
  batch_name_snapshot VARCHAR(128),
  business_unit_name_snapshot VARCHAR(128),
  class_name_snapshot VARCHAR(128),
  PRIMARY KEY(task_id,employee_id),
  CONSTRAINT fk_adjustment_participant_task FOREIGN KEY(task_id) REFERENCES adjustment_task(id),
  CONSTRAINT fk_adjustment_participant_employee FOREIGN KEY(employee_id) REFERENCES employee(id)
);

CREATE TABLE adjustment_claim (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  employee_id BIGINT NOT NULL,
  category_id BIGINT NOT NULL,
  content VARCHAR(2000) NOT NULL,
  evidence_file_id BIGINT NULL,
  source VARCHAR(10) NOT NULL DEFAULT 'EMPLOYEE',
  status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED',
  awarded_points DECIMAL(5,2) NULL,
  reviewer_user_id BIGINT NULL,
  reviewed_at DATETIME NULL,
  review_comment VARCHAR(1000) NULL,
  score_adjustment_id BIGINT NULL,
  submitted_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_adjustment_claim(task_id,employee_id,category_id),
  KEY idx_adjustment_claim_status(status,created_at),
  CONSTRAINT fk_adjustment_claim_task FOREIGN KEY(task_id) REFERENCES adjustment_task(id),
  CONSTRAINT fk_adjustment_claim_employee FOREIGN KEY(employee_id) REFERENCES employee(id),
  CONSTRAINT fk_adjustment_claim_category FOREIGN KEY(category_id) REFERENCES evaluation_adjustment_category(id),
  CONSTRAINT fk_adjustment_claim_file FOREIGN KEY(evidence_file_id) REFERENCES stored_file(id),
  CONSTRAINT fk_adjustment_claim_submitter FOREIGN KEY(submitted_by) REFERENCES sys_user(id)
);

ALTER TABLE score_adjustment
  ADD COLUMN category_id BIGINT NULL,
  ADD COLUMN task_id BIGINT NULL,
  ADD COLUMN claim_id BIGINT NULL,
  ADD UNIQUE KEY uk_score_adjustment_claim(claim_id),
  ADD KEY idx_score_adjustment_task(task_id),
  ADD CONSTRAINT fk_score_adjustment_category FOREIGN KEY(category_id) REFERENCES evaluation_adjustment_category(id),
  ADD CONSTRAINT fk_score_adjustment_task FOREIGN KEY(task_id) REFERENCES adjustment_task(id),
  ADD CONSTRAINT fk_score_adjustment_claim FOREIGN KEY(claim_id) REFERENCES adjustment_claim(id);
