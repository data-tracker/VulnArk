-- V21: 核心业务表补齐高频查询复合索引（纯在线 DDL，不修改表结构与存量数据）

-- 1. vulnerabilities：当前除主键外无二级索引，补齐列表筛选、同步比对、仪表板趋势与统计索引
CREATE INDEX `idx_vuln_del_asset` ON `vulnerabilities` (`deleted`, `asset_id`);
CREATE INDEX `idx_vuln_asset_cve_del` ON `vulnerabilities` (`asset_id`, `cve_id`, `deleted`);
CREATE INDEX `idx_vuln_del_sev_created` ON `vulnerabilities` (`deleted`, `severity`, `created_time`);
CREATE INDEX `idx_vuln_del_status` ON `vulnerabilities` (`deleted`, `status`);
CREATE INDEX `idx_vuln_del_discovered` ON `vulnerabilities` (`deleted`, `discovered_date`);
CREATE INDEX `idx_vuln_del_resolved` ON `vulnerabilities` (`deleted`, `resolved_date`);
CREATE INDEX `idx_vuln_del_assignee` ON `vulnerabilities` (`deleted`, `assignee_id`);
CREATE INDEX `idx_vuln_del_verification` ON `vulnerabilities` (`deleted`, `verification_status`);

-- 2. assets：资产名精准查询（同步/分享定位）、IP 查重与状态分布
CREATE INDEX `idx_asset_del_name` ON `assets` (`deleted`, `name`);
CREATE INDEX `idx_asset_del_ip` ON `assets` (`deleted`, `ip_address`);
CREATE INDEX `idx_asset_del_status` ON `assets` (`deleted`, `status`);

-- 3. sync_logs：定时心跳每分钟按 trigger_type + sync_time 查最近同步记录
CREATE INDEX `idx_sync_trigger_time` ON `sync_logs` (`trigger_type`, `sync_time`);
CREATE INDEX `idx_sync_time` ON `sync_logs` (`sync_time`);

-- 4. audit_log & vuln_analysis_log：按动作/对象/操作人倒序分页，避免 filesort
CREATE INDEX `idx_audit_action_time` ON `audit_log` (`action`, `created_at`);
CREATE INDEX `idx_audit_object_time` ON `audit_log` (`object_type`, `object_id`, `created_at`);
CREATE INDEX `idx_audit_user_time` ON `audit_log` (`user_id`, `created_at`);
CREATE INDEX `idx_valog_changed_old` ON `vuln_analysis_log` (`changed_at`, `old_status`);
