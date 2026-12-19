-- V73: 对齐 V70 遗留的过时注释（V70 已执行，按规则不修改历史迁移文件）。
-- 口径：评价只使用八维；dimension_version=1 仅代表旧六维历史数据，不再用于新评分、方案匹配、
-- 加减分任务发布与重开重算；班主任评价已按培训管理员带班班级接入并参与计分。
ALTER TABLE evaluation_template
  MODIFY COLUMN dimension_version INT NOT NULL DEFAULT 1 COMMENT '维度版本：1=旧六维历史数据（只读），2=八维；仅2可用于评分与发布',
  MODIFY COLUMN class_teacher_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '班主任评价开关（按培训管理员带班班级指派）',
  MODIFY COLUMN class_teacher_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '班主任评价权重（八维计分）',
  MODIFY COLUMN class_teacher_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '班主任评价满分';

ALTER TABLE score_scheme
  MODIFY COLUMN dimension_version INT NOT NULL DEFAULT 1 COMMENT '维度版本：1=旧六维历史数据（只读），2=八维；仅2可用于评分与发布',
  MODIFY COLUMN class_teacher_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '班主任评价开关（按培训管理员带班班级指派）',
  MODIFY COLUMN class_teacher_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '班主任评价权重（八维计分）',
  MODIFY COLUMN class_teacher_max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '班主任评价满分';
