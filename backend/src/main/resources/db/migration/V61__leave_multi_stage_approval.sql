CREATE TABLE leave_approval_stage (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  request_id BIGINT NOT NULL,
  version_no INT NOT NULL,
  stage_no INT NOT NULL,
  stage_type VARCHAR(32) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'WAITING',
  approver_user_id BIGINT NULL,
  decided_by_user_id BIGINT NULL,
  decided_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_las_request FOREIGN KEY(request_id) REFERENCES leave_request(id),
  CONSTRAINT fk_las_approver FOREIGN KEY(approver_user_id) REFERENCES sys_user(id),
  CONSTRAINT fk_las_decider FOREIGN KEY(decided_by_user_id) REFERENCES sys_user(id),
  UNIQUE KEY uk_las_stage(request_id,version_no,stage_no),
  INDEX idx_las_pending(status,approver_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
