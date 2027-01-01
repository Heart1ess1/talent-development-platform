-- V82: 缺项豁免的统一人工核定分。
-- waiver_reason 早已存在，但核定分一直散落在 final_score / revision_override_score 上，导致预览与发布口径不一致。
-- 新增 waiver_score 与 waiver_reason 配对：只要缺项未补齐，就必须同时有豁免原因与核定总分才允许发布。
-- 历史数据不回填（列为 NULL）：已发布的旧成绩靠 final_score 判定，草稿仍要求管理员重新核定。

ALTER TABLE score_summary
  ADD COLUMN waiver_score DECIMAL(7,2) NULL COMMENT '缺项豁免的人工核定总分（0~100，两位小数）；空=未豁免' AFTER revision_override_score;
