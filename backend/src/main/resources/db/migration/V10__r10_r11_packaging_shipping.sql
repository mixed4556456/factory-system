-- V10: R10 包装 / R11 发货（T2.5）
-- 口径（docs/state-and-quantity.md 闸门公式 + 08_业务规则参考.md §7）：
--   可包装剩余 = 有效放行合格量 - 有效包装累计量
--   可发货剩余 = 有效包装累计量 - 有效发货累计量
--   应交剩余   = 订单产品数量 - 有效发货累计量
-- M 一次包装/一次发货即可完成，但同样受闸门约束；发货登记走幂等键（A15 步骤 3）。

-- 订单增加两段下发标记（管理员动作留痕在 orders 上，包装/发货记录本身留痕在明细表）
ALTER TABLE orders ADD COLUMN packaging_dispatched BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE orders ADD COLUMN shipping_triggered   BOOLEAN NOT NULL DEFAULT FALSE;

-- 包装记录（累计式；M 一次包装 100，F 分批累计）
CREATE TABLE package_record (
    id         UUID PRIMARY KEY,
    order_id   UUID NOT NULL REFERENCES orders(id),
    quantity   INTEGER NOT NULL CHECK (quantity > 0),
    packed_by  UUID NOT NULL REFERENCES admin_user(id),
    packed_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    note       VARCHAR(255)
);

-- 发货记录（累计式；幂等键作用于 IdempotencyRequest，operation='shipment.register'）
CREATE TABLE shipment_record (
    id         UUID PRIMARY KEY,
    order_id   UUID NOT NULL REFERENCES orders(id),
    quantity   INTEGER NOT NULL CHECK (quantity > 0),
    shipped_by UUID NOT NULL REFERENCES admin_user(id),
    shipped_at TIMESTAMP WITH TIME ZONE NOT NULL,
    note       VARCHAR(255)
);

CREATE INDEX idx_package_order  ON package_record(order_id);
CREATE INDEX idx_shipment_order ON shipment_record(order_id);

-- 演示账号（口令与既有种子一致，仅限本地演示；文档见 operations.md）
INSERT INTO admin_user (id, username, password_hash, role, active, created_at)
SELECT '77777777-7777-7777-7777-777777777701', 'log_a',
       '$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO',
       'LOGISTICS', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = 'log_a');

INSERT INTO admin_user (id, username, password_hash, role, active, created_at)
SELECT '77777777-7777-7777-7777-777777777702', 'pack_a',
       '$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO',
       'PACKING', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = 'pack_a');

INSERT INTO admin_user (id, username, password_hash, role, active, created_at)
SELECT '77777777-7777-7777-7777-777777777703', 'qc_a',
       '$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO',
       'QC', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = 'qc_a');
