-- V20: 公开自注册开关（默认关闭，仅管理员可在用户管理中创建账号；可在系统设置按需开启）
INSERT INTO `system_configs` (`config_key`, `config_value`, `description`, `category`)
SELECT 'auth.register_enabled', 'false', '允许公开自注册（关闭后仅管理员可创建账号）', 'general'
WHERE NOT EXISTS (SELECT 1 FROM `system_configs` WHERE `config_key` = 'auth.register_enabled');
