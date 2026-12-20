-- 默认失效时间的唯一来源是后端配置 app.holiday-theme.default-expires-at（见 application.yml）。
-- V74 曾把同一个硬编码默认值写入设置表，导致配置项在升级路径上失效；
-- 这里只删除值恰好等于该硬编码默认值的记录，超管自定义过的有效期原样保留。
-- 说明：V75 在本功能分支内被改写过。若某个环境用过早先提交启动过后端，
-- 升级后会报 Flyway checksum mismatch for version 75，可先执行 flyway repair，
-- 或删除 flyway_schema_history 中 version=75 的记录后重启。
DELETE FROM app_setting
WHERE setting_key = 'theme.holiday.christmas.expires_at'
  AND setting_value = '2026-12-25 23:59:59';
