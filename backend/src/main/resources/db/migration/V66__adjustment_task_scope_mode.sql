-- 参与范围方式：记录发起任务时使用的范围方式，最终人员仍在发布时固化为参与人快照。
ALTER TABLE adjustment_task
  ADD COLUMN scope_mode VARCHAR(40) NOT NULL DEFAULT 'MANUAL' AFTER talent_batch_id;
