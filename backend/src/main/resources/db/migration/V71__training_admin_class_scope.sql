-- V71: 班主任评价接入培训管理员
-- 只新增一张关系表：培训管理员（TRAINING_ADMIN）与班级（dictionary_item.type_code='CLASS'）多对多。
-- 不新增角色、不改写 employee、score_scheme、score_summary 及历史评价数据。

CREATE TABLE IF NOT EXISTS training_admin_class_scope (
  user_id BIGINT NOT NULL COMMENT '培训管理员账号（sys_user.id，需具备 TRAINING_ADMIN 角色）',
  class_id BIGINT NOT NULL COMMENT '带班班级（dictionary_item.id，type_code=CLASS）',
  created_by BIGINT NULL COMMENT '绑定操作人',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(user_id, class_id),
  KEY idx_tacs_class (class_id),
  CONSTRAINT fk_tacs_user FOREIGN KEY(user_id) REFERENCES sys_user(id),
  CONSTRAINT fk_tacs_class FOREIGN KEY(class_id) REFERENCES dictionary_item(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='培训管理员带班班级范围（班主任评价评分人）';
