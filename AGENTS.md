# AGENTS：AI 协作约定

## 项目背景与依据

- 用途：工厂业务协同管理系统（考核项目）。技术栈：Vue 3 + Vite（`frontend/`）、Spring Boot 4.1.2 + JPA + Flyway + PostgreSQL（`backend/`）。
- 优先阅读：`README.md` → `PRD-factory.md` → `CONSTRAINTS.md` → `docs/`（合同入口 `docs/README.md`）→ `tasks/todo.md` 当前任务。
- 需求依据：`../01_考核任务包_v1.2/`（仓库外参考件，不属于本仓库）。规则冲突：停下向用户报告并到微信群确认；不自行降低 M，F 为自主选做。
- 真实实现与结果依据：以源码版本和 `tests/` 实测记录为准；计划、模板、AI 建议都不算成果。

## 开工流程

1. 修改前先说明：目标、涉及文件、风险、是否涉及迁移/写库、验证命令。
2. 每次只做一个纵向任务（todo.md 中的 T 编号），先写会失败的验证或明确验收步骤，再实现。
3. 用户审查 diff 后才算完成；不覆盖已有未完成任务记录，调整先说明原因。
4. 不一次性生成整个系统；每步保持可构建、可测试。

## 目录与实现约定

- 后端分层：`common/`（跨模块机制：错误、幂等、认证、配置）与 `modules/<业务>/`（routes/controller/service/rules，小模块可合并文件，职责不能省）。业务规则不写进 controller。
- API 前缀 `/api/v1`；统一错误格式 `{"error":{"code","message"},"requestId"}`；不返回 SQL/堆栈/绝对路径。
- 金额 BigDecimal（或整数分），禁止 double；业务时区 Asia/Shanghai；日期仅交期用 Date 语义，事件用带时区时间戳（ISO8601）。
- 状态与数量守卫在服务层：先校验状态、身份、数量与前置记录，事务内条件写入；不提供通用状态 PATCH。
- 幂等：关键写操作作用域 actor+operation+key，绑定输入摘要，同键异体 409；结构变更只走 Flyway 迁移，`ddl-auto=validate`。
- 库存不自动增减；到货/生产/包装/发货不修改库存。

## 数据与操作安全

- 不得读取/外传真实秘密、个人资料、运行数据库目录、浏览器会话；`.env` 不入库不进截图。
- 测试只允许指向：H2 内存库（`application-test.yml`）或显式配置的真实 PostgreSQL 隔离测试库；执行任何迁移/seed 前核对目标库名，禁止对运行库执行 reset/drop。
- 不以 body 里的操作人/角色代替认证；不用隐藏按钮代替授权；不用假数据兜底接口错误。
- 删除、迁移、备份恢复、git push 类操作先征得用户确认。

## 实际验证入口

| 检查 | 工作目录 | 命令 | 风险/依赖 | 结果记录位置 |
| --- | --- | --- | --- | --- |
| 后端测试（H2 隔离库） | `backend/` | `./mvnw test` | 需 JDK；不触碰运行库 | tests/reports/ |
| 后端构建 | `backend/` | `./mvnw -q -DskipTests package` | 需 JDK | 终端输出 |
| 前端类型检查 | `frontend/` | `npm run typecheck` | 需 node_modules | tests/reports/ |
| 前端构建 | `frontend/` | `npm run build` | 同上 | tests/reports/ |
| 真实 DB 并发/幂等专项 | `backend/` | 待建（须显式隔离测试库配置） | 写隔离测试库 | tests/reports/ |

不得编造脚本；不删跳测试、不降低断言、不关闭类型检查来报通过；未执行标未执行。

## 完成与交接

完成一个任务时汇报：改动文件、实际执行的验证命令与结果、失败/未执行项、需要用户确认的事项、涉及的新迁移与回退方式。同步更新：`docs/api-contract.md`、`docs/data-dictionary.md`、`docs/state-and-quantity.md`、`docs/feature-status.md`、`docs/traceability.csv`、`tasks/todo.md`、CHANGELOG.md。

AGENTS 是协作说明，不自动提供鉴权或限制命令；防线由代码、测试和人工审查落实。
