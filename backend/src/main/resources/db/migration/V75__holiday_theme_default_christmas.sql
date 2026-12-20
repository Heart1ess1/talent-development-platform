-- V75: 圣诞皮肤改为默认生效皮肤（V74 的 checksum 保持不变）
-- 生产从 V73 升级时：V74 建表并写入 CLASSIC，本迁移把默认生效值改为 CHRISTMAS 并落到默认失效时间。
-- 只动 app_setting 两行键值，不改动任何业务表；到期判定仍由后端按 Asia/Shanghai 时间实时计算。

INSERT INTO app_setting(setting_key,setting_value) VALUES
  ('theme.holiday.active','CHRISTMAS'),
  ('theme.holiday.christmas.expires_at','2026-12-25 23:59:59')
ON DUPLICATE KEY UPDATE setting_value=VALUES(setting_value);
