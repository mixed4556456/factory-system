-- V7: R05 到货 + R25 幂等基建（全项目第一个幂等入口）
-- 幂等请求表：作用域 actor+operation+key 联合唯一；request_hash 绑定规范化输入；
-- 成功结果（result_id）与业务同事务保存；同键异体返回 409 IDEMPOTENCY_CONFLICT。
CREATE TABLE IF NOT EXISTS idempotency_request (
    id           UUID PRIMARY KEY,
    actor_id     UUID NOT NULL,
    operation    VARCHAR(64) NOT NULL,
    idem_key     VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    result_id    UUID,
    status       VARCHAR(16) NOT NULL DEFAULT 'COMPLETED'
                 CHECK (status IN ('COMPLETED', 'IN_PROGRESS')),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_idempotency UNIQUE (actor_id, operation, idem_key)
);

-- 到货记录：正量、累计受控（SUM ≤ 采购量在服务端守卫）、操作者留痕
CREATE TABLE IF NOT EXISTS arrival_record (
    id                UUID PRIMARY KEY,
    purchase_order_id UUID NOT NULL REFERENCES purchase_order(id),
    quantity          INTEGER NOT NULL CHECK (quantity > 0),
    arrived_by        UUID NOT NULL,
    arrived_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    note              VARCHAR(255)
);

CREATE INDEX IF NOT EXISTS idx_arrival_purchase ON arrival_record(purchase_order_id);
