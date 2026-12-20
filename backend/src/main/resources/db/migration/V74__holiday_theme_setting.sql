-- V74: 节日主题（圣诞限时皮肤）全局设置
-- 只新增一张通用键值设置表，不修改任何业务表；主题仅影响前端展示，不参与算分、审批与数据流转。
-- 圣诞皮肤默认失效时间为 2026-12-25 23:59:59（Asia/Shanghai），到期后所有人自动回退经典皮肤。

CREATE TABLE IF NOT EXISTS app_setting (
  setting_key VARCHAR(64) NOT NULL COMMENT '设置键',
  setting_value VARCHAR(255) NULL COMMENT '设置值',
  updated_by BIGINT NULL COMMENT '最后修改人（sys_user.id）',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后修改时间',
  PRIMARY KEY(setting_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='全局设置（键值对）';

INSERT IGNORE INTO app_setting(setting_key,setting_value) VALUES
  ('theme.holiday.active','CLASSIC'),
  ('theme.holiday.christmas.expires_at','2026-12-25 23:59:59');
