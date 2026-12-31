-- V79: 定性评价（第九维）运行侧地基：方案快照列、方案子表、汇总列与打分明细。
-- 方案是模板的不可变快照，模板可随时改，已发布方案不跟着变；月度与季度共用同一套算分维度，靠 period_type 区分。
-- 兼容口径：历史方案新列一律取默认值（FALSE/0/100/1.00/NULL），重算草稿的 final_score 与改造前逐字一致。

ALTER TABLE score_scheme
  ADD COLUMN qualitative_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '定性评价开关（第九维）' AFTER class_teacher_max_score,
  ADD COLUMN qualitative_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '定性评价综合权重%' AFTER qualitative_enabled,
  ADD COLUMN qualitative_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '定性评价满分' AFTER qualitative_weight,
  ADD COLUMN qualitative_adjust_k DECIMAL(3,2) NOT NULL DEFAULT 1.00 COMMENT '板块平衡调整系数k，0~1' AFTER qualitative_max_score,
  ADD COLUMN qualitative_due_day INT NULL COMMENT '截止日1~28：月度=当月第N日，季度=季末月第N日' AFTER qualitative_adjust_k;

CREATE TABLE score_scheme_qualitative_dimension (
  scheme_id BIGINT NOT NULL,
  dimension_code VARCHAR(32) NOT NULL COMMENT 'PROFESSIONAL/SITE_SERVICE/INNOVATION/HSE',
  label VARCHAR(64) NOT NULL,
  weight DECIMAL(5,2) NOT NULL COMMENT '子权重%，四项合计=100',
  sort_order INT NOT NULL DEFAULT 0,
  PRIMARY KEY(scheme_id, dimension_code),
  CONSTRAINT fk_sqd_scheme FOREIGN KEY(scheme_id) REFERENCES score_scheme(id) ON DELETE CASCADE
);

CREATE TABLE score_scheme_qualitative_role (
  scheme_id BIGINT NOT NULL,
  role_code VARCHAR(32) NOT NULL,
  tag_enabled BOOLEAN NOT NULL DEFAULT FALSE,
  sort_order INT NOT NULL DEFAULT 0,
  PRIMARY KEY(scheme_id, role_code),
  CONSTRAINT fk_sqr_scheme FOREIGN KEY(scheme_id) REFERENCES score_scheme(id) ON DELETE CASCADE
);

-- 月度与季度共用 score_summary（靠 summary_type 区分），一列覆盖两条链路；历史汇总保持 NULL。
ALTER TABLE score_summary
  ADD COLUMN qualitative_score DECIMAL(5,2) NULL COMMENT '定性评价维度得分（板块平衡后）' AFTER class_teacher_score;

-- 打分明细：task_type 区分 task_id 指向月度任务表还是季度任务表（两张表自增 id 会撞号，不能只存 task_id）。
-- 因此不做物理外键，由应用层保证一致性。
CREATE TABLE qualitative_review (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_type VARCHAR(8) NOT NULL COMMENT 'MONTH/QUARTER：区分 task_id 指向哪张任务表',
  task_id BIGINT NOT NULL,
  reviewer_user_id BIGINT NOT NULL,
  total_score DECIMAL(5,2) NOT NULL COMMENT '四维加权总分 0~100，提交时固化',
  revision INT NOT NULL DEFAULT 1,
  comment VARCHAR(1000) NULL COMMENT '评语，非必填',
  submitted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_qr(task_type, task_id, reviewer_user_id),
  KEY idx_qr_reviewer(reviewer_user_id, submitted_at),
  CONSTRAINT fk_qr_user FOREIGN KEY(reviewer_user_id) REFERENCES sys_user(id)
);

CREATE TABLE qualitative_review_score (
  review_id BIGINT NOT NULL,
  dimension_code VARCHAR(32) NOT NULL,
  score DECIMAL(5,2) NOT NULL COMMENT '0~100',
  weight DECIMAL(5,2) NOT NULL COMMENT '提交时子权重快照',
  weighted DECIMAL(7,4) NOT NULL COMMENT 'score*weight/100',
  PRIMARY KEY(review_id, dimension_code),
  CONSTRAINT fk_qrs_review FOREIGN KEY(review_id) REFERENCES qualitative_review(id) ON DELETE CASCADE
);

CREATE TABLE qualitative_review_tag (
  review_id BIGINT NOT NULL,
  tag_item_id BIGINT NOT NULL COMMENT 'dictionary_item.id',
  tag_kind VARCHAR(16) NOT NULL COMMENT 'POSITIVE/NEGATIVE，写入时快照',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(review_id, tag_item_id),
  KEY idx_qrt_item(tag_item_id),
  CONSTRAINT fk_qrt_review FOREIGN KEY(review_id) REFERENCES qualitative_review(id) ON DELETE CASCADE,
  CONSTRAINT fk_qrt_item FOREIGN KEY(tag_item_id) REFERENCES dictionary_item(id)
);
