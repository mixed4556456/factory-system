-- R17 附件（M）：订单级附件，一类允许文件（PDF），内容落库便于 A34 备份恢复整体核对
CREATE TABLE IF NOT EXISTS order_attachment (
    id           UUID PRIMARY KEY,
    order_id     UUID NOT NULL REFERENCES orders(id),
    file_name    VARCHAR(255) NOT NULL,
    content_type VARCHAR(128) NOT NULL,
    size_bytes   BIGINT NOT NULL,
    content      BYTEA NOT NULL,
    uploaded_by  UUID NOT NULL REFERENCES admin_user(id),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_attachment_order ON order_attachment (order_id, created_at DESC);
