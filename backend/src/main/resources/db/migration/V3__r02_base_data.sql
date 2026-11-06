-- V3 R02 基础数据最小表：客户与产品（配件）。
-- 约定：软删除用 active=false（不物理删除）；供应商/员工/部门随采购与生产模块的迁移加入。

CREATE TABLE customer (
    id         UUID PRIMARY KEY,
    name       VARCHAR(128) NOT NULL,
    contact    VARCHAR(64),
    phone      VARCHAR(32),
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_customer_name UNIQUE (name)
);

CREATE TABLE part (
    id         UUID PRIMARY KEY,
    part_no    VARCHAR(64)  NOT NULL,
    name       VARCHAR(128) NOT NULL,
    spec       VARCHAR(255),
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_part_part_no UNIQUE (part_no)
);
