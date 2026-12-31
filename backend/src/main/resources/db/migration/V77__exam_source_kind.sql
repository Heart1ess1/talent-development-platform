-- 考试明细权重按来源归档：exam_plan（在线考试计划）与 legacy_exam（历史导入考试）的 id 会撞号，
-- 例如两边都存在 id=16，必须用 source_kind 区分，否则同一模板里的两场考试会互相覆盖权重。
-- 既有数据一律是 exam_plan 的 id，默认 PLAN；任务明细统一标记 TASK，保持读取口径与写入一致。
ALTER TABLE evaluation_template_source_weight
  ADD COLUMN source_kind VARCHAR(16) NOT NULL DEFAULT 'PLAN' AFTER component_type;

ALTER TABLE evaluation_template_source_weight
  DROP PRIMARY KEY,
  ADD PRIMARY KEY(template_id,component_type,source_kind,source_id);

ALTER TABLE score_scheme_source_weight
  ADD COLUMN source_kind VARCHAR(16) NOT NULL DEFAULT 'PLAN' AFTER component_type;

ALTER TABLE score_scheme_source_weight
  DROP PRIMARY KEY,
  ADD PRIMARY KEY(scheme_id,component_type,source_kind,source_id);

UPDATE evaluation_template_source_weight SET source_kind='TASK' WHERE component_type='TASK';

UPDATE score_scheme_source_weight SET source_kind='TASK' WHERE component_type='TASK';
