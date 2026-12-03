# 数据字典与迁移

结构变更唯一入口：`backend/src/main/resources/db/migration/`（Flyway）。已应用迁移不改写，新变更新建 `Vn__描述.sql`。JPA `ddl-auto=validate`，禁止 Hibernate 改表。

## 已登记表（V1–V5，2026-11-06）

| 表 | 字段 | 类型/约束 | 业务含义 | 备注 |
| --- | --- | --- | --- | --- |
| admin_user | id | UUID PK | 用户主键 | V1；应用层生成 |
| admin_user | username | VARCHAR(64) NOT NULL UNIQUE | 登录名 | uk_admin_user_username |
| admin_user | password_hash | VARCHAR(255) NOT NULL | 凭证哈希 | 敏感：只存哈希，不存明文 |
| admin_user | role | VARCHAR(32) CHECK IN ('ADMIN','LOGISTICS','PRODUCTION','QC','PACKING') | 角色 | ck_admin_user_role |
| admin_user | active | BOOLEAN NOT NULL DEFAULT TRUE | 是否启用 | 停用不删行 |
| admin_user | created_at | TIMESTAMP WITH TIME ZONE NOT NULL | 创建时间 | UTC 存储，业务展示按 Asia/Shanghai |
| customer | id | UUID PK | 客户主键 | V3 |
| customer | name | VARCHAR(128) NOT NULL UNIQUE | 名称 | uk_customer_name |
| customer | contact / phone | VARCHAR(64)/(32) | 联系人/电话 | 可空 |
| customer | active | BOOLEAN NOT NULL DEFAULT TRUE | 软删除标记 | 停用可被订单拒绝 |
| part | id | UUID PK | 产品（配件）主键 | V3 |
| part | part_no | VARCHAR(64) NOT NULL UNIQUE | 产品编号 | uk_part_part_no |
| part | name / spec | VARCHAR(128)/(255) | 名称/规格 | |
| part | active | BOOLEAN NOT NULL DEFAULT TRUE | 软删除标记 | |
| orders | id | UUID PK | 订单主键 | V5 |
| orders | order_no | VARCHAR(32) NOT NULL UNIQUE | 唯一展示号 SO-yyyymmdd-xxxx | sequence_counter 悲观锁生成 |
| orders | customer_id / part_id | UUID NOT NULL FK | 客户/产品 | fk_orders_customer / fk_orders_part |
| orders | quantity | INTEGER NOT NULL CHECK >0 | 订购数量 | M 单产品挂行 |
| orders | unit_price | NUMERIC(12,2) NOT NULL CHECK ≥0 | 销售单价（建单快照） | 人民币不含税 |
| orders | spec / note | VARCHAR(255)/(500) | 规格/备注 | 可空 |
| orders | due_date | DATE NOT NULL | 交期（Date 语义） | |
| orders | status | VARCHAR(32) CHECK（8 态）| 状态机 PENDING_PURCHASE 起 | 状态由动作推导，禁止通用 PATCH |
| orders | created_by / created_at | UUID / TIMESTAMPTZ NOT NULL | 创建人/时间 | |
| sequence_counter | name / current_value | VARCHAR(64) PK / BIGINT | 发号器 | order_no、purchase_no；SELECT FOR UPDATE |
| supplier | id / name | UUID PK / VARCHAR(128) UNIQUE | 供应商（R04 手选） | 软删除 active；uk_supplier_name |
| purchase_order | id / purchase_no | UUID PK / VARCHAR(32) UNIQUE | 采购单唯一展示号 PO-yyyymmdd-xxxx | sequence_counter 悲观锁生成 |
| purchase_order | order_id | UUID FK→orders UNIQUE | **一订单一采购单（M）** | uk_purchase_order_order |
| purchase_order | supplier_id / part_id | UUID FK / UUID FK | 手选供应商、单配件（M） | 引用不校验级联 |
| purchase_order | quantity / unit_price | INTEGER CHECK>0 / NUMERIC(12,2) CHECK≥0 | 数量与价格快照 | totalAmount 由视图层计算 |
| purchase_order | status | CHECK IN ('PENDING_ARRIVAL','ARRIVED') | 状态机 | R05 到货推进：累计达量即 ARRIVED |
| arrival_record | id / purchase_order_id | UUID PK / FK→purchase_order | 到货记录 | quantity CHECK>0；累计受控由服务端行锁守卫 |
| arrival_record | quantity / arrived_by / arrived_at | INTEGER / UUID / TIMESTAMPTZ | 正量、操作者、时间 | SUM ≤ 采购量 |
| idempotency_request | actor_id / operation / idem_key | UUID / VARCHAR(64) / VARCHAR(128) | 幂等作用域三段 | uk_idempotency 联合唯一 |
| idempotency_request | request_hash | VARCHAR(64) | 规范化输入摘要（SHA-256） | 同键异体 → 409 IDEMPOTENCY_CONFLICT |
| idempotency_request | result_id / status | UUID / CHECK('COMPLETED') | 与业务同事务保存的结果 | 同键同体重放原结果（replayed） |

### V8 登记表（R07/R08，2026-11-29）

| 表 | 字段 | 类型/约束 | 业务含义 | 备注 |
| --- | --- | --- | --- | --- |
| department | id / code / name | UUID PK / VARCHAR(32) UNIQUE / VARCHAR(128) NOT NULL | 部门（R07 前置） | 停用不删行；种子 DEPT-A/DEPT-B |
| department | active / created_at | BOOLEAN DEFAULT TRUE / TIMESTAMPTZ | 软删除 | |
| employee | id / admin_user_id | UUID PK / UUID NOT NULL UNIQUE | 员工档案，一账号一档案 | R08 部门资源范围依据 |
| employee | name / department_id | VARCHAR(128) / UUID FK→department | 姓名/归属部门 | R07：员工属于目标部门且有效 |
| employee | active / created_at | BOOLEAN / TIMESTAMPTZ | 软删除 | |
| production_task | id / task_no | UUID PK / VARCHAR(32) UNIQUE | 任务号 PT-yyyymmdd-xxxx | sequence_counter('production_no') 行锁 |
| production_task | order_id | UUID FK→orders UNIQUE | **一订单一任务（M）** | uk_production_task_order |
| production_task | part_id / process | UUID FK→part / VARCHAR(128) NOT NULL | 产品（取订单配件）/工艺 | 同订单约束由服务端保证 |
| production_task | department_id / employee_id | UUID FK / UUID FK | 部门/负责人 | 员工须属于部门（服务端 400 守卫） |
| production_task | quantity / unit_price | INTEGER CHECK>0 / NUMERIC(12,2) NOT NULL | 任务量/工艺单价 | 生产成本口径（R15 用） |
| production_task | price_visible | BOOLEAN NOT NULL DEFAULT FALSE | **R08 单价开关** | 服务端字段裁剪依据 |
| production_task | due_date / status | DATE / CHECK IN ('PENDING_FEEDBACK','FEEDBACK_DONE') | 交期/任务状态 | 累计满即 FEEDBACK_DONE |
| production_feedback | id / task_id | UUID PK / FK→production_task | 反馈记录 | quantity CHECK>0；SUM ≤ 任务量（行锁守卫） |
| production_feedback | quantity / produced_by / produced_at / note | INTEGER / UUID / TIMESTAMPTZ / VARCHAR(255) | 本次工艺完成量/操作者 | 一次反馈=本次完成量（A10） |
| package_record | id / order_id / quantity / packed_by / packed_at / note | UUID / UUID / INTEGER>0 / UUID / TIMESTAMPTZ / VARCHAR(255) | 包装明细（累计式） | 可包装剩余=放行量−累计（A14） |
| shipment_record | id / order_id / quantity / shipped_by / shipped_at / note | 同上 | 发货明细（累计式，幂等键在 idempotency_request op=shipment.register） | 可发货剩余=包装累计−发货累计（A15） |
| part_inventory | id / part_id / quantity / updated_at | UUID / UUID(uk) / INTEGER≥0 / TIMESTAMPTZ | 配件库存（身份=part_id） | 首次调整建账；不自动增减（R13） |
| product_inventory | id / product_key / product_name / spec / source / quantity | UUID / VARCHAR(64)(uk) / … | 成品库存（身份=规范化名称+规格+来源 的 SHA-256） | 首建并发安全（R14/A20） |
| inventory_log | inventory_type / delta / before/after_quantity / reason / operator | PART\|PRODUCT / … | 两类库存共用流水 | before+delta=after；幂等结果绑定流水 ID（A19） |

### V9 登记表（R09，2026-11-29）

| 表 | 字段 | 类型/约束 | 业务含义 | 备注 |
| --- | --- | --- | --- | --- |
| qc_record | id / task_id | UUID PK / FK→production_task UNIQUE | 质检单，一任务一次（M） | uk_qc_record_task |
| qc_record | inspected_quantity | INTEGER CHECK NULL或>0 | 检验量 | 下发时为 NULL，录入后写入 |
| qc_record | qualified_quantity / unqualified_quantity | INTEGER CHECK ≥0 | 合格/不合格量 | 合格+不合格=检验量（服务端 400 守卫） |
| qc_record | decision | VARCHAR(16) CHECK IN ('PENDING','PASS') | ADM 决策 | M 仅 PASS；REWORK/SCRAP 属 F |
| qc_record | released_quantity | INTEGER NOT NULL DEFAULT 0 CHECK ≥0 | **放行量（供给包装）** | PASS 时 = 合格量；重复 PASS 不累加 |
| qc_record | dispatched_by/at / inspected_by/at / decided_by/at | UUID+TIMESTAMPTZ | 三段动作留痕 | 下发/录入/决策分离（A12） |

## 规划实体（随迁移逐个登记；对照 03 号规范第 3 节）

Supplier/Department/Employee（R02 剩余，软删除+引用保护）、PurchaseOrder/PurchaseItem/ArrivalRecord（R04/R05，累计受控+幂等）、ProductionOrder/Feedback（R07）、QCRecord（R09）、PackingRecord/ShipmentRecord（R10/R11）、PartInventory/ProductInventory/InventoryLog（R13/R14，identityKey 唯一、quantity≥0、before+delta=after）、IdempotencyRequest（actor+operation+key 联合唯一+输入摘要）、Attachment（R17）、Notification（R20）、AuditLog/TabletException（R22/R23）。已实现：Customer/Part（V3）、Order+SequenceCounter（V5，M 单产品直接挂行，多明细属 F 届时加 order_item）。电镀/撤销/导入类 F 表不建（未选做，不留空壳）。

## 迁移与初始化规则

- 开发迁移与部署迁移同用 Flyway；禁止对运行库执行 reset/drop。
- 演示数据（V4__demo_data.sql）为受控 seed 迁移：幂等（WHERE NOT EXISTS），重复执行安全，仅含演示客户与 2 个产品；更换/停用通过受控页面维护，不物理删行。
- 测试库 `factory_test` 与运行库 `factory_dev` 物理隔离；集成测试启动时校验库名。
- 备份需覆盖数据库与附件引用的一致时间点（流程见 operations.md）。
