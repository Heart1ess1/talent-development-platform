-- 模板只是规则，不绑定板块；「应用模板」时可为方案指定所属板块（business_unit），
-- 用于城轨 / 机车这类同批次同招考性质、但考试场次分开录入的场景。
-- 老方案 business_unit_id 为空 = 不限板块，维持现状行为，不回填。
ALTER TABLE score_scheme
  ADD COLUMN business_unit_id BIGINT NULL AFTER batch_id,
  ADD CONSTRAINT fk_score_scheme_business_unit FOREIGN KEY(business_unit_id) REFERENCES business_unit(id);

CREATE INDEX idx_score_scheme_business_unit ON score_scheme(batch_id,period_type,business_unit_id,effective_month);
