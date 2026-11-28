-- V6: R04 采购（M：一订单一采购单、单配件、手选供应商、无电镀）
-- 供应商基础数据（同 customer 模式：软删除 active，历史不破坏）
CREATE TABLE IF NOT EXISTS supplier (
    id          UUID PRIMARY KEY,
    name        VARCHAR(128) NOT NULL,
    contact     VARCHAR(64),
    phone       VARCHAR(32),
    active      BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_supplier_name UNIQUE (name)
);

-- 采购单：一订单一采购单（uk 唯一约束强制），单配件，价格快照
CREATE TABLE IF NOT EXISTS purchase_order (
    id            UUID PRIMARY KEY,
    purchase_no   VARCHAR(32) NOT NULL,
    order_id      UUID NOT NULL REFERENCES orders(id),
    supplier_id   UUID NOT NULL REFERENCES supplier(id),
    part_id       UUID NOT NULL REFERENCES part(id),
    quantity      INTEGER NOT NULL CHECK (quantity > 0),
    unit_price    NUMERIC(12,2) NOT NULL CHECK (unit_price >= 0),
    note          VARCHAR(255),
    status        VARCHAR(32) NOT NULL DEFAULT 'PENDING_ARRIVAL'
                  CHECK (status IN ('PENDING_ARRIVAL', 'ARRIVED')),
    created_by    UUID NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_purchase_order_no UNIQUE (purchase_no),
    CONSTRAINT uk_purchase_order_order UNIQUE (order_id),
    CONSTRAINT ck_purchase_order_status CHECK (status IN ('PENDING_ARRIVAL', 'ARRIVED'))
);

CREATE INDEX IF NOT EXISTS idx_purchase_order_no ON purchase_order(purchase_no);
CREATE INDEX IF NOT EXISTS idx_purchase_order_order ON purchase_order(order_id);

-- 采购单号发号器（与 order_no 同模式）
INSERT INTO sequence_counter (name, current_value)
SELECT 'purchase_no', 0
WHERE NOT EXISTS (SELECT 1 FROM sequence_counter WHERE name = 'purchase_no');

-- 演示供应商（幂等；仅本地开发环境使用）
INSERT INTO supplier (id, name, contact, phone, active, created_at)
SELECT '44444444-4444-4444-4444-444444444401', '宏远配件供应公司', '王经理', '13800000001', TRUE, now()
WHERE NOT EXISTS (SELECT 1 FROM supplier WHERE name = '宏远配件供应公司');
