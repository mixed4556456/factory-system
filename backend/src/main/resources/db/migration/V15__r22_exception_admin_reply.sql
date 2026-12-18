-- R22-S 处理流（2026-12-19）：管理员已阅并回复建议
ALTER TABLE exception_report ADD COLUMN IF NOT EXISTS admin_reply    VARCHAR(500);
ALTER TABLE exception_report ADD COLUMN IF NOT EXISTS admin_reply_by UUID;
ALTER TABLE exception_report ADD COLUMN IF NOT EXISTS admin_reply_at TIMESTAMP WITH TIME ZONE;
