# 工厂业务协同管理系统

> 版本：0.8.0 ｜ 更新：2026-12-02 ｜ 状态：M 必做核心业务链（订单→采购→到货→生产→质检→包装→发货）全部实现，主线待收尾

让一张工厂订单从建单、采购、到货走到生产、质检、包装和发货：管理员在 Web 后台管理订单、库存与利润，物流/生产/品控/包装四类现场角色在各自页面处理本部门任务。所有业务操作经后端身份、权限与业务规则校验，写入真实 PostgreSQL 数据库。

这是《三轮任务书》（`01_考核任务包_v1.2/`）的独立开发项目。

## 功能状态

以 [docs/feature-status.md](docs/feature-status.md) 为准（逐条含实测证据，不预填通过）。概览（截至 0.8.0）：

| 模块 | 状态 | 说明 |
| --- | --- | --- |
| R01 身份认证 | **已验收** | BCrypt + HttpOnly 会话，5 类角色服务端守卫 |
| R02 基础数据 | 部分实现 | 客户/产品/供应商/部门/员工五类齐，管理端点最小集 |
| R03 业务订单 | **已验收** | 唯一展示号悲观锁发号，状态机推进 |
| R04 采购 | **已验收** | 一单一采购单 uk 约束，成本快照 |
| R05 到货 + R25 幂等 | **已验收** | 幂等键同键重放/异体 409，输入摘要绑定 |
| R07 生产下发与反馈、R08 单价开关 | **已验收** | 部门化生产账号，单价服务端字段裁剪 |
| R09 质检 | **已验收** | 下发→录入→PASS 三段分离，保存 ≠ 放行 |
| R10 包装 / R11 发货 | 已实现待验收 | 闸门公式（可包装剩余/可发货剩余/应交剩余），发货幂等，足量 COMPLETED |
| R25 可靠性（部分） | 部分实现 | 统一错误/requestId、Flyway validate、幂等、行锁累计守卫 |

F 加分项全部未选做。完整状态与证据：[docs/feature-status.md](docs/feature-status.md)。

## 演示账号（仅限本地演示）

全部由 Flyway 种子自动创建，口令统一 `Admin@2026!`（**经确认写入文档，仅限本地演示环境使用，严禁用于任何真实环境**）。角色-页面映射与五角色切换演示链路见 [docs/operations.md](docs/operations.md) 第 8 节。

| 账号 | 口令 | 角色 | 主要操作 |
| --- | --- | --- | --- |
| `admin` | `Admin@2026!` | ADMIN | 全流程下发与决策、基础数据管理 |
| `prod_a` / `prod_b` | `Admin@2026!` | PRODUCTION（一部/二部） | 本部门生产反馈（跨部门隔离） |
| `log_a` | `Admin@2026!` | LOGISTICS | 到货登记、发货登记 |
| `pack_a` | `Admin@2026!` | PACKING | 包装登记 |
| `qc_a` | `Admin@2026!` | QC | 检验录入（PASS 仅 admin） |

## 环境要求（已实测版本）

| 项目 | 已验证版本 | 核验方式 |
| --- | --- | --- |
| OS | Windows 11（Git Bash / PowerShell） | 本机 |
| JDK | **交付基线：JDK 17 或 21（LTS）**；本机验证环境 JDK 27（`pom.xml` 编译目标 17，行为已实测一致）。验收环境用 17/21 均可 | `java -version` |
| Maven | 经 Wrapper 使用（`mvnw`），无需单独安装 | `./mvnw -version` |
| Node / npm | 22.22.2 / 10.9.7 | `node -v && npm -v` |
| 数据库 | PostgreSQL 18.6（2026-11-05 实测，见 docs/operations.md 第 2 节） | `psql --version` |
| Git | 2.55.0 | `git --version` |

锁文件：后端 Maven（`backend/pom.xml` + Wrapper），前端 npm（`frontend/package-lock.json`）。两个独立安装单元，各自一个权威锁。

## 目录导航

| 路径 | 内容 |
| --- | --- |
| `backend/` | Spring Boot 后端（API、Flyway 迁移 V1–V10、集成测试 55 项） |
| `frontend/` | Vue 3 + Vite 前端（订单/采购/生产/质检/物流五页） |
| `docs/` | PRD 之外的合同与运行文档（入口：[docs/README.md](docs/README.md)） |
| `tasks/` | plan.md（路线）与 todo.md（可执行任务） |
| `tests/` | 跨系统验证脚本与证据（verify-r04/r05/r07/r09/r10.sh） |
| `PRD-factory.md` | 需求分析 |
| `AGENTS.md` | AI 协作约定 |
| `CONSTRAINTS.md` | 不可降低的质量底线 |

## 配置

复制 `.env.example` 为 `.env` 并填写真实值（`.env` 不入库）。配置键清单见 [docs/operations.md](docs/operations.md) 第 1 节。后端读环境变量；前端开发经 Vite 代理转发 `/api`，不需要前端持有任何后端秘密。

## 从干净环境安装与初始化

以下命令在仓库根目录执行：

1. 确认环境版本（见上表；`java`、`node` 必须可用）。
2. 数据库：安装 PostgreSQL 并建库建用户（步骤与命令：[docs/operations.md](docs/operations.md) 第 2 节）。**实测**：PostgreSQL 18.6 于 2026-11-05 安装建库；Flyway V1–V10 迁移在真实库自动执行生效。
3. 后端：一键脚本 `cd backend && ./start-dev.sh`（自动从仓库根 `.env` 读取 `DB_URL/DB_USERNAME/DB_PASSWORD`）；或手动 `cd backend && ./mvnw spring-boot:run`——**必须先设置数据库环境变量**，否则报 "no password was provided" 退出。
4. 前端：`cd frontend && npm install && npm run dev`。
5. 访问 `http://localhost:5173`，首页应显示"后端就绪（READY，数据库 UP）"；用 `admin / Admin@2026!` 登录后即可按上文演示链路走全流程。

## 启动、访问与停止

- 后端：`cd backend && ./start-dev.sh`（bash，从 `.env` 注入数据库配置），监听 `http://localhost:8080`。
- 前端：`cd frontend && npm run dev`，监听 `http://localhost:5173`，`/api` 代理到 8080。
- 停止：终端 Ctrl+C；端口占用先 `netstat -ano | grep :8080` 确认进程归属再处理，不盲杀 PID。
- 健康检查：`GET /api/v1/health`（进程存活）；`GET /api/v1/ready`（探测数据库，依赖不可用返回 503）。

## 检查命令

| 检查 | 目录 | 命令 | 状态 |
| --- | --- | --- | --- |
| 后端测试（H2 隔离库，55 项） | `backend/` | `./mvnw test` | 2026-12-02 通过（0.8.0） |
| 前端构建 | `frontend/` | `npm run build` | 2026-12-02 通过 |
| 真实 DB 验证脚本 | `tests/` | `bash verify-r10.sh` 等 | 2026-12-02 通过（A14/A15 全链路，订单到达 COMPLETED） |

各阶段真实环境证据：R01（2026-11-05）、R03（2026-11-06）、R04（2026-11-29）、R05/R25（2026-11-29）、R07/R08（2026-11-29）、R09（2026-11-29）、R10/R11（2026-12-02），详见 feature-status.md 与 CHANGELOG.md。

## 备份、恢复与已知问题

备份与恢复流程见 [docs/operations.md](docs/operations.md)。

已知问题与限制：

1. 会话为内存 Session：后端重启后所有登录失效，需重新登录（F/R01 账号生命周期未选做）。
2. R02 基础数据管理端点为最小集（增查，无停用入口）；多供应商/多明细属 F。
3. R10/R11 M 口径一次包装/一次发货足量完成；分批、多产品、撤销重开属 F。
4. `backend/start-dev.ps1` 曾把过期数据库口令硬编码入库后移除（0.6.1）；git 历史仍可见旧值，当前口令已更换且仅存 `.env`。
5. 并发/事务专项（A18–A20）与库存模块（R13/R14）按 plan 收尾阶段执行。

## 限制、贡献与许可

- 继承内容：Spring Boot 骨架由 start.spring.io 生成；其余代码、文档为本人（借助 AI 协作，方式见 AGENTS.md）完成。

## 交付辅助脚本（R26）

```bash
# 合成初始化（对独立演示库执行迁移+种子；拒绝指向 factory_dev/factory_test）
bash scripts/init-demo.sh factory_demo

# 备份恢复核对（恢复到隔离库并逐表核对行数；拒绝指向真实库）
bash scripts/restore-verify.sh backups/factory_dev_20261208.dump factory_restore
```
