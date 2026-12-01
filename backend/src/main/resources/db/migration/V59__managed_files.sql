-- 独立文件管理模块：文件、可见范围、下载申请、一次性令牌、下载流水
CREATE TABLE managed_file (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  original_name VARCHAR(255) NOT NULL,
  content_type VARCHAR(128),
  size BIGINT NOT NULL,
  storage_key VARCHAR(512) NULL,
  category VARCHAR(64),
  description VARCHAR(1000),
  requires_approval BOOLEAN NOT NULL DEFAULT TRUE,
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
  uploaded_by BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_managed_file_storage(storage_key),
  KEY idx_managed_file_status(status, created_at),
  KEY idx_managed_file_uploader(uploaded_by, created_at),
  CONSTRAINT fk_managed_file_uploader FOREIGN KEY(uploaded_by) REFERENCES sys_user(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE managed_file_scope (
  file_id BIGINT NOT NULL,
  scope_type VARCHAR(20) NOT NULL,
  scope_value VARCHAR(64) NOT NULL,
  PRIMARY KEY(file_id, scope_type, scope_value),
  KEY idx_managed_file_scope_lookup(scope_type, scope_value),
  CONSTRAINT fk_managed_file_scope_file FOREIGN KEY(file_id) REFERENCES managed_file(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE file_download_request (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  file_id BIGINT NOT NULL,
  requester_user_id BIGINT NOT NULL,
  employee_id BIGINT NULL,
  reason VARCHAR(500),
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  auto_approved BOOLEAN NOT NULL DEFAULT FALSE,
  reviewer_user_id BIGINT NULL,
  reviewed_at DATETIME NULL,
  review_comment VARCHAR(500),
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_file_download_request_status(status, created_at),
  KEY idx_file_download_request_requester(requester_user_id, created_at),
  KEY idx_file_download_request_file(file_id, created_at),
  CONSTRAINT fk_file_download_request_file FOREIGN KEY(file_id) REFERENCES managed_file(id),
  CONSTRAINT fk_file_download_request_requester FOREIGN KEY(requester_user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT fk_file_download_request_reviewer FOREIGN KEY(reviewer_user_id) REFERENCES sys_user(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE file_download_token (
  id CHAR(36) PRIMARY KEY,
  request_id BIGINT NOT NULL,
  file_id BIGINT NOT NULL,
  token_hash CHAR(64) NOT NULL,
  expires_at DATETIME NOT NULL,
  used_at DATETIME NULL,
  revoked_at DATETIME NULL,
  created_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_file_download_token_hash(token_hash),
  KEY idx_file_download_token_request(request_id, used_at),
  KEY idx_file_download_token_expiry(expires_at, used_at),
  CONSTRAINT fk_file_download_token_request FOREIGN KEY(request_id) REFERENCES file_download_request(id) ON DELETE CASCADE,
  CONSTRAINT fk_file_download_token_file FOREIGN KEY(file_id) REFERENCES managed_file(id),
  CONSTRAINT fk_file_download_token_creator FOREIGN KEY(created_by) REFERENCES sys_user(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE file_download_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  token_id CHAR(36),
  file_id BIGINT NOT NULL,
  request_id BIGINT,
  downloader_user_id BIGINT,
  downloaded_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  client_ip VARCHAR(64),
  user_agent VARCHAR(255),
  transfer VARCHAR(16),
  KEY idx_file_download_log_file(file_id, downloaded_at),
  KEY idx_file_download_log_user(downloader_user_id, downloaded_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
