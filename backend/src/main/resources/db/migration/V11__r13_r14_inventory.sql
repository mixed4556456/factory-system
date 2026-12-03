-- V11: R13 配件库存 / R14 成品库存（T2.6 收尾）
-- 口径（08_业务规则参考.md §8）：
--   不自动在到货/投产/包装/发货时增减库存；手工调整含原因必填、delta≠0、非负守卫；
--   流水记录 before/delta/after + 操作者 + 关联单据；幂等绑定资源与意图（A19）。
--   成品库存身份 = 规范化产品名 + 规格 + 可选来源 → product_key（uk，避免 NULL 唯一歧义）。

-- 配件库存（身份 = part_id，首次调整创建，uk 并发安全）
CREATE TABLE part_inventory (
    id          UUID PRIMARY KEY,
    part_id     UUID NOT NULL UNIQUE REFERENCES part(id),
    quantity    INTEGER NOT NULL CHECK (quantity >= 0),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- 成品库存（身份 = product_key：规范化名称|规格|来源 的 SHA-256 十六进制）
CREATE TABLE product_inventory (
    id           UUID PRIMARY KEY,
    product_key  VARCHAR(64) NOT NULL UNIQUE,
    product_name VARCHAR(255) NOT NULL,
    spec         VARCHAR(255),
    source       VARCHAR(255),
    quantity     INTEGER NOT NULL CHECK (quantity >= 0),
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL
);

-- 库存流水（两类共用；幂等结果绑定流水 ID）
CREATE TABLE inventory_log (
    id             UUID PRIMARY KEY,
    inventory_type VARCHAR(8) NOT NULL CHECK (inventory_type IN ('PART', 'PRODUCT')),
    inventory_id   UUID NOT NULL,
    part_id        UUID,
    product_key    VARCHAR(64),
    delta          INTEGER NOT NULL CHECK (delta <> 0),
    before_quantity INTEGER NOT NULL,
    after_quantity  INTEGER NOT NULL,
    reason         VARCHAR(255) NOT NULL,
    operator_id    UUID NOT NULL REFERENCES admin_user(id),
    operated_at    TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_inventory_log_resource ON inventory_log(inventory_type, inventory_id, operated_at);
