-- 季度 ABC 绩效划分：与月度同规则但独立建组、独立发布，不读写 monthly_performance_*。
CREATE TABLE quarterly_performance_group (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  talent_batch_id BIGINT NOT NULL,
  quarter_key VARCHAR(10) NOT NULL,
  version INT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  ratio_a DECIMAL(5,2) NOT NULL,
  ratio_b DECIMAL(5,2) NOT NULL,
  ratio_c DECIMAL(5,2) NOT NULL,
  generation INT NOT NULL DEFAULT 1,
  participant_count INT NOT NULL DEFAULT 0,
  distribution_snapshot JSON,
  reopen_reason VARCHAR(1000),
  created_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  published_at DATETIME,
  current_slot TINYINT GENERATED ALWAYS AS (CASE WHEN status='PUBLISHED' THEN 1 ELSE NULL END) STORED,
  draft_slot TINYINT GENERATED ALWAYS AS (CASE WHEN status='DRAFT' THEN 1 ELSE NULL END) STORED,
  UNIQUE KEY uk_quarter_performance_version(talent_batch_id,quarter_key,version),
  UNIQUE KEY uk_quarter_performance_current(talent_batch_id,quarter_key,current_slot),
  UNIQUE KEY uk_quarter_performance_draft(talent_batch_id,quarter_key,draft_slot),
  FOREIGN KEY(talent_batch_id) REFERENCES talent_batch(id),
  FOREIGN KEY(created_by) REFERENCES sys_user(id)
);

CREATE TABLE quarterly_performance_member (
  group_id BIGINT NOT NULL,
  employee_id BIGINT NOT NULL,
  employee_no VARCHAR(64) NOT NULL,
  employee_name VARCHAR(128) NOT NULL,
  participating BOOLEAN NOT NULL DEFAULT TRUE,
  exclusion_reason VARCHAR(1000),
  summary_id BIGINT,
  summary_version INT,
  final_score DECIMAL(7,2),
  rank_no INT,
  grade CHAR(1),
  PRIMARY KEY(group_id,employee_id),
  KEY idx_quarter_performance_employee(employee_id,summary_id),
  FOREIGN KEY(group_id) REFERENCES quarterly_performance_group(id),
  FOREIGN KEY(employee_id) REFERENCES employee(id) ON DELETE CASCADE,
  FOREIGN KEY(summary_id) REFERENCES score_summary(id) ON DELETE SET NULL
);
