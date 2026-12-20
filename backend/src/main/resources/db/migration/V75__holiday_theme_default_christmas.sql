-- V75: 圣诞皮肤改为默认生效皮肤（V74 的 checksum 保持不变）
-- 只翻转 theme.holiday.active 的默认值；有效期沿用 V74 写入的默认窗口，
-- 不覆盖超管已自定义的 theme.holiday.christmas.expires_at，方便随时切回经典再启用。
-- 到期判定仍由后端按 Asia/Shanghai 时间实时计算，默认有效期统一来自配置 app.holiday-theme.default-expires-at。

INSERT INTO app_setting(setting_key,setting_value) VALUES ('theme.holiday.active','CHRISTMAS') AS new
ON DUPLICATE KEY UPDATE setting_value=new.setting_value;
