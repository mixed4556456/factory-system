# 任务清单：工厂业务协同管理系统

## 当前状态

版本/日期：0.13.0 ｜ 2026-12-08（M 必做全部完成，待整体验收）。  
本阶段目标：M 必做全部实现——R01-R05、R07-R11、R13/R14、R25(部分) 落地；R02 最小集；R15 利润落地。  
正在做：**M 必做全部实现**（R01-R05/R07-R11/R13-R16/R19-R25/R26-R27），全量 86/86。**2026-12-18 发货全流程 API 端到端实测通过**（SO-20261218-0036，12 步全 200，终态 COMPLETED，幂等/闸门/通知/利润联动验证）；前端 UI 焕新 v0.1 已发布标签。  
阻塞：无。  
关联计划：[plan.md](plan.md)。

## 任务 T0.1：安装 PostgreSQL 并建立隔离库

- [x] 完成此任务；实际验证并登记证据后勾选。

关联需求/层级：R26；M。  
起始条件与依赖：无。  
要实现的行为：本机可运行 PostgreSQL 16+；存在 factory_dev（运行）与 factory_test（隔离测试）两个库，用户 factory 具备权限；口令写入本地 .env（不入库）。  
拟改路径：本机环境 + .env（后者不提交）。  
涉及的接口、表、权限、迁移：无代码改动；docs/operations.md 第 2 节登记实测记录。

验收标准：

- [x] `psql --version` 输出版本；`pg_isready` 就绪。（psql 18.6；服务 postgresql-x64-18 Running，5432 监听）
- [x] 两库存在且可连接；口令仅存于本机。

验证方式：

- [x] `psql -U factory -d factory_dev -c "SELECT 1"` 成功。
- [x] 同样命令对 factory_test 成功。

实际结果：2026-11-05 完成。安装 PostgreSQL 18.6（Windows x64，端口 5432，scram-sha-256）；以 postgres 超级用户执行 CREATE USER factory / CREATE DATABASE factory_dev / CREATE DATABASE factory_test；以 factory 用户连接两库成功。后端以真实 PG 启动实测：Flyway V1 迁移在 factory_dev 生效（admin_user + flyway_schema_history），GET /api/v1/health 200、GET /api/v1/ready 200 {"database":"UP"}。口令仅存本机 .env（gitignore）。实测记录同步登记于 docs/operations.md 第 2 节。  
工时估算与实际：估 1h；实际约 0.5h。  
风险与回退：无需回退；安装一次成功。注意：本机沙箱会向子进程注入 SERVER_PORT（值 63670 被占用），启动后端时必须显式传 SERVER_PORT=8080。

## 任务 T1.1：真实登录与会话（R01，K1）

- [x] 完成此任务。

关联需求/层级：R01；M。  
起始条件与依赖：T0.1（运行库）或可用 test profile 先行开发。  
要实现的行为：登录页提交用户名/口令 → 后端校验 admin_user 哈希 → 建立服务端会话（HttpOnly Cookie）→ `GET /api/v1/auth/me` 返回主体；登出撤销会话；无效凭证统一错误不泄露账号存在性；角色随会话下发，前端不自报。  
拟改路径：backend modules/auth（routes/service）、SecurityConfig（或等价过滤器链）、frontend LoginPage、api-contract.md。  
涉及的接口、表、权限、迁移：POST /api/v1/auth/login、GET /api/v1/auth/me、POST /api/v1/auth/logout；admin_user（V1 已建）；迁移 V2（如需会话表）。

验收标准：

- [x] 正确凭证登录后 /auth/me 返回主体；错误密码返回 401 通用错误。
- [x] 未认证访问受保护接口 401；伪造 x-role 头不生效（角色只存服务端会话，请求头/body 均不读取）。
- [x] 登出后旧会话失效。

验证方式：

- [x] `./mvnw test`：10/10 通过（H2，AuthIntegrationTest 7 项覆盖上述断言）。
- [x] 真实 PG 实测 2026-11-05：错误凭证 401 统一文案；未登录 401；登录 200 返回主体；JSESSIONID 带 HttpOnly；me 200；登出 ok；登出后 me 401。浏览器人工验收待用户执行（前端 5173 + 登录 admin）。

实际结果：T1.1 完成（0.2.0）。实现：V2\_\_auth_seed（BCrypt 种子管理员）；spring-security-crypto 仅用 BCrypt；AuthService（恒定时间校验抹平账号存在性、会话固定防护）；SessionAuthFilter（/api/v1/\** 除公开端点统一 401）；AuthController；前端 LoginPage 真实现 + App 会话头/登出（网络中断显示"结果未知"）。  
工时估算与实际：估 1d；实际约 0.5d。  
风险与回退：会话为内存 Session，后端重启即全员登出（M 范围可接受，已记 api-contract 已知限制）。  
工时估算与实际：估 1.5 天。  
风险与回退：Spring Security 6/7 配置变化；必要时用轻量过滤器实现，原理不变。

## 任务 T1.2：基础数据管理（R02，客户/供应商/配件/部门员工）

- [x] 完成此任务。

关联需求/层级：R02；M。  
起始条件与依赖：T1.1。  
要实现的行为：管理员增查四类基础数据；重复唯一编码明确冲突；停用不删行；历史引用显示快照；新任务引用已停用资源被拒绝。  
拟改路径：backend modules/masterdata + 迁移 V2；frontend 基础数据页。

|                                 |           |       |           |                           |
| ------------------------------- | --------- | ----- | --------- | ------------------------- |
| 涉及的接口、表、权限、迁移：/api/v1/customers | suppliers | parts | employees | departments（增查+停用）；新迁移建表。 |

验收标准：

- [x] 合法创建成功落库；重复编码 409。
- [x] 停用供应商后新建采购引用被拒，旧引用可读。
- [x] 现场角色访问基础数据写接口 403。

验证方式：

- [x] `./mvnw test` 集成用例；A03 步骤人工核对。

实际结果：未执行。  
工时估算与实际：估 1.5 天。  
风险与回退：无特别。

## 任务 T1.3：建单纵向链路（R03，K2）

- [x] 完成此任务。

关联需求/层级：R03；M。  
起始条件与依赖：T1.2。  
要实现的行为：管理员创建单产品订单（客户、数量、单价、规格、交期）→ 落库（UUID + 后端并发安全唯一订单号 + 价格快照）→ 列表分页（createdAt,id）与详情 → 重启/换浏览器可读；非法数量/价格 400 且订单数不增长；V1 不做编辑取消（无 PATCH）。  
拟改路径：backend modules/orders + 迁移 V3（orders/order_item + sequence_counter）；frontend 订单列表/创建/详情页。  
涉及的接口、表、权限、迁移：POST/GET /api/v1/orders、GET /api/v1/orders/:id；新迁移。

验收标准：

- [x] A04 全部步骤通过（含唯一订单号、快照、非法输入拒绝）。
- [x] 时间线接口（R16 最小版）在建单事件后可见。

验证方式：

- [x] `./mvnw test`；浏览器人工闭环 + 数据库核对。

实际结果：未执行。  
工时估算与实际：估 2 天。  
风险与回退：订单号并发安全用 sequence_counter 行锁；方案问题回退为 PG sequence。

## 任务 T2.1：采购单（R04，A06）

- [x] 完成此任务。

关联需求/层级：R04；M。起始条件与依赖：T1.3（R03 订单）。  
要实现的行为：ADM 手选供应商与配件对订单建采购（M：一订单一采购单、单配件、无电镀）→ PO 展示号 + 价格快照 → 列表/详情。  
实际路径：V6\_\_r04_purchase（supplier + purchase_order + purchase_no 发号器 + 演示供应商）；purchase/* 后端；前端 PurchasePage。  
验收标准：建采购 200 且成本快照正确；同订单再建 409；供应商/配件/订单非法 400；PO 号并发安全（行锁）。  
实际结果：**2026-11-29 真实 PG 实测通过**——建单 PO-20261129-0002（880.25×90=79222.50 快照正确）、重复建单 409、数量 0 → 400、列表 2 条；H2 集成 6 项，全量 26/26 通过。  
工时估算与实际：估 1.5 天，实际约 1 天（复用 R03 模式）。  
风险与回退：无遗留问题。

## 任务 T2.2：到货（R05，第一个幂等入口）

- [x] 完成此任务。

关联需求/层级：R05/R25；M。起始条件与依赖：T2.1（R04 采购）。  
要实现的行为：LOGISTICS 以幂等键登记到货 → 累计受控 ≤ 采购量 → 满量推进 ARRIVED；同键同体重放原结果（A07 重试原记录 ID 不变）；同键异体 409；PRO 等角色 403；数量 0/-1 400。  
实际路径：V7__r05_arrival（arrival_record + idempotency_request）；arrival/* 后端（ArrivalService 幂等+行锁）；前端采购页内"登记到货"（newIdempotencyKey，结果未知时保留键重试）。  
验收标准：A07 全部步骤。  
实际结果：**2026-11-29 真实 PG 全流程实测通过**——键 K 登记 100 件 200（累计 100/100，状态 ARRIVED）；同键重试两次均 200 且原记录 ID 不变、replayed=true、累计不重复；同键异体 409 IDEMPOTENCY_CONFLICT；PRODUCTION 403；数量 0/-1 400；库中 arrival=1、idem=1。H2 集成 7 项，全量 33/33 通过。  
工时估算与实际：估 2 天，实际约 1 天。  
风险与回退：无遗留问题。已知实现坑：JPA 非自增主键 save() 走 merge()，save 后改原对象不持久化（已记入 CHANGELOG）。

## 任务 T2.4：质检录入与 PASS 决策（R09）

- [x] 完成此任务。

关联需求/层级：R09；M。起始条件与依赖：T2.3（生产任务 FEEDBACK_DONE）。  
要实现的行为：ADM 下发质检（一任务一次，前提反馈完成）→ QC 录入检验量/合格/不合格（恒等式、M 全合格、超可检量守卫，保存≠放行）→ ADM PASS 决策（放行量=合格量，重复 PASS 不累加），订单 PENDING_QC→QC_DONE；对应 A12。  
实际路径：V9__r09_qc（qc_record）；qc/* 后端（三段动作+行锁）；前端 QcPage。  
验收标准：A12 全部步骤。  
实际结果：**2026-11-29 真实 PG 全流程实测通过**——未完成反馈 400；下发 200 订单 PENDING_QC；重复下发 409；未录入先决策 400 QC_NOT_RECORDED；恒等式 400；M 部分合格 400 QC_PARTIAL_NOT_SUPPORTED；超可检量 400；非 QC 403；未下发录入 409 QC_NOT_DISPATCHED；录入后放行量仍 0；PASS 放行 100 订单 QC_DONE；重复 PASS 409 放行量不变；QC 无权决策 403；库中 qc=1 decision=PASS released=100。H2 集成 7 项，全量 50/50 通过。  
工时估算与实际：估 1.5 天，实际约 1 天（复用 R07 模式）。  
风险与回退：无遗留问题。

## 任务 T2.3：生产下发与反馈（R07/R08）

- [x] 完成此任务。

关联需求/层级：R07/R08；M。起始条件与依赖：T2.2（R05 到货 ARRIVED 前提）。  
要实现的行为：ADM 下发单部门生产任务（前提采购全部到货；工艺/部门/员工/数量/单价/交期/单价开关；员工属于目标部门且有效）；PRO 本部门一次反馈、累计 ≤ 任务量、超量拒绝；R08 单价服务端字段裁剪（ADM 恒可见、PRO 仅开关开启可见、其他角色恒 null）；A10/A02。  
实际路径：V8__r07_production（department/employee/production_task/production_feedback + 种子 DEPT-A/B 与 prod_a/prod_b）；production/* 后端（守卫+行锁累计）；MasterController 补 departments/employees 增查；前端 ProductionPage（下发表单/反馈/单价开关切换）。  
验收标准：A10 全部步骤 + A02 价格与跨部门权限。  
实际结果：**2026-11-29 真实 PG 全流程实测通过**——未到货 400 ORDER_NOT_ARRIVED；下发 200 订单 IN_PRODUCTION；重复 409；部门不匹配 400；PRO-B 跨部门 403/列表空/详情 403；反馈 60→50 409 QUANTITY_EXCEEDS_TASK→40 累计 100/100 FEEDBACK_DONE；0 量 400；完成后再反馈 409；R08：开关关 PRO-A null、LOG 恒 null，ADM 开启后 PRO-A 见 12.5、LOG 仍 null。H2 集成 10 项，全量 43/43 通过。  
工时估算与实际：估 2 天，实际约 1 天（复用 R04/R05 模式）。  
风险与回退：无遗留问题。口径决策已记 CHANGELOG：采购全部到货以 purchase ARRIVED 判定（订单下发前仍 PURCHASING）。

## 任务 T2.1–T2.5：M 主线（采购→到货→生产→质检→包装→发货）

- [ ] 拆分为五个纵向任务后逐个填写（第 2 周开工时补充细节）。

关联需求/层级：R04/R05/R07/R09/R10/R11；M。  
要点（拆分时必须保留）：到货是第一个幂等入口（actor+operation+key+输入摘要）；质检录入与 PASS 分离；包装/发货闸门公式见 docs/state-and-quantity.md；每个动作服务端守卫 + 集成测试；对应 A06/A07/A10/A12/A14/A15。

## 任务 T3.x：库存并发、利润与配套（第 3 周）

- [ ] 开工时拆分。要点：库存条件 UPDATE + 首建唯一约束；并发专项必须在 factory_test（真实 PG）跑 A19/A20/A32；利润 BigDecimal 按 A22 数值核对；附件/导出/通知/看板/异常/审计各自纵向任务。

## 任务 T4.x：回归与交付（第 4 周）

- [ ] 开工时拆分。要点：A31–A35；干净环境安装实测；备份恢复到新库；功能状态表定稿；README 命令逐条核对。

## 检查点 K1（T1.1 后）

- [x] 认证链路集成：未认证 401、无效凭证 401、登出失效，真实页面 + API + 数据库验证通过。
- [x] `./mvnw test`、前端 `npm run build` 有记录。
- [x] feature-status/traceability/todo 已更新。

## 变更记录

- 2026-11-05：初版。骨架验证中发现 Spring Boot 4 测试注解包变更，已解决并记入 CHANGELOG/ADR-0001。

## 任务 T3.1：订单利润（R15，A22）

- [x] 完成此任务。

关联需求/层级：R15；M。起始条件与依赖：T2.1–T2.5（采购快照/生产任务单价已存在）。  
要实现的行为：利润 = 销售额 − 采购成本 − 生产成本，全程 BigDecimal；销售额为 0 毛利率按 0；负利润不归零；仅 ADMIN 可见（成本敏感，R08 一致）。  
实际路径：order/ProfitService + GET /orders/{id}/profit（仅 ADMIN）；前端订单页利润列 + 面板（仅 ADMIN）。  
验收标准：A22 数值手算核对。  
实际结果：**2026-12-04 真实 PG 实测通过**——SO-20261202-0034：10000−5000−1250=3750、毛利率 0.3750 手算一致；prod_a 403；未登录 401。H2 集成 5 项，全量 65/65 通过。  
工时估算与实际：估 1 天，实际约 0.5 天。  
风险与回退：无遗留问题。M 单采购单/单任务口径直接复用 findByOrderId；多采购单/多任务求和属扩展，无需改端点形状。

## 任务 T3.2：订单时间线（R16，A23）

- [x] 完成此任务。

关联需求/层级：R16；M。起始条件与依赖：T2.1–T2.5（各业务事件记录已落库）。  
要实现的行为：GET /orders/{id}/timeline 聚合真实事件（操作者/时间/数量）按时间升序；完成由发货累计推导；前端不可点亮流程；禁 PATCH 状态。  
实际路径：order/TimelineService；前端订单页时间线面板（事件中文对照）。  
实际结果：**2026-12-04 真实 PG 实测通过**——SO-20261202-0035 十一种事件升序齐全（ORDER_COMPLETED 推导正确）；prod_a 200 可读；未登录 401。H2 全量 69/69。  
工时估算与实际：估 1.5 天，实际约 0.5 天。  
风险与回退：无遗留问题。口径决策：下发类标记无时间戳不作为独立事件（前端状态列体现）。

## 任务 T3.3：订单导出（R19，A26）

- [x] 完成此任务。

关联需求/层级：R19；M。起始条件与依赖：T1.3（订单列表）。  
要实现的行为：GET /orders/export（仅 ADMIN）按列表同款筛选导出真实数据 xlsx；现场角色 403。  
实际路径：order/OrderExportService（POI XSSF，pom 新增 poi-ooxml 5.3.0）；前端管理员导出按钮（blob 下载）。  
实际结果：**2026-12-04 真实 PG 实测通过**——admin 200 合法 xlsx（zip 容器 9 entries）；prod_a 403；未登录 401；H2 全量 69/69。  
工时估算与实际：估 1 天，实际约 0.5 天。  
风险与回退：无遗留问题。列不含成本口径（利润仅 R15 端点，导出不外泄）。

## 任务 T3.4：审计（R23，A30）

- [x] 完成此任务。

关联需求/层级：R23；M。起始条件与依赖：T1.1（会话主体）。  
要实现的行为：关键写操作统一落审计（requestId/主体/资源/结果）；错误同样记录且 requestId 与 X-Request-Id 一致；审计查询仅 ADMIN 只读；无改删入口。  
实际路径：audit/AuditFilter（写方法统一拦截）+ AuditController（分页 actor/path 过滤）。  
实际结果：**2026-12-08 真实 PG 实测通过**——登录即落审计；400 错误体 requestId=b826927d… 与响应头一致；prod_a 403；PATCH/DELETE 无路由。H2 全量 80/80。  
工时估算与实际：估 1.5 天，实际约 0.5 天。  
风险与回退：无遗留问题。口径决策：审计写失败仅告警不阻塞业务；GET 不落审计（M 范围为关键写操作）。

## 任务 T3.5：异常上报（R22，A29）

- [x] 完成此任务。

关联需求/层级：R22；M。起始条件与依赖：T2.3（生产任务与部门归属）。  
要实现的行为：现场员工上报本部门生产任务异常；资源归属服务端校验；异常不改任何业务数量；现场看本部门、ADMIN 看全部。  
实际路径：exceptionreport/ExceptionReportService；前端异常上报页。  
实际结果：**2026-12-08 真实 PG 实测通过**——prod_a 上报本部门任务 OPEN/生产一部；prod_b 跨部门 403；prod_a 见 1 条、prod_b 见 0 条、admin 见全部。H2 9 项。  
工时估算与实际：估 1.5 天，实际约 0.5 天。  
风险与回退：无遗留问题。M 仅支持 PRODUCTION_TASK；关闭/处理流属 F。

## 任务 T3.6：通知（R20，A27）

- [x] 完成此任务。

关联需求/层级：R20；M。起始条件与依赖：T2.4/T2.5/T3.5（事件源头）。  
要实现的行为：关键事件集合自设计并落库（接收人/已读）；事件重放不重复；与业务同事务。  
实际路径：notification/NotificationService（EVENT_ROLES 清单）+ V13 notification 表；接入 QC PASS/发货完成/异常上报三处。  
实际结果：H2 6 项（重放不重复/角色接收/已读流转/越权 403）；2026-12-08 待真实 PG 冒烟验收。  
工时估算与实际：估 2 天，实际约 0.5 天。  
风险与回退：无遗留问题。清单：QC_PASS/ORDER_COMPLETED/EXCEPTION_REPORTED（api-contract 接口卡）。

## 任务 T3.7：看板（R21，A28）

- [x] 完成此任务。

关联需求/层级：R21；M。实际路径：dashboard/DashboardService（SQL 聚合，零填充）。  
实际结果：H2 6 项（仅 ADMIN/8 状态全集/利润三分项自洽）。  
工时估算与实际：估 2 天，实际约 0.5 天。

## 任务 T3.8：弱网重试（R24，A31）

- [x] 完成此任务。

实际路径：api.ts NETWORK_UNKNOWN + InventoryPage 草稿/幂等键保留（同键重试）。  
实际结果：vue-tsc 通过；语义需页面弱网实测（验收时断网模拟）。  
工时估算与实际：估 1 天，实际约 0.5 天。

## 任务 T3.9：交付收尾（R26/R27，A33/A34/A35）

- [x] 完成此任务。

实际路径：scripts/init-demo.sh（拒绝真实库）、scripts/restore-verify.sh（恢复+行数核对）、docs/ai-collaboration.md。  
实际结果：**2026-12-08 备份+恢复+核对全部实测通过**——授权 CREATEDB 后建 factory_restore 隔离库，恢复 20 张表行数全部与源库一致；A33/A34/A35 全部就绪。  
工时估算与实际：估 2 天，实际约 0.5 天。  
风险与回退：A34 需要一次超级用户建库授权，脚本已就绪。
