-- V81: 评价方案「整场截止时间」改为具体年月日时分。
-- due_at 是方案级唯一入口：同一方案同一期生成的评分任务（含定性评价）共用一个截止时刻；
-- 为空时仍按本周期最后一天 23:59:59 兜底（历史方案不回填，行为与改造前一致）。
-- 优先级：接口显式传入的截止时刻 > 方案 due_at > 周期最后一天 23:59:59 兜底；已生成任务的 due_at 不会被追溯修改。
-- due_day 停止读写：列保留不 DROP，历史值不参与任何计算（相对语义「当月第 N 日」不再作为输入方式）。

ALTER TABLE score_scheme
  MODIFY COLUMN due_day INT NULL COMMENT '已停用：整场截止日相对语义（1~28），不再读写，仅保留历史数据';

ALTER TABLE score_scheme
  ADD COLUMN due_at DATETIME NULL COMMENT '整场评价截止时刻（具体年月日时分）；空=按本周期最后一天23:59:59兜底' AFTER due_day;
