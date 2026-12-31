-- V80: 评价方案「整场统一截止时间」。
-- due_day 是整场口径：同一方案同一期生成的评分任务（含定性评价）共用一个截止时间，
-- 月度取当月第 N 日 23:59:59，季度取季末月第 N 日 23:59:59；为空时沿用周期末 23:59:59 兜底。
-- 优先级：接口显式传入的截止时间 > 方案 due_day > 周期末兜底；已生成任务的 due_at 不会被追溯修改。
-- 兼容口径：不回填历史方案（due_day 一律 NULL），未设置时行为与改造前逐字一致。
-- 定性评价私有截止日 qualitative_due_day 废止：代码停止读写，列保留不 DROP（历史数据原样保留）。

ALTER TABLE score_scheme
  ADD COLUMN due_day INT NULL COMMENT '整场统一截止日1~28：月度=当月第N日，季度=季末月第N日，空=周期末兜底' AFTER qualitative_adjust_k;
