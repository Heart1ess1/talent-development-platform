-- 记录方案发布人，供只读详情展示“谁在什么时候发布了该版本”。
ALTER TABLE score_scheme
  ADD COLUMN published_by BIGINT NULL AFTER published_at,
  ADD CONSTRAINT fk_score_scheme_publisher FOREIGN KEY(published_by) REFERENCES sys_user(id);
