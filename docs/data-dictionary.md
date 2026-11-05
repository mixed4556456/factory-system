# 数据字典与迁移

结构变更唯一入口：`backend/src/main/resources/db/migration/`（Flyway）。已应用迁移不改写，新变更新建 `Vn__描述.sql`。JPA `ddl-auto=validate`，禁止 Hibernate 改表。

## 已登记表（V1__baseline.sql，2026-11-05）

| 表 | 字段 | 类型/约束 | 业务含义 | 备注 |
| --- | --- | --- | --- | --- |
| admin_user | id | UUID PK | 用户主键 | 应用层生成 |
| admin_user | username | VARCHAR(64) NOT NULL UNIQUE | 登录名 | uk_admin_user_username |
| admin_user | password_hash | VARCHAR(255) NOT NULL | 凭证哈希 | 敏感：只存哈希，不存明文 |
| admin_user | role | VARCHAR(32) CHECK IN ('ADMIN','LOGISTICS','PRODUCTION','QC','PACKING') | 角色 | ck_admin_user_role |
| admin_user | active | BOOLEAN NOT NULL DEFAULT TRUE | 是否启用 | 停用不删行 |
| admin_user | created_at | TIMESTAMP WITH TIME ZONE NOT NULL | 创建时间 | UTC 存储，业务展示按 Asia/Shanghai |

## 规划实体（随迁移逐个登记；对照 03 号规范第 3 节）

Customer/Supplier/Part/Department/Employee（R02，软删除+引用保护，历史快照）、Order/OrderItem（R03，UUID+唯一展示号、价格快照）、PurchaseOrder/PurchaseItem/ArrivalRecord（R04/R05，累计受控+幂等）、ProductionOrder/Feedback（R07）、QCRecord（R09）、PackingRecord/ShipmentRecord（R10/R11）、PartInventory/ProductInventory/InventoryLog（R13/R14，identityKey 唯一、quantity≥0、before+delta=after）、IdempotencyRequest（actor+operation+key 联合唯一+输入摘要）、Attachment（R17）、Notification（R20）、AuditLog/TabletException（R22/R23）、SequenceCounter（订单号并发安全）。电镀/撤销/导入类 F 表不建（未选做，不留空壳）。

## 迁移与初始化规则

- 开发迁移与部署迁移同用 Flyway；禁止对运行库执行 reset/drop。
- 演示数据用受控 seed 脚本（待建）：只允许显式指定目标库，重复执行行为必须写明；不默认指向任何库。
- 测试库 `factory_test` 与运行库 `factory_dev` 物理隔离；集成测试启动时校验库名。
- 备份需覆盖数据库与附件引用的一致时间点（流程见 operations.md）。
