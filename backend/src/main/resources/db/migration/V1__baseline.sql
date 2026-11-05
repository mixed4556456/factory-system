-- V1 基线：仅建立身份基线表。
-- 业务表（订单/采购/到货/生产/质检/包装/发货/库存等）在后续迁移中按模块加入。
-- 本迁移需同时兼容 PostgreSQL（运行库）与 H2 PostgreSQL 模式（集成测试库）。

CREATE TABLE admin_user (
    id            UUID PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(32)  NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_admin_user_username UNIQUE (username),
    CONSTRAINT ck_admin_user_role CHECK (role IN ('ADMIN', 'LOGISTICS', 'PRODUCTION', 'QC', 'PACKING'))
);
