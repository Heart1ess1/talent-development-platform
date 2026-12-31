-- V78: 定性评价（第九维）模板侧地基。
-- 定性评价与考试成绩、任务成果、答辩成绩平级，参与综合权重与 ABC 分级；列名沿用 <code>_enabled/_weight/_max_score> 约定，
-- 因此算分侧（maxScore/finalScore/维度循环）无需为这一维写特例分支。
-- 兼容口径：历史模板一律 qualitative_enabled=FALSE、权重 0，计算路径完全跳过该维度，旧模板/旧方案分数逐字不变。

ALTER TABLE evaluation_template
  ADD COLUMN qualitative_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '定性评价开关（第九维，参与综合分权重）' AFTER class_teacher_max_score,
  ADD COLUMN qualitative_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '定性评价综合权重%；启用时与其它启用维度合计=100' AFTER qualitative_enabled,
  ADD COLUMN qualitative_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '定性评价满分（归一化基数）' AFTER qualitative_weight,
  ADD COLUMN qualitative_adjust_k DECIMAL(3,2) NOT NULL DEFAULT 1.00 COMMENT '板块平衡调整系数k，0~1；1=不修正' AFTER qualitative_max_score,
  ADD COLUMN qualitative_due_day INT NULL COMMENT '截止日1~28：月度=当月第N日，季度=季末月第N日' AFTER qualitative_adjust_k;

-- 定性评价内部的四维子权重（专业技术/现场服务/改善创新/健康与安全管理），合计必须为 100，由保存接口校验。
CREATE TABLE evaluation_template_qualitative_dimension (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  template_id BIGINT NOT NULL,
  dimension_code VARCHAR(32) NOT NULL COMMENT 'PROFESSIONAL/SITE_SERVICE/INNOVATION/HSE',
  label VARCHAR(64) NOT NULL COMMENT '专业技术/现场服务/改善创新/健康与安全管理',
  weight DECIMAL(5,2) NOT NULL COMMENT '子权重%，四项合计=100',
  sort_order INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_etqd(template_id, dimension_code),
  CONSTRAINT fk_etqd_template FOREIGN KEY(template_id) REFERENCES evaluation_template(id) ON DELETE CASCADE
);

-- 定性评价的推送角色与角色能力：tag_enabled=true 表示该角色既能打四维分也能打标签。
CREATE TABLE evaluation_template_qualitative_role (
  template_id BIGINT NOT NULL,
  role_code VARCHAR(32) NOT NULL COMMENT 'STATION_MANAGER/AREA_MANAGER/SKILL_MENTOR/TECH_MANAGER/TRAINING_ADMIN',
  tag_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'true=四维打分+标签；false=仅四维打分',
  sort_order INT NOT NULL DEFAULT 0,
  PRIMARY KEY(template_id, role_code),
  CONSTRAINT fk_etqr_template FOREIGN KEY(template_id) REFERENCES evaluation_template(id) ON DELETE CASCADE
);
