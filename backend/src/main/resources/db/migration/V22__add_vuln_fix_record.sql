-- V22: 漏洞表新增修复记录字段（记录参考 Patch 链接、Patch 序列号、适配状态、回移植修改说明等）
ALTER TABLE vulnerabilities
    ADD COLUMN fix_record TEXT NULL COMMENT '修复记录（参考Patch链接、Patch序列号、适配状态、回移植修改说明等）' AFTER solution;
