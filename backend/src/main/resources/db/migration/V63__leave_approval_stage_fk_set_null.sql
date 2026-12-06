-- V63 对已合并的 V62 做补充：V62 保持原样，外键改为 ON DELETE SET NULL 的调整移到这里。
-- 单条 ALTER 同时完成 DROP 与 ADD，避免中途失败后表停在外键已删除的状态。
-- MySQL 不允许在同一语句中复用刚删除的约束名，因此新约束名以 _user 结尾。
ALTER TABLE leave_approval_stage
  DROP FOREIGN KEY fk_las_approver,
  DROP FOREIGN KEY fk_las_decider,
  ADD CONSTRAINT fk_las_approver_user FOREIGN KEY(approver_user_id) REFERENCES sys_user(id) ON DELETE SET NULL,
  ADD CONSTRAINT fk_las_decider_user FOREIGN KEY(decided_by_user_id) REFERENCES sys_user(id) ON DELETE SET NULL;
