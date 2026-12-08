# CHANGELOG

格式参考 Keep a Changelog；每个交付版本一节，含迁移提示。

## [0.13.0] - 2026-12-08（R20 通知 / R21 看板 / R24 弱网 / R26-R27 交付收尾）

- R20：三类关键事件（QC_PASS→ADMIN+LOGISTICS、ORDER_COMPLETED→ADMIN、EXCEPTION_REPORTED→ADMIN）与业务同事务落库；dedup_key+接收人唯一约束，事件重放不重复；GET /notifications（本人）+ 标记已读（越权 403）。
- R21：GET /dashboard（仅 ADMIN）：订单状态计数（8 状态零填充全集）、生产进度（任务数/任务量/反馈累计）、利润汇总（口径同 R15）；空数据显 0、不造数。
- R24：前端 NETWORK_UNKNOWN 结果未知语义（不报成功）；库存调整草稿+幂等键保留，同键重试（明确成功/明确失败后换新键）。
- R26：scripts/init-demo.sh（合成初始化，拒绝 factory_dev/factory_test）；备份实测生成 backups/factory_dev_20261208.dump；scripts/restore-verify.sh（恢复核对，需隔离目标库——当前 factory 角色无 CREATEDB，恢复实测待具备权限环境执行）。
- R27：docs/ai-collaboration.md（AI 协作说明，不预填通过）；状态表逐项有实现位置与证据。
- 测试：H2 全量 86/86。

## [0.12.0] - 2026-12-08（R23 审计 / R22 异常上报）

- R23：AuditFilter 统一记录所有写操作（requestId 生成、X-Request-Id 响应头、错误体复用同一 id；主体来自服务端会话；结果 SUCCESS/ERROR）；GET /audit-logs 仅 ADMIN 分页查询（actor/path 过滤）；审计无任何改删路由。
- R22：POST/GET /exceptions——现场员工上报本部门生产任务异常（资源归属服务端校验，跨部门 403；无员工档案 400；M 仅 PRODUCTION_TASK）；异常只读引用资源，不改任何业务数量；现场看本部门、ADMIN 看全部。
- 前端：异常上报页（全员）与审计查询页（仅 ADMIN）+ 路由导航。
- 测试：H2 全量 80/80；真实 PG 实测通过。

## [0.11.0] - 2026-12-04（R16 订单时间线 / R19 订单导出）

### 新增

- R16 订单时间线（A23 口径）：order/TimelineService + `GET /api/v1/orders/{id}/timeline`（登录即可）——事件全部来源于落库记录（订单/采购/到货/生产/质检/包装/发货），每条含操作者/时间/数量；ORDER_COMPLETED 由发货累计 ≥ 订单量推导（前端不可点亮流程，系统无通用 PATCH）；packaging_dispatched/shipping_triggered 无独立时间戳不作独立事件。
- R19 订单导出（A26 口径）：order/OrderExportService（POI poi-ooxml 5.3.0 XSSF）+ `GET /api/v1/orders/export?keyword=&status=`（仅 ADMIN）——筛选/排序与列表一致，真实数据 xlsx（十列，不含成本口径）；现场角色 403。
- 前端订单页：时间线列 + 面板（事件中文对照 lib/status.ts TIMELINE_EVENT_LABELS）；管理员"导出 xlsx"按钮（blob 下载）。
- 测试：TimelineExportIntegrationTest 4 项，全量 69/69 通过（H2）；真实 PG 实测（0035 十一种事件升序齐全；导出合法 xlsx；prod_a 导出 403、时间线 200 可读）。

## [0.10.0] - 2026-12-04（R15 订单利润 + 登录页/会话体验修复）

### 新增

- R15 订单利润（A22 口径）：order/ProfitService——利润 = 销售额 − 采购成本（采购单价格快照）− 生产成本（任务量 × 工艺单价），全程 BigDecimal；销售额为 0 毛利率按 0（防除零）、负利润如实保留不归零。
- 端点 `GET /api/v1/orders/{id}/profit`（仅 ADMIN）：成本口径对现场角色敏感（R08 一致），非 ADMIN 403、未登录 401。
- 前端订单页：利润列 + 利润面板（仅 ADMIN 显示，服务端兜底 403），毛利率以百分比展示。
- 测试：ProfitIntegrationTest 5 项（有成本/无成本/负利润/零销售额毛利率/仅 ADMIN），全量 65/65 通过（H2）；真实 PG A22 数值手算核对（10000−5000−1250=3750、毛利率 0.3750）。

### 修复

- 登录页新增"显示密码"眼睛按钮（输入框右侧内嵌），不再依赖浏览器原生显隐（原行为：点击登录后小眼睛消失需重新输入）。
- 修复登录后右上角不显示用户角标的问题：App.vue 每次路由导航后重新拉取 /auth/me（登录/登出均为前端路由跳转，原先仅挂载时拉取一次）。
- 右上角用户角标改为双语：`username（管理员/生产/质检/物流/包装）`，映射在 lib/status.ts 统一维护。

## [0.9.0] - 2026-12-03（R13 配件库存 / R14 成品库存）

### 新增

- 迁移 V11__r13_r14_inventory：part_inventory（身份=part_id uk）、product_inventory（身份=规范化名称|规格|来源 → product_key uk，避免 NULL 唯一歧义）、inventory_log（两类共用，before/delta/after + 原因 + 操作者）。
- 后端 inventory 模块：手工调整（ADM；delta≠0、原因必填、非负守卫 QUANTITY_INSUFFICIENT）；行级悲观锁防并发丢更新；首次创建依赖 uk 约束 + 冲突重试（TransactionTemplate 独立事务至多 3 次）保证并发首建安全；幂等 op=inventory.adjust 摘要绑定资源与意图（A19），幂等记录与业务同事务。
- 前端库存页（导航"库存"）：配件/成品两张表 + 名称/规格搜索 + 调整表单（确认窗带数量原因）+ 流水表；搜索为包含匹配。
- 测试：InventoryIntegrationTest 5 项（A18/A19 复刻），全量 60/60 通过（H2）；tests/verify-r13.sh 真实环境验证脚本（含 A20 真并发）。

### 实测（真实 PG，2026-12-03，A18/A19/A20）

- A18：+10/-3 → 余 7（before+delta=after）；超量 400 QUANTITY_INSUFFICIENT 且无成功流水；delta=0 与空原因 400；LOG 角色 401/403。
- A19：同键同体重放原流水 ID；同键换 delta 409；同键换资源（成品）409——绑定资源与意图，不只绑定库存类别。
- A20：余 10 两个并发 -7 → 恰好一个 200 一个 400，终值 3，本时段有效流水恰 1 笔；成品新身份两个并发 +1 → 1 个身份、余 2、两笔流水（0→1→2）。
- 搜索：名称包含"伺服"命中演示产品；规范化身份（大小写折叠）唯一。
- 口径核对：库存无业务自动增减流水（包装/发货不写库存）。

## [0.8.0] - 2026-12-02（R10 包装 / R11 发货）

### 新增

- 迁移 V10__r10_r11_packaging_shipping：orders 增 packaging_dispatched / shipping_triggered 标记；package_record、shipment_record（累计式明细）；演示账号 log_a(LOGISTICS)/pack_a(PACKING)/qc_a(QC)（口令与既有种子一致，仅限本地演示）。
- 后端 ship 模块（闸门公式全在服务端，行级悲观锁防并发超量）：POST /orders/{id}/packaging-dispatch（ADM，QC_DONE+放行量>0，订单→PACKING）；POST /orders/{id}/packaging（仅 PACKING，≤可包装剩余，未下发 403）；POST /orders/{id}/shipping-trigger（ADM，包装累计>0，订单→SHIPPING）；POST /orders/{id}/shipments（仅 LOGISTICS，Idempotency-Key 必填，≤min(可发货剩余,应交剩余)，足量→COMPLETED）；GET /orders/{id}/logistics（同一口径汇总）。
- R25 幂等沿用：发货登记 actor+operation+key（shipment.register），同键同体重放原结果（已完成订单最后一笔重试不重复累计）、同键异体 409；幂等命中先于业务守卫。
- 前端物流页（导航"物流"）：闸门余量表 + 按角色显示 下发包装/包装登记/触发发货/发货登记。
- 测试：ShipIntegrationTest 5 项（A14/A15 复刻），全量 55/55 通过（H2）；tests/verify-r10.sh 真实环境验证脚本。

### 实测（真实 PG，2026-12-02，A14/A15 全链路）

- 包装：未下发 403 → 下发 200 订单 PACKING → 重复下发 409 → LOG 登记 403 → pack_a 包装 100 → 再包 1 被 409 拒（累计不变）。
- 发货：未触发 403 → 触发 200 SHIPPING → 发 101 被 409 拒 → 发 100 完成（订单 COMPLETED，放行/包装/发货均 100）→ 同键重试同记录 ID、replayed=true、累计不变 → 完成后新键 1 被 409 拒。
- 数据库：pkg=1、ship=1、order=COMPLETED。

## [0.7.0] - 2026-11-29（R09 质检录入与 PASS 决策）

### 新增

- 迁移 V9__r09_qc：qc_record（一任务一次 uk_qc_record_task；检验/合格/不合格量；decision 仅 PENDING/PASS；released_quantity 放行量；下发/录入/决策三段留痕）。
- 后端质检（R09 M，职责分离）：POST /qc-records（ADM 下发，前提任务 FEEDBACK_DONE，409 重复下发；订单 IN_PRODUCTION→PENDING_QC）；POST /{id}/inspection（仅 QC；恒等式/全合格/超可检量/重复录入守卫；保存 ≠ 放行）；POST /{id}/decision（仅 ADM PASS；未录入 400；重复 PASS 409 不累加；放行量=合格量；订单 PENDING_QC→QC_DONE）。
- 前端 QcPage（导航"质检"）：ADM 下发表单（可选任务=完成反馈且未下发）+ PASS 按钮；QC 录入表单（默认全合格，恒等式前端预校验）。
- 测试：QcIntegrationTest 7 项（A12 复刻），全量 50/50 通过（H2）；tests/verify-r09.sh 真实环境验证脚本。

### 实测（真实 PG，2026-11-29，A12 全流程）

- 下发：未完成反馈 400 TASK_NOT_COMPLETED；下发 200 订单 PENDING_QC；重复下发 409。
- 录入：未录入前决策 400 QC_NOT_RECORDED；恒等式 400；M 部分合格 400 QC_PARTIAL_NOT_SUPPORTED；超可检量 400 QUANTITY_EXCEEDS_TASK；非 QC 403；未下发 409 QC_NOT_DISPATCHED；正常录入后放行量仍 0（保存≠放行）。
- 决策：PASS 200 放行量 100、订单 QC_DONE；重复 PASS 409 QC_ALREADY_DECIDED 且放行量不变；QC 无权决策 403。
- 数据库：qc=1、decision=PASS、released=100、inspected=100。

## [0.6.1] - 2026-11-29（启动脚本整改）

### 变更

- **安全**：移除 `backend/start-dev.ps1`——该脚本曾把数据库口令硬编码入库（且为过期值）；口令回归唯一来源 `.env`（不入库）。git 历史中仍可见旧口令，交付前如需彻底清除需改写历史或更换数据库口令（现口令已更换，风险有限）。
- 新增 bash 一键启动 `backend/start-dev.sh`（从仓库根 `.env` 注入配置，`SERVER_PORT` 默认 8080）；README 启动指引统一为 bash 命令。

## [0.6.0] - 2026-11-29（R07 生产下发与反馈 + R08 单价开关）

### 新增

- 迁移 V8__r07_production：department/employee（R07 前置基础数据：部门唯一编码、员工一账号一档案、员工属于部门）、production_task（一订单一任务 uk_production_task_order、PT 发号器、price_visible 单价开关、状态 CHECK）、production_feedback（正量、操作者留痕），演示种子：DEPT-A/DEPT-B + 生产账号 prod_a/prod_b + 员工档案（口令与种子管理员一致，仅限本地演示）。
- 后端生产（R07 M）：POST /production-tasks（ADM；守卫：采购全部到货否则 400 ORDER_NOT_ARRIVED、一订单一任务 409 PRODUCTION_TASK_EXISTS、部门/员工存在且启用、员工不属于目标部门 400 EMPLOYEE_DEPARTMENT_MISMATCH；成功订单 ARRIVED→IN_PRODUCTION）；POST /{id}/feedback（仅 PRODUCTION 本人部门；行级悲观锁累计 ≤ 任务量 409 QUANTITY_EXCEEDS_TASK；累计满推进 FEEDBACK_DONE）；POST /{id}/price-visibility（仅 ADM，R08）。
- R08 单价开关：ProductionService.priceFor 服务端字段裁剪——ADM 恒可见；PRODUCTION 仅当任务开关开启；LOG/QC/PACK 恒为 null（A02：不靠隐藏按钮授权）。
- 基础数据补齐：POST/GET /departments、/employees（写仅 ADMIN）。
- 前端 ProductionPage：ADM 下发表单（部门→员工级联、单价开关默认关）+ 单价开关切换；PRODUCTION 反馈表单（剩余可反馈提示）；unitPrice 为 null 显示"—"（裁剪在服务端）。
- 测试：ProductionIntegrationTest 10 项（A10 + A02 复刻），全量 43/43 通过（H2）；tests/verify-r07.sh 真实环境验证脚本。

### 实测（真实 PG，2026-11-29，A10 + A02 全流程）

- 下发：未到货 400 ORDER_NOT_ARRIVED；到货后下发 200（订单 IN_PRODUCTION）；同订单再下发 409；员工部门不匹配 400 EMPLOYEE_DEPARTMENT_MISMATCH；PT-20261129-000x 发号正常。
- 反馈：PRO-B 反馈 DEPT-A 任务 403、列表为空、详情 403；PRO-A 反馈 60 → 再 50 → 409 QUANTITY_EXCEEDS_TASK → 再 40 → 累计 100/100 FEEDBACK_DONE；0 量 400；完成后再反馈 409；库中 feedback rows=2（不重复计数）。
- 单价开关：开关关 PRO-A unitPrice=null、LOG 恒 null；ADM 开启后 PRO-A 见 12.5、LOG 仍 null；非 ADM 切换 403。

### 决策

- "采购全部到货"判定口径：订单在下发前状态仍为 PURCHASING，以 purchase_order.status=ARRIVED 为准（state-and-quantity：PURCHASING→IN_PRODUCTION 的必要条件）；订单状态推进 IN_PRODUCTION 由下发动作完成。

## [0.5.0] - 2026-11-29（R05 到货 + R25 幂等入口）

### 新增

- 迁移 V7__r05_arrival：arrival_record（正量 CHECK、操作者留痕、累计受控）+ idempotency_request（actor+operation+key 联合唯一 uk_idempotency、SHA-256 输入摘要、result_id 与业务同事务）。
- 后端到货（R05 M + R25）：POST /arrivals（仅 LOGISTICS；Idempotency-Key 必填；同键同体重放原结果 replayed=true、同键异体 409 IDEMPOTENCY_CONFLICT、进行中 409 IDEMPOTENCY_IN_PROGRESS；采购单行级悲观锁防并发超量；累计达量推进 ARRIVED）；GET /arrivals（按采购单筛选）。
- 前端：采购页内"登记到货"表单——newIdempotencyKey 生成一次业务意图键；网络异常（结果未知）保留同键重试、明确失败换新键。
- 测试：ArrivalIntegrationTest 7 项（复刻 A07：含 JdbcTemplate 造 LOGISTICS/PRODUCTION 测试用户），全量 33/33 通过（H2）。
- 测试辅助：tests/verify-r04.sh、tests/verify-r05.sh 真实环境验证脚本。

### 实测（真实 PG，2026-11-29，A07 全流程）

- 键 K 登记 100 件 → 200（累计 100/100，采购单 ARRIVED）；同键重试两次 → 200 且**原记录 ID 不变**、replayed=true、累计不重复计；同键异体 → 409 IDEMPOTENCY_CONFLICT；PRODUCTION → 403；数量 0/-1 → 400；数据库 arrival=1、idem=1（只计一次）。
- 附带验证：同一幂等键指向不同采购单（不同资源）同样 409——输入摘要绑定资源 ID 生效。

### 修复

- 关键实现坑：JPA 对非自增主键实体 save() 走 merge()（返回托管副本），save 之后再改原对象不会持久化——幂等记录曾因此卡在 IN_PROGRESS；修正为业务守卫通过后一次性以终态写入。

## [0.4.0] - 2026-11-29（R04 采购 + R03 验收）

### 新增

- 迁移 V6__r04_purchase：supplier 表（软删+唯一）、purchase_order 表（一订单一采购单 uk_purchase_order_order、状态机 CHECK、数量/价格约束）、purchase_no 发号器行、演示供应商（幂等 seed）。
- 后端采购（R04 M）：POST /purchase-orders（ADM；守卫：订单存在且未采购否则 409 ORDER_ALREADY_PURCHASED、供应商/配件存在且启用否则 400、数量正整数/单价两位小数）；GET 列表（PO 前缀检索+分页）与详情（404）。状态机 PENDING_ARRIVAL→ARRIVED（R05 推进）。
- 基础数据补 supplier：POST/GET /suppliers（写仅 ADMIN）。
- 前端：PurchasePage（列表+检索+建采购表单，仅显示尚无采购单的订单）；导航加"采购"。
- 测试：PurchaseIntegrationTest 6 项，全量 26/26 通过（H2）。
- 运维：backend/start-dev.ps1 一键启动（含 DB 环境变量）；README 启动命令修正（DB_PASSWORD 必填、PowerShell/Git Bash 双语法）。
- 已知坑记录：H2 不支持 TIMESTAMPTZ 缩写（迁移统一 TIMESTAMP WITH TIME ZONE）；新测试类必须 @ActiveProfiles("test")，否则连上真实 PG 报 SCRAM 错。

### 实测（真实 PG，2026-11-29）

- V6 迁移自动执行；建采购 200（PO-20261129-0002，成本快照 880.25×90=79222.50 正确）；同订单重复建采购 409；非法数量 400；列表 2 条；前端 5173 可访问。R03 由用户浏览器验收通过（已验收）。

## [0.3.0] - 2026-11-06（R03 纵向链路）

### 新增

- 迁移 V3__r02_base_data（customer/part 表，软删除+唯一约束）、V4__demo_data（受控演示数据：1 客户 2 产品，幂等）、V5__r03_orders（orders 表含状态机 CHECK/数量价格约束/唯一展示号 + sequence_counter 发号器）。
- 后端基础数据（R02 最小）：customers/parts 创建与列表（写仅 ADMIN，读登录即可，重名/重号 409）。
- 后端订单（R03 M）：POST /orders（ADM；服务端守卫：数量正整数/单价非负两位小数/交期必填合法/客户产品存在且启用，400 统一 VALIDATION_FAILED）；GET /orders（展示号前缀检索+分页，createdAt DESC）；GET /orders/{id}（404）。唯一展示号 `SO-yyyymmdd-xxxx` 经 sequence_counter 行级悲观锁（SELECT FOR UPDATE）串行发号。
- 后端通用：RoleGuard（会话角色守卫 403）；ApiException 统一错误。
- 前端：OrdersPage（列表+检索+建单表单，主数据下拉，错误三态）；导航加"订单"。
- 测试：OrderIntegrationTest 10 项（守卫/唯一号/检索/详情 404），全量 20/20 通过。
- README：JDK 交付基线明确为 17/21 LTS（本机验证环境 27，编译目标 17）。

### 实测（真实 PG，2026-11-06）

- V3–V5 迁移自动执行；演示主数据就位；连续建单展示号 SO-20261106-0001/0002 递增；金额快照 1250.50×100=125050.00；非法数量 400；列表检索正常；前端 5173 经代理访问订单列表 200。

## [0.2.0] - 2026-11-05（T1.1 认证）

### 新增

- 迁移 V2__auth_seed：种子管理员 `admin`（BCrypt cost=10；初始口令 Admin@2026!，仅限本地开发/演示，首次登录后应更换——生产不存在默认口令）。
- 后端 auth 模块：POST /auth/login（HttpOnly 会话、恒定时间校验抹平账号存在性、会话固定防护）、POST /auth/logout（撤销会话）、GET /auth/me（返回服务端下发的主体与角色）；SessionAuthFilter 对 /api/v1/** 统一 401（公开端点除外）；ApiException + 统一错误处理。
- 依赖：spring-security-crypto（仅 BCrypt；不引入 Spring Security 全套过滤链）。
- 前端：登录页真实实现（凭证错误/输入校验/网络中断"结果未知"三态）；应用头显示当前用户与登出。
- 测试：AuthIntegrationTest 7 项（H2 隔离），全量 10/10 通过；真实 PG 全流程 7 步实测通过（2026-11-05）。

### 变更

- 未知路径（含根路径 /）由 500 改为 404 NOT_FOUND。

### 已知限制

- 会话为内存 Session：后端重启后所有用户需重新登录（M 范围可接受）。
- 初始管理员口令为种子值，交付说明中已注明；不得用于任何真实环境。

## [0.1.0] - 2026-11-05（骨架）

### 新增

- 后端：Spring Boot 4.1.2 骨架（start.spring.io 生成），健康检查 `GET /api/v1/health` 与就绪探测 `GET /api/v1/ready`（探测数据库，不可用返回 503）。
- 后端：统一错误响应格式（code/message/requestId），不泄露内部细节。
- 后端：Flyway 基线迁移 `V1__baseline.sql`（admin_user 表），`ddl-auto=validate`。
- 后端：H2 内存库集成测试（test profile），3 个冒烟测试通过。
- 前端：Vue 3 + Vite + TypeScript 骨架；状态页演示四态；登录页占位（明确标注未实现）。
- 前端：API 客户端统一错误映射，含"结果未知"（网络中断）语义与幂等键 Header 约定。
- 文档：PRD、AGENTS、CONSTRAINTS、docs/（架构/API/数据/状态数量/权限/功能状态/运维/追溯/ADR-0001）、tasks/plan、tasks/todo、tests/README。

### 决策

- 技术栈定案：Vue 3 + Spring Boot 4.1.2 + PostgreSQL（ADR-0001）。
- 集成测试现阶段用 H2（PostgreSQL 兼容模式）；并发/事务专项必须在真实 PostgreSQL 隔离库重做，未做前不标通过。

### 变更（2026-11-05 补记：T0.1 完成）

- 本机安装 PostgreSQL 18.6（服务 postgresql-x64-18，端口 5432，scram-sha-256）；建 factory 用户与 factory_dev / factory_test 两库，连接验证通过。
- 后端以真实 PG 启动实测：Flyway V1 迁移在 factory_dev 生效；/health 200、/ready 200 {"database":"UP"}。证据登记于 docs/operations.md 第 2 节与 tasks/todo.md T0.1。
- 环境坑记录：沙箱向子进程注入 SERVER_PORT（63670 被占），启动后端须显式传 SERVER_PORT=8080；curl 探测须绕过系统代理（--noproxy '*'），否则 502 为代理假象。

### 修复（2026-11-05 下午）

- 后端：不存在的路径（含根路径 /）此前落入 500 兜底，现统一返回 404 `NOT_FOUND`（GlobalExceptionHandler 增加 NoResourceFoundException 处理）。回归测试 3/3 通过。
- 环境：PostgreSQL 18.6 通过 Stack Builder 更新后 Windows 服务注册丢失（14:40 左右服务被停止且注销，数据目录完好）。以管理员权限执行 `pg_ctl register -N postgresql-x64-18 -U "NT AUTHORITY\NetworkService" -D "C:\Program Files\PostgreSQL\18\data"` 重新注册服务并 `net start` 恢复；数据无损失。教训：更新 PG 后必须确认服务仍在（`Get-Service postgresql-x64-18`），更新前先备份数据目录。

### 已知限制

- 本机尚未安装 PostgreSQL，运行库链路未实测。
- 无认证与业务功能（R01 起步中）。
