-- 2026-12-19：采购数量与订单锁定一致 + 新增订单状态 PENDING_PRODUCTION（待生产）
-- 1) 订单状态约束扩充：到货完成后、生产下发前呈现“待生产”
ALTER TABLE orders DROP CONSTRAINT ck_orders_status;
ALTER TABLE orders ADD CONSTRAINT ck_orders_status CHECK (status IN
    ('PENDING_PURCHASE','PURCHASING','PENDING_PRODUCTION','IN_PRODUCTION','PENDING_QC','QC_DONE','PACKING','SHIPPING','COMPLETED'));
