-- V13 R20 通知（M）：关键业务事件落库（接收人/已读）；事件重放不重复（dedup_key 唯一）。
-- 事件集合（M 自设计，docs/api-contract.md 接口卡）：
--   QC_PASS             质检放行        → 通知 ADMIN + LOGISTICS
--   ORDER_COMPLETED     订单发货足量完成  → 通知 ADMIN
--   EXCEPTION_REPORTED  现场异常上报     → 通知 ADMIN
CREATE TABLE notification (
    id               UUID PRIMARY KEY,
    event_type       VARCHAR(64)  NOT NULL,
    dedup_key        VARCHAR(160) NOT NULL,
    recipient_user_id UUID        NOT NULL,
    message          VARCHAR(500) NOT NULL,
    read_flag        BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_notification_dedup UNIQUE (dedup_key, recipient_user_id)
);
CREATE INDEX idx_notification_recipient ON notification (recipient_user_id, read_flag, created_at DESC);
