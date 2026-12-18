# 功能状态表

更新时间：2026-12-08 ｜ 版本：0.13.0（R20/R21/R24 + R26/R27 交付收尾）（R16 时间线 / R19 导出）  
状态取值：已验收 / 已实现待验收 / 部分实现 / 未实现 / 不适用（须有依据）。M 逐项必填；F 先写是否选做。**未执行验收不写通过。**

## M 必做（R01–R27）

| 需求         | 状态            | 实现位置                                                                                              | 验收与版本                                                                              | 限制                                  |
| ---------- | ------------- | ------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------- | ----------------------------------- |
| R01 身份     | 已验收<br />     | backend auth 模块（AuthService/SessionAuthFilter/AuthController）+ V2 迁移种子；frontend LoginPage/App 会话头 | 集成测试 7/7（H2）；真实 PG 全流程 7 步实测通过（登录/错误凭证/未登录 401/me/HttpOnly Cookie/登出撤销），2026-11-05 | 角色共 5 类；会话为内存 Session（重启即失效，见已知问题）  |
| R02 基础数据   | 部分实现（四类齐，部门/员工随 T2.3 落地） | customers/parts/suppliers/departments/employees（MasterController，V3/V4/V6/V8 迁移）+ 种子部门与生产账号 | H2 集成测试通过；真实 PG 2026-11-06 / 2026-11-29 实测                                             | 停用入口待 F/R02 精化                       |
| R03 业务订单   | **已验收**（用户 2026-11-06 浏览器确认） | orders（V5 迁移+OrderService，唯一展示号悲观锁发号）；前端 OrdersPage                               | H2 集成 10 项通过；真实 PG 建单/检索/守卫 2026-11-06 实测                            | M 单产品；多明细属 F |
| R04 采购     | **已验收**（用户 2026-11-29 浏览器确认） | purchase_order（V6 迁移+PurchaseOrderService，一单一采购单 uk 约束+PO 发号器）；supplier 基础数据；前端 PurchasePage | H2 集成 6 项通过；真实 PG 2026-11-29 实测（建单 200/重复 409/守卫 400/成本快照 79222.50 正确） | M 无电镀、单配件；多配件属 F |
| R05 到货     | **已验收**（用户 2026-11-29 浏览器确认） | arrivals（V7 迁移：arrival_record + idempotency_request actor+operation+key 联合唯一）；前端采购页内登记到货（幂等键重试复用） | H2 集成 7 项通过；真实 PG 2026-11-29 A07 全流程实测（同键重试原记录 ID 不变/异体 409/PRO 403/0 与 -1 400/库中仅 1 条） | M 一次有效到货；部分到货多批次属 F（接口已兼容累计） |
| R06 电镀     | 不适用（M 明确不启用）  | 前端规划页面需标明"未启用"                                                                                    | —                                                                                  | F 未选做                               |
| R07 生产     | **已验收**（用户 2026-12-02 确认）     | production（V8 迁移：department/employee/production_task/production_feedback；ProductionService 下发守卫=采购全部到货、员工属于目标部门、一订单一任务 uk；反馈行锁累计 ≤ 任务量）；前端 ProductionPage | H2 集成 10 项通过；真实 PG 2026-11-29 A10+A02 实测（下发 200 订单推进 IN_PRODUCTION/重复 409/未到货 400/部门不匹配 400/跨部门反馈 403/累计 60+50→409→40 满推进 FEEDBACK_DONE/0 量 400） | M 单部门任务、一订单一任务；多部门流转/分批反馈属 F |
| R08 单价开关   | 已实现待验收     | production_task.price_visible 字段 + POST /production-tasks/{id}/price-visibility（仅 ADM）；ProductionService.priceFor 服务端字段裁剪 | 真实 PG 2026-11-29 实测：开关关 PRO-A unitPrice=null、LOG 恒 null；ADM 开启后 PRO-A 见 12.5、LOG 仍 null；非 ADM 切换 403 | 裁剪在服务端响应层，前端仅展示 null |
| R09 质检     | **已验收**（用户 2026-12-02 确认）     | qc（V9 迁移：qc_record 一任务一次 uk；QcService 三段动作：ADM 下发 → QC 录入 → ADM PASS，行锁守卫）；前端 QcPage（下发表单/录入表单/PASS 按钮） | H2 集成 7 项通过；真实 PG 2026-11-29 A12 实测（下发 200 订单 PENDING_QC/重复 409/未完成反馈 400/恒等式 400/M 部分合格 400/超可检量 400/未录入先决策 400/未下发录入 409/录入后放行量仍 0/PASS 放行 100 订单 QC_DONE/重复 PASS 409 不累加/QC 无权决策 403） | M 仅全合格 PASS；部分合格/返工/报废/阈值属 F |
| R10 包装     | 已实现待验收     | orders 增 packaging_dispatched 标记（V10）+ package_record 累计式；POST /orders/{id}/packaging-dispatch（ADM）与 /packaging（PACKING）；前端物流页 | H2 集成 5 项通过；真实 PG 2026-12-02 A14 实测（未下发 403/重复下发 409/超放行 409 累计不变/未放行量不增加可包装量） | M 一次包装；分批属 F（接口已兼容累计） |
| R11 发货     | 已实现待验收     | orders 增 shipping_triggered 标记（V10）+ shipment_record；POST /orders/{id}/shipping-trigger（ADM）与 /shipments（LOGISTICS，幂等键必填）；前端物流页 | H2 集成 5 项通过；真实 PG 2026-12-02 A15 实测（未触发 403/发 101 拒 409/发 100 完成/同键重试同 ID 累计不变/已完成新键 409） | M 一次发货足量完成；分批/多产品属 F |
| R12 撤销修正   | 部分实现（拒绝路径属 M） | 规划：撤销类请求明确拒绝                                                                                      | —                                                                                  | F 撤销未选做                             |
| R13 配件库存  | 已实现待验收    | part_inventory（身份=part_id uk，首建并发安全）+ inventory_log 流水；POST /inventory/parts/{partId}/adjust（ADM，幂等键）；GET /inventory/parts?keyword= 搜索；前端库存页 | H2 集成 5 项通过；真实 PG 2026-12-03 A18/A19/A20 实测（+10/-3 守卫/超量 400/delta0 与空原因 400/幂等同键重放与异体 409/并发 -7 一成一败终值 3 一笔流水） | 来源关联/多采购剩余入库属 F |
| R14 成品库存  | 已实现待验收    | product_inventory（身份=规范化名称+规格+来源 → product_key uk）+ 流水共用；POST /inventory/products/adjust（ADM）；GET /inventory/products?keyword= | H2 集成通过；真实 PG 2026-12-03 实测（规范化身份唯一/首建并发两次 +1 → 1 身份余 2 两笔流水/包装发货无自动库存变动） | 超产手工转库/来源余量校验属 F（A21） |
| R15 利润     | 已实现待验收     | ProfitService（order 模块）：GET /orders/{id}/profit（仅 ADMIN，成本口径不外泄 R08 一致）；利润=销售额−采购成本（采购单价格快照）−生产成本（任务量×工艺单价），全程 BigDecimal；销售额为 0 毛利率按 0、负利润不归零；前端订单页利润列+面板（仅 ADMIN） | H2 集成 5 项通过；真实 PG 2026-12-04 A22 实测（SO-20261202-0034：10000−5000−1250=3750、毛利率 0.3750 手算一致；prod_a 403） | M 单采购单/单任务口径；看板利润汇总属 R21 |
| R16 时间线与状态 | 已实现待验收     | TimelineService：GET /orders/{id}/timeline（登录即可）——事件全部来源落库记录（订单/采购/到货/生产/质检/包装/发货，操作者/时间/数量），完成由发货累计推导；系统无通用 PATCH、前端无点亮入口；前端订单页时间线面板（中文事件对照） | H2 集成 2 项；真实 PG 2026-12-04 实测（SO-20261202-0035 十一种事件升序齐全、ORDER_COMPLETED 推导；prod_a 200 可读） | M 口径；包装/发货下发标记无时间戳不作为独立事件（状态列体现） |
| R17 附件     | 已实现待验收（2026-12-19） | attachment（V16 迁移：order_attachment 内容落库 BYTEA 随库备份）；POST /orders/{id}/attachments（仅 ADMIN，仅 PDF ≤5MB）；GET 列表/下载（登录即可，A24 文件级鉴权）；前端订单行"附件"弹窗（上传失败可重试） | H2 集成 5 项通过（上传下载回环/类型/超限/匿名 401/缺订单 404/现场角色下载 200 上传 403）；真实 PG 待验收 | M 一类允许文件（PDF）；多类型/软删除属 F |
| R18 导入     | 不适用（M 允许不提供）  | —                                                                                                 | —                                                                                  | 用受控页面维护基础数据                         |
| R19 导出     | 已实现待验收     | OrderExportService（POI XSSF）：GET /orders/export?keyword=&status=（仅 ADMIN）——与列表同筛选/排序，真实数据 xlsx（展示号/客户/产品/数量/单价/金额/交期/状态/规格/备注），列不含成本口径 | H2 集成 2 项；真实 PG 2026-12-04 实测（admin 200 合法 xlsx；prod_a 403；未登录 401） | 多格式/附件导出属 F |
| R20 通知     | 已实现（M 范围）      | QC_PASS/ORDER_COMPLETED/EXCEPTION_REPORTED 三类事件落库（接收角色/已读）；dedup_key 重放去重 | notification/NotificationService + Controller                                           | H2 6 项；真实 PG 冒烟待验收               |
| R21 看板     | 已实现（M 范围）      | GET /dashboard 仅 ADMIN：状态计数（8 状态零填充）/生产进度/利润汇总（口径同 R15）                       | dashboard/DashboardService                                                               | H2 6 项；真实 PG 冒烟待验收               |
| R22 异常上报   | 已实现（M 范围）      | POST/GET /exceptions（员工档案+本部门资源校验；只读引用不改业务数量）                                                          | exceptionreport/ExceptionReportService                                                | H2 9 项；真实 PG 实测（上报/跨部门403/列表范围）              |
| R23 审计     | 已实现（M 范围）      | AuditFilter 统一记录写操作（requestId/主体/资源/结果）；GET /audit-logs 仅 ADMIN；无改删入口                                              | audit/AuditFilter + AuditController                                                   | H2 9 项；真实 PG 实测（X-Request-Id 一致/prod_a 403）          |
| R24 重试与弱网 | 已实现（M 范围）      | 前端结果未知语义（NETWORK_UNKNOWN 不报成功）；库存调整草稿+幂等键保留，同键重试                         | frontend api.ts + InventoryPage                                                         | 类型检查通过；语义以页面实测为准             |
| R25 可靠性    | 部分实现（幂等已落地）    | 统一错误/requestId、Flyway+validate、**幂等（actor+operation+key+输入摘要，到货入口实测）**、行锁累计守卫                  | 到货幂等真实 PG 实测通过；**2026-12-18 发货全流程再验：同键同体重放 replayed:true、同键异体 409**                          | 幂等过期策略随 F 弱网队列设计 |
| R26 环境交付   | 已实现（含备份恢复）  | README/迁移/锁文件；PG 18.6 已实测；A34 备份恢复 20 表核对通过                                                  | Flyway V1-V13 真库生效                                                       | 备份恢复流程未实测                           |
| R27 AI与文档  | 部分实现          | PRD/AGENTS/CONSTRAINTS/docs/tasks 已建立                                                             | —                                                                                  | 持续同步                                |

## F 加分项

**已选做（2026-12-19 新增）**：
- R22-S 异常处理流（部分）：管理员回复/处理状态/处理人/时间反馈 + 部门收敛通知（V15；异常页"已阅并回复"）——H2 86/86；UI 实测待验收
- R16-S 时间线阶段标注：电镀"不适用"静态标注（不生成伪事件，A23）——build 通过
- R03-M 增强：采购数量/配件与订单锁定、生产数量锁定、订单状态补"待生产"（PENDING_PRODUCTION，V14）——超出 M 的口径收紧，已实测

**全部未选做**：R01 账号生命周期、R02 多供应商、R03 多明细、R04 多采购单、R05 多批次/部分到货、R06 电镀、R07 多部门流转、R09 返工报废、R10/R11 分批、R12 撤销、R13/R14 来源关联/超产转库、R15 电镀成本、R16 九阶段投影、R17 多类型附件、R18 导入、R19 多格式导出、R20 交期提醒、R21 高级看板、R24 持久队列、R25 跨资源补偿、R26 部署回退、R27 ADR 扩展。

如中途选做，先更新 plan.md 变更记录，再把对应行拆分为细分能力单独跟踪。

## 2026-12-19 权限最终定稿（以 .md 为最高优先级，经四轮调整回退）

最终权限归属（与考核任务包 .md 一致）：下发包装（packaging-dispatch）与触发发货（shipping-trigger）= **ADMIN**；登记到货、发货登记 = **LOGISTICS**；包装登记 = **PACKING**。V15 新增异常管理员回复（OPEN→CLOSED，处理人/时间落库）；异常通知按部门收敛（A02）。86/86 回归通过。

## 2026-12-18 发货全流程 API 实测（A 链路端到端）

订单 SO-20261218-0036：12 步（建单→采购→到货→派工→反馈→质检→放行→包装→发货→完成）全部 200，终态 COMPLETED。
- 幂等：到货同键同体 replayed:true；同键异体 409 IDEMPOTENCY_CONFLICT；发货同键重放不重复
- 闸门：发货 60 件被 409 拦截（应交剩余 50 封顶），50 件通过
- 联动：时间线 11 事件完整；admin 收 QC_PASS + ORDER_COMPLETED 通知；利润 5000-2400-1800=800
- 越权：非授权角色全部 403
详见父文件夹《发货全流程_验收记录_2026-12-18.md》。
