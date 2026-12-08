# API 合同

约定：前缀 `/api/v1`；所有响应 JSON；错误格式统一 `{"error":{"code":"...","message":"..."},"requestId":"..."}`；时间戳 ISO8601 带时区；分页（业务接口）固定 `createdAt,id` 次序、limit 有上限并写入本文件。路由、前端客户端与本文件不一致即差异，先改合同再改代码。

**当前已实现接口**（骨架 0.1.0）：

## 接口卡：健康检查

- 需求/场景：部署与运维自检（R26 前置）。
- 方法与路径：`GET /api/v1/health`。
- 认证：无（不暴露任何业务数据）。
- 成功响应：`200 {"status":"UP"}`。
- 错误码：无业务错误；进程不可达即连接失败。
- 语义：只表示进程存活，不探测数据库。

## 接口卡：就绪探测

- 需求/场景：确认依赖（数据库）可用（R26）。
- 方法与路径：`GET /api/v1/ready`。
- 认证：无。
- 成功响应：`200 {"status":"READY","database":"UP"}`。
- 错误码：`503 {"status":"NOT_READY","database":"DOWN"}`——数据库连接失败；不返回连接串或异常细节。
- 事务与数据表：只执行 `SELECT 1`。

## 业务接口登记约定（实现一个登记一个）

每张接口卡必须包含：需求 ID、方法路径、认证、角色与资源范围、请求 schema、请求示例、成功响应、错误码（401/403/404/409/400/413/500 语义）、表来源、事务、幂等作用域与输入绑定、空状态、分页与日期语义、关联验收场景（A 编号）。

已规划的接口族（对应范围矩阵，实现前在此登记卡片）：生产与反馈（R07/R08）、质检录入与 PASS 决策（R09）、包装/发货（R10/R11）、库存调整与流水（R13/R14/R25）、附件（R17）、导出（R19）、通知（R20）、看板（R21）、异常（R22）、审计（R23）。M 不提供：电镀、导入、撤销、审计检索增强（F 未选）。

## 接口卡：到货（R05，M 一次有效到货 + R25 全项目第一个幂等入口）

- 需求/场景：R05/R25；A07。
- 方法与路径：`POST /api/v1/arrivals`、`GET /api/v1/arrivals?purchaseOrderId=`。
- 认证：登记仅 LOGISTICS（A07：物流写、管理员可查）；列表登录即可。
- 请求头：**`Idempotency-Key` 必填**（128 字符内；一次业务意图一个键，重试复用）。
- 请求 schema：`{purchaseOrderId*(UUID), quantity*(正整数), note?}`。
- 幂等语义（R25）：作用域 actor+operation+key（uk_idempotency 联合唯一）；规范化摘要绑定 purchaseOrderId+quantity+note；同键同体 → 200 重放原结果（`replayed:true`，原记录 ID 不变，不重复计累计）；同键异体 → `409 IDEMPOTENCY_CONFLICT`；进行中（并发同键）→ `409 IDEMPOTENCY_IN_PROGRESS`。成功结果与业务同事务保存；业务校验失败全回滚，同键可修正后重试。
- 成功响应：`200 {"arrival":{id, purchaseNo, quantity, arrivalAccumulated, purchaseQuantity, purchaseStatus, replayed}}`；累计达采购量时 purchaseStatus=ARRIVED。
- 错误码：数量非法 `400 VALIDATION_FAILED`；缺幂等键 `400`；超采购量 `400 QUANTITY_EXCEEDS_PURCHASE`；已完成到货再登记 `409 PURCHASE_ALREADY_ARRIVED`；非物流 `403 FORBIDDEN`；采购单不存在 `404`。
- 表：arrival_record + idempotency_request；采购单行级悲观锁（SELECT FOR UPDATE）防并发超量。
- 关联验收：A07（A08 部分到货属 F，累计接口已兼容）。

## 接口卡：包装与发货（R10/R11 M，已实现 0.8.0）

- `POST /orders/{id}/packaging-dispatch`（ADMIN）：订单 QC_DONE 且有效放行量>0；成功订单→PACKING。错误：400 INVALID_ORDER_STATE / 409 NO_RELEASED_QUANTITY、PACKAGING_ALREADY_DISPATCHED。
- `POST /orders/{id}/packaging`（PACKING）：body `{quantity, note?}`，quantity 正整数且 ≤ 可包装剩余。错误：403 PACKAGING_NOT_DISPATCHED / 409 QUANTITY_EXCEEDS_RELEASE、ORDER_COMPLETED。未放行质检数量不增加可包装量。
- `POST /orders/{id}/shipping-trigger`（ADMIN）：状态 PACKING 且包装累计>0；订单→SHIPPING。错误：400 INVALID_ORDER_STATE / 409 NOTHING_PACKAGED、SHIPPING_ALREADY_TRIGGERED。
- `POST /orders/{id}/shipments`（LOGISTICS）：请求头 `Idempotency-Key` 必填（R25 约定，op=shipment.register）；body `{quantity, note?}`；quantity ≤ min(可发货剩余, 应交剩余)；发货累计=应交量 → 订单 COMPLETED。错误：403 SHIPPING_NOT_TRIGGERED / 409 QUANTITY_EXCEEDS_GATE、ORDER_COMPLETED、IDEMPOTENCY_CONFLICT。同键同体重放原结果（replayed=true，累计不变）。
- `GET /orders/{id}/logistics`（登录即可读）：`{releasedQuantity, packagedAccumulated, shippedAccumulated, packageRemaining, shipRemaining, owedRemaining, packagingDispatched, shippingTriggered}`——后台与现场同一汇总口径（A14）。

## 接口卡：库存（R13/R14 M，已实现 0.9.0）

- `GET /inventory/parts?keyword=`（登录）：配件库存 + 名称/规格包含搜索；未建账显示 null。
- `GET /inventory/products?keyword=`（登录）：成品库存 + 搜索（身份=规范化名称|规格|来源）。
- `GET /inventory/logs?keyword=&limit=`（登录）：流水（before/delta/after + 原因 + 操作者）。
- `POST /inventory/parts/{partId}/adjust`（ADMIN，`Idempotency-Key` 必填）：body `{delta, reason}`；delta≠0、原因必填、after≥0（400 QUANTITY_INSUFFICIENT）；首次调整建账（并发 uk 兜底重试）。
- `POST /inventory/products/adjust`（ADMIN，幂等键必填）：body `{productName, spec?, source?, delta, reason}`；身份键=规范化名称|规格|来源 → 并发首建安全（重试至多 3 次）。
- 幂等（A19）：op=inventory.adjust，摘要绑定 inventoryType+资源+delta+reason——同键同体重放原流水 ID、换 delta 或换资源均 409；幂等记录与业务同事务（审计失败整体回滚）。
- 口径：库存不随到货/投产/包装/发货自动增减；全部调整留痕。

## 接口卡：质检（R09 M，已实现 0.7.0）

- 需求/场景：R09；A12。职责分离：「记录检查结果」（QC）≠「决定后续处理」（ADM）。
- 方法与路径：`POST /api/v1/qc-records`（ADM 下发）、`POST /api/v1/qc-records/{id}/inspection`（QC 录入）、`POST /api/v1/qc-records/{id}/decision`（ADM PASS）、`GET /api/v1/qc-records`、`GET /api/v1/qc-records/{id}`、`GET /api/v1/qc-records?taskId=`。
- 下发守卫：任务存在（404）且已完成反馈（否则 `400 TASK_NOT_COMPLETED`）；一任务一次质检 `409 QC_ALREADY_DISPATCHED`（uk_qc_record_task）。成功订单 IN_PRODUCTION → PENDING_QC。
- 录入请求：`{inspectedQuantity*(正整数), qualifiedQuantity*(≥0), unqualifiedQuantity*(≥0), note?}`。守卫：未下发 `409 QC_NOT_DISPATCHED`；重复录入 `409 QC_ALREADY_RECORDED`（不重复覆盖）；合格+不合格≠检验量 `400`；M 不合格>0 `400 QC_PARTIAL_NOT_SUPPORTED`；检验量>可检量（有效产量）`400 QUANTITY_EXCEEDS_TASK`。保存后放行量仍 0（保存 ≠ 放行）。
- 决策请求：`{"decision":"PASS"}`。守卫：未录入 `400 QC_NOT_RECORDED`；重复决策 `409 QC_ALREADY_DECIDED`（放行量不累加）；非 ADM 403。成功：放行量=合格量，订单 PENDING_QC → QC_DONE。
- 视图不含任何价格字段（R08 成本不泄露）；状态投影 PENDING_RECORD/RECORDED/PASSED。
- 表：qc_record（V9），行级悲观锁防并发录入/决策。空状态：`qcRecords:[]`。关联验收：A12。

## 接口卡：生产（R07 下发与反馈 + R08 单价开关，已实现 0.6.0）

- 需求/场景：R07/R08；A10、A02。
- 方法与路径：`POST /api/v1/production-tasks`、`GET /api/v1/production-tasks`、`GET /api/v1/production-tasks/{id}`、`GET /api/v1/production-tasks/{id}/feedbacks`、`POST /api/v1/production-tasks/{id}/feedback`、`POST /api/v1/production-tasks/{id}/price-visibility`。
- 认证与资源范围：下发与单价开关仅 ADMIN；反馈仅 PRODUCTION（须有有效员工档案且属于任务部门）；查询登录即可，但 PRODUCTION 仅见本部门任务（其他部门详情/反馈列表 403），且 **unitPrice 由服务端按 R08 裁剪**：ADM 恒可见；PRODUCTION 仅当该任务 `priceVisible=true`；LOG/QC/PACK 恒为 null。
- 下发请求 schema：`{orderId*, process*(≤128), departmentId*, employeeId*, quantity*(正整数), unitPrice*(非负,≤2位小数), dueDate*(YYYY-MM-DD), priceVisible?(默认 false)}`。
- 下发守卫：订单存在且**采购全部到货**（purchase_order.status=ARRIVED，否则 `400 ORDER_NOT_ARRIVED`）；一订单一任务 `409 PRODUCTION_TASK_EXISTS`（uk_production_task_order 并发兜底）；部门/员工存在且启用 `400`；员工不属于目标部门 `400 EMPLOYEE_DEPARTMENT_MISMATCH`。成功 200 `{"task":{...}}`，订单状态 ARRIVED→IN_PRODUCTION。
- 反馈请求 schema：`{quantity*(正整数), note?}`。守卫：任务 `404`；无员工档案/停用 `403`；跨部门 `403`；任务已完成 `409 TASK_ALREADY_COMPLETED`；累计+本次 > 任务量 `409 QUANTITY_EXCEEDS_TASK`（行级悲观锁防并发超量）。成功 200 `{"feedback":{...feedbackAccumulated, taskQuantity, taskStatus}}`；累计满推进任务 FEEDBACK_DONE。
- 单价开关请求：`{visible*(布尔)}`，仅 ADMIN；成功返回裁剪后的任务视图（ADM 视角）。
- 任务号：`PT-yyyymmdd-xxxx`，sequence_counter('production_no') 行锁发号。幂等：非幂等入口（累计受控由 409 守卫）。
- 基础数据依赖：`POST/GET /api/v1/departments`（`{code*, name*}`，重码 409）、`POST/GET /api/v1/employees`（`{username*(PRODUCTION 账号), name*, departmentId*}`，一账号一档案 409，部门须有效）。写仅 ADMIN，读登录即可。
- 空状态：`tasks:[]`（PRODUCTION 无档案时亦为空）。关联验收：A10、A02。

## 接口卡：基础数据（R02 最小集）

- 需求/场景：R02；A03。
- 方法与路径：`POST/GET /api/v1/customers`、`POST/GET /api/v1/parts`、`POST/GET /api/v1/suppliers`。
- 认证：登录即可读；写仅 ADMIN（RoleGuard）。
- 请求 schema：customer/supplier `{name*, contact?, phone?}`；part `{partNo*, name*, spec?}`（* 必填）。
- 成功响应：`200 {"customer"|"part"|"supplier":{...}}`；列表 `200 {同名复数数组}`（全量，前端过滤 active）。
- 错误码：重名/重号 `409 DUPLICATE`；字段校验失败 `400 VALIDATION_FAILED`。
- 表：customer/part/supplier（软删 active）。事务：单写事务。幂等：非幂等入口（重复名由唯一约束兜底）。
- 空状态：列表返回空数组。关联验收：A03。

## 接口卡：订单（R03，M 单产品）

- 需求/场景：R03；A04、A05。
- 方法与路径：`POST /api/v1/orders`、`GET /api/v1/orders?keyword=&status=&page=&size=`、`GET /api/v1/orders/{id}`。
- 认证：创建仅 ADMIN；列表/详情登录即可。
- 请求 schema：`{customerId*, partId*, quantity*(正整数), unitPrice*(非负,≤2位小数), spec?, dueDate*(YYYY-MM-DD), note?}`。
- 成功响应：`200 {"order":{...totalAmount}}`（totalAmount=unitPrice×quantity，快照计算）；列表含分页元数据（limit≤100）。
- 错误码：客户/产品不存在或停用、数量/价格/交期非法 `400`；订单不存在 `404`。
- 表：orders + sequence_counter（order_no，SELECT FOR UPDATE 串行发号）。幂等：非幂等入口；唯一展示号 uk 兜底。
- 空状态：`orders:[]`。关联验收：A04、A05。

## 接口卡：订单利润（R15，M；已实现 0.10.0）

- 需求/场景：R15；A22。成本口径对现场敏感，仅 ADMIN 可见（与 R08 裁剪一致）。
- 方法与路径：`GET /api/v1/orders/{id}/profit`。
- 认证：仅 ADMIN；非 ADMIN 403 `FORBIDDEN`，未登录 401。
- 成功响应：`200 {"profit":{"orderId","orderNo","orderStatus","salesAmount","purchaseCost","productionCost","profit","marginRate"}}`；金额两位小数字符串（BigDecimal 序列化），marginRate 4 位小数（毛利率=利润/销售额）。
- 口径：销售额=订单单价×数量；采购成本=采购单价格快照×数量；生产成本=任务量×工艺单价；销售额为 0 → 毛利率按 0；负利润如实保留。
- 错误码：订单不存在 `404 NOT_FOUND`。只读计算端点，无幂等键。关联验收：A22。

## 接口卡：订单时间线（R16，M；已实现 0.11.0）

- 需求/场景：R16；A23。全流程事件投影，前端不可点亮流程、系统禁 PATCH 状态。
- 方法与路径：`GET /api/v1/orders/{id}/timeline`。
- 认证：登录即可（时间线不含成本口径）。
- 成功响应：`200 {"orderId","orderNo","orderStatus","events":[{at(ISO8601),actor,event,quantity,note}]}`，按 at 升序。
- 事件集合（来源均为落库记录）：ORDER_CREATED、PURCHASE_CREATED、ARRIVAL_RECORDED、PRODUCTION_DISPATCHED、PRODUCTION_FEEDBACK、QC_DISPATCHED、QC_RECORDED、QC_PASS（decision 拼接，含 QC_ 前缀）、PACKAGING_RECORDED、SHIPMENT_RECORDED、ORDER_COMPLETED（由发货累计≥订单量推导，取最后一条发货时间）。packaging_dispatched/shipping_triggered 标记无独立时间戳，不作为独立事件。
- 错误码：订单不存在 `404 NOT_FOUND`。只读端点。关联验收：A23。

## 接口卡：订单导出（R19，M；已实现 0.11.0）

- 需求/场景：R19；A26。真实数据 xlsx，现场角色请求导出 403。
- 方法与路径：`GET /api/v1/orders/export?keyword=&status=`。
- 认证：仅 ADMIN；非 ADMIN 403 `FORBIDDEN`，未登录 401。
- 成功响应：`200` 二进制 xlsx（`application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`，Content-Disposition attachment，filename=orders-yyyymmdd.xlsx）。
- 列：展示号/客户/产品/数量/单价/金额/交期/状态/规格/备注；筛选与排序同列表接口；列不含成本口径（利润仅 R15 端点）。
- 错误码：无业务错误（403/401 由权限裁决）。关联验收：A26。

## 接口卡：采购单（R04，M 一单一采、单配件）

- 需求/场景：R04；A06。
- 方法与路径：`POST /api/v1/purchase-orders`、`GET /api/v1/purchase-orders?keyword=&page=&size=`、`GET /api/v1/purchase-orders/{id}`。
- 认证：创建仅 ADMIN（A06）；列表/详情登录即可。
- 请求 schema：`{orderId*, supplierId*, partId*, quantity*(正整数), unitPrice*(非负,≤2位小数), note?}`。
- 成功响应：`200 {"purchase":{...totalAmount}}`；初始状态 `PENDING_ARRIVAL`（R05 到货推进为 ARRIVED）。
- 错误码：订单/供应商/配件不存在或停用、数量/单价非法 `400`；**该订单已存在采购单 `409 ORDER_ALREADY_PURCHASED`**（uk_purchase_order_order 并发兜底）；不存在 `404`。
- 表：purchase_order + supplier + sequence_counter（purchase_no，SELECT FOR UPDATE）。
- 事务/幂等：单写事务；非幂等入口（一单一采的唯一性由 409 语义替代幂等键）。
- 空状态：`purchases:[]`。关联验收：A06。

### customers / parts（R02 最小集，已实现 0.3.0）

- `POST /api/v1/customers`（ADMIN）：`{"name"(必填≤128),"contact","phone"}`；重名 409 `DUPLICATE`；成功 200 `{"customer":{...}}`。
- `GET /api/v1/customers`（登录即可）：按名称升序全量列表。
- `POST /api/v1/parts`（ADMIN）：`{"partNo","name","spec"}`；重号 409。
- `GET /api/v1/parts`（登录即可）。
- 停用/编辑接口随业务需要加入；软删除 active=false，停用后不可被订单引用。

### orders（R03 M，已实现 0.3.0）

- `POST /api/v1/orders`（ADMIN）：`{"customerId","partId","quantity"(正整数),"unitPrice"(≥0 两位小数),"spec"?"(≤255),"dueDate"("YYYY-MM-DD"),"note"?(≤500)}`。守卫：客户/产品不存在或停用 → 400 `VALIDATION_FAILED`；成功 200 返回 `{"order":{...,"orderNo":"SO-yyyymmdd-xxxx","totalAmount","status":"PENDING_PURCHASE"}}`。单价为建单时快照。
- `GET /api/v1/orders?keyword=&page=&size=`（登录即可）：keyword 按展示号前缀检索；固定排序 createdAt DESC；size 上限 100。
- `GET /api/v1/orders/{id}`（登录即可）：404 `NOT_FOUND`（订单不存在）。
- 展示号：`SO-yyyymmdd-xxxx`，sequence_counter 行级悲观锁（SELECT FOR UPDATE）串行发号，并发安全（真实 PG 下 A20 场景复测）。
- 状态推进由后续动作（采购/生产/质检/包装/发货）推导，无通用 PATCH。

### auth（R01，已实现 0.2.0）

- `POST /api/v1/auth/login`：请求 `{"username","password"}`（均可空校验→400 VALIDATION_FAILED）。成功 200 `{"user":{"userId","username","role"}}` 并建立 HttpOnly 会话（JSESSIONID）；凭证无效 401 `INVALID_CREDENTIALS`（用户不存在/停用/密码错误文案一致，不泄露账号存在性）。公开端点（无需会话）。
- `POST /api/v1/auth/logout`：需会话；200 `{"ok":true}` 并撤销服务端会话；无会话 401。
- `GET /api/v1/auth/me`：需会话；200 返回当前主体；401 `UNAUTHENTICATED`（未登录/过期）。
- 除上述公开端点与 `/api/v1/health`、`/api/v1/ready` 外，任意 `/api/v1/**` 均需有效会话（SessionAuthFilter），缺失统一 401 `UNAUTHENTICATED`。
- 角色由服务端会话下发（ADMIN/LOGISTICS/PRODUCTION/QC/PACKING），前端不自报。
- 会话实现：servlet HttpSession（内存）。已知限制：重启后端后所有会话失效，用户需重新登录；集群/持久化会话不在 M 范围。

示例错误响应（合成）：

```json
{"error":{"code":"VALIDATION_FAILED","message":"数量必须为正整数"},"requestId":"3f9c..."}
```

## 接口卡：审计查询（R23，M；已实现 0.12.0）

- 路由：`GET /api/v1/audit-logs?actor=&path=&page=&size=`（仅 ADMIN）。
- 成功响应：`200 {"logs":[{"id","requestId","actorUsername","actorRole","method","path","statusCode","result","at"}],"page","size","totalElements","totalPages"}`，按时间倒序分页。
- 口径：AuditFilter 统一记录写方法（POST/PUT/DELETE/PATCH）；requestId 过滤器生成，写入 X-Request-Id 响应头，错误响应体复用同一 id；result=SUCCESS（<400）/ERROR；审计写失败仅告警不阻塞业务；无 PATCH/DELETE 路由（改删不存在）。
- 错误码：非 ADMIN `403 FORBIDDEN`；未登录 `401 UNAUTHORIZED`。关联验收：A30。

## 接口卡：异常上报（R22，M；已实现 0.12.0）

- 路由：`POST /api/v1/exceptions`（登录即可，服务端校验员工档案与资源部门归属）；`GET /api/v1/exceptions`（现场看本部门、ADMIN 看全部）。
- 请求体：`{"resourceType":"PRODUCTION_TASK","resourceId":"<uuid>","description":"≤500字"}`。
- 成功响应：`200 {"exceptionReport":{"id","reportedByUsername","departmentName","resourceType","resourceId","description","status","createdAt"}}`；status=OPEN（M；CLOSED 处理流属 F）。
- 口径：异常只读引用资源，不携带、不修改任何业务数量；上报者须有员工档案且资源属于本部门。
- 错误码：类型不支持/缺员工档案/校验失败 `400`；跨部门 `403 CROSS_DEPARTMENT_RESOURCE`；资源不存在 `404`；未登录 `401`。关联验收：A29。
