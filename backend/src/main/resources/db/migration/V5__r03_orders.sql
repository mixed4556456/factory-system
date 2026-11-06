-- V5 R03 订单表与唯一系统号序列。
-- M 范围：单产品订单（产品与价格直接挂订单行，含价格快照）；多明细属 F，届时加 order_item 表。
-- 展示号生成用 sequence_counter 行级悲观锁（SELECT FOR UPDATE，PG 与 H2 均支持），并发安全。

CREATE TABLE sequence_counter (
    name          VARCHAR(64) PRIMARY KEY,
    current_value BIGINT      NOT NULL DEFAULT 0
);

CREATE TABLE orders (
    id             UUID PRIMARY KEY,
    order_no       VARCHAR(32)  NOT NULL,
    customer_id    UUID         NOT NULL,
    part_id        UUID         NOT NULL,
    quantity       INTEGER      NOT NULL,
    unit_price     NUMERIC(12,2) NOT NULL,
    spec           VARCHAR(255),
    due_date       DATE         NOT NULL,
    note           VARCHAR(500),
    status         VARCHAR(32)  NOT NULL DEFAULT 'PENDING_PURCHASE',
    created_by     UUID         NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_orders_order_no UNIQUE (order_no),
    CONSTRAINT ck_orders_status CHECK (status IN
        ('PENDING_PURCHASE','PURCHASING','IN_PRODUCTION','PENDING_QC','QC_DONE','PACKING','SHIPPING','COMPLETED')),
    CONSTRAINT ck_orders_quantity_positive CHECK (quantity > 0),
    CONSTRAINT ck_orders_unit_price_nonnegative CHECK (unit_price >= 0),
    CONSTRAINT fk_orders_customer FOREIGN KEY (customer_id) REFERENCES customer(id),
    CONSTRAINT fk_orders_part FOREIGN KEY (part_id) REFERENCES part(id)
);

CREATE INDEX idx_orders_created_at ON orders (created_at DESC);

INSERT INTO sequence_counter (name, current_value)
SELECT 'order_no', 0
WHERE NOT EXISTS (SELECT 1 FROM sequence_counter WHERE name = 'order_no');
