-- Historical approval stages belong to the leave request, not to the approver account.
-- Deleting a departed approver must keep the stage timeline but release the account reference,
-- matching the ON DELETE SET NULL convention already used for historical reviewers in V59.
ALTER TABLE leave_approval_stage
  DROP FOREIGN KEY fk_las_approver,
  DROP FOREIGN KEY fk_las_decider;

ALTER TABLE leave_approval_stage
  ADD CONSTRAINT fk_las_approver FOREIGN KEY(approver_user_id) REFERENCES sys_user(id) ON DELETE SET NULL,
  ADD CONSTRAINT fk_las_decider FOREIGN KEY(decided_by_user_id) REFERENCES sys_user(id) ON DELETE SET NULL;
