-- V70: 评价维度由旧六维扩展为八维（考试成绩、任务成果、站长评价、技能导师评价、技管老师评价、区域经理评价、班主任评价、答辩成绩）。
-- 兼容口径：dimension_version=1 的旧模板/旧方案继续按六维列语义算分，历史 score_summary 快照不改写；
-- 只有 dimension_version=2 的新模板/新方案才读取本迁移新增的八维列。
-- 班主任评价（CLASS_TEACHER）：本版只提供维度开关、权重与满分配置位；班级-班主任关系与 CLASS_TEACHER 角色待业务确认后另行接入，
-- 当前不生成评分任务、不计分、不计缺失（详见 docs/api-contract.md 与 docs/permissions-matrix.md 的预留说明）。

ALTER TABLE evaluation_template
  ADD COLUMN dimension_version INT NOT NULL DEFAULT 1 COMMENT '维度版本：1=旧六维，2=新八维' AFTER period_type,
  ADD COLUMN skill_mentor_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '技能导师评价开关' AFTER training_max_score,
  ADD COLUMN skill_mentor_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '技能导师评价权重' AFTER skill_mentor_enabled,
  ADD COLUMN skill_mentor_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '技能导师评价满分' AFTER skill_mentor_weight,
  ADD COLUMN tech_manager_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '技管老师评价开关' AFTER skill_mentor_max_score,
  ADD COLUMN tech_manager_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '技管老师评价权重' AFTER tech_manager_enabled,
  ADD COLUMN tech_manager_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '技管老师评价满分' AFTER tech_manager_weight,
  ADD COLUMN area_manager_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '区域经理评价开关' AFTER tech_manager_max_score,
  ADD COLUMN area_manager_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '区域经理评价权重' AFTER area_manager_enabled,
  ADD COLUMN area_manager_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '区域经理评价满分' AFTER area_manager_weight,
  ADD COLUMN class_teacher_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '班主任评价开关（指派规则待定，暂不计分）' AFTER area_manager_max_score,
  ADD COLUMN class_teacher_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '班主任评价预留权重（暂不计分）' AFTER class_teacher_enabled,
  ADD COLUMN class_teacher_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '班主任评价满分（预留）' AFTER class_teacher_weight;

ALTER TABLE score_scheme
  ADD COLUMN dimension_version INT NOT NULL DEFAULT 1 COMMENT '维度版本：1=旧六维，2=新八维' AFTER period_type,
  ADD COLUMN skill_mentor_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '技能导师评价开关' AFTER training_max_score,
  ADD COLUMN skill_mentor_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '技能导师评价权重' AFTER skill_mentor_enabled,
  ADD COLUMN skill_mentor_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '技能导师评价满分' AFTER skill_mentor_weight,
  ADD COLUMN tech_manager_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '技管老师评价开关' AFTER skill_mentor_max_score,
  ADD COLUMN tech_manager_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '技管老师评价权重' AFTER tech_manager_enabled,
  ADD COLUMN tech_manager_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '技管老师评价满分' AFTER tech_manager_weight,
  ADD COLUMN area_manager_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '区域经理评价开关' AFTER tech_manager_max_score,
  ADD COLUMN area_manager_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '区域经理评价权重' AFTER area_manager_enabled,
  ADD COLUMN area_manager_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '区域经理评价满分' AFTER area_manager_weight,
  ADD COLUMN class_teacher_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '班主任评价开关（指派规则待定，暂不计分）' AFTER area_manager_max_score,
  ADD COLUMN class_teacher_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '班主任评价预留权重（暂不计分）' AFTER class_teacher_enabled,
  ADD COLUMN class_teacher_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '班主任评价满分（预留）' AFTER class_teacher_weight;

-- 八维新增人工项的分值落库列；旧列（mentor/training）保持原语义，历史快照仍以 JSON 为准。
ALTER TABLE score_summary
  ADD COLUMN skill_mentor_score DECIMAL(5,2) NULL AFTER training_score,
  ADD COLUMN tech_manager_score DECIMAL(5,2) NULL AFTER skill_mentor_score,
  ADD COLUMN area_manager_score DECIMAL(5,2) NULL AFTER tech_manager_score,
  ADD COLUMN class_teacher_score DECIMAL(5,2) NULL AFTER area_manager_score;

CREATE INDEX idx_evaluation_template_dimension ON evaluation_template(dimension_version,period_type,status);
CREATE INDEX idx_score_scheme_dimension ON score_scheme(dimension_version,batch_id,period_type,status);
