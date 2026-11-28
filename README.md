# 工厂业务协同管理系统

> 版本：0.1.0（骨架）｜ 更新：2026-11-05 ｜ 状态：仅含健康检查与项目文档，业务功能均未实现

让一张工厂订单从建单、采购、到货走到生产、质检、包装和发货：管理员在 Web 后台管理订单、库存与利润，物流/生产/品控/包装四类现场角色在各自页面处理本部门任务。所有业务操作经后端身份、权限与业务规则校验，写入真实 PostgreSQL 数据库。

这是《三轮任务书》（`01_考核任务包_v1.2/`）的独立开发项目。当前是**刚建立的可运行骨架**，不是可演示系统。

## 功能状态

以 [docs/feature-status.md](docs/feature-status.md) 为准：R01–R27 的 M 必做项全部为**未实现**；F 加分项全部未选做。本文档与代码同步更新，不预填通过。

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
| `backend/` | Spring Boot 后端（API、迁移、集成测试） |
| `frontend/` | Vue 3 + Vite 前端 |
| `docs/` | PRD 之外的合同与运行文档（入口：[docs/README.md](docs/README.md)） |
| `tasks/` | plan.md（路线）与 todo.md（可执行任务） |
| `tests/` | 跨系统测试与证据（入口：[tests/README.md](tests/README.md)） |
| `PRD-factory.md` | 需求分析 |
| `AGENTS.md` | AI 协作约定 |
| `CONSTRAINTS.md` | 不可降低的质量底线 |

## 配置

复制 `.env.example` 为 `.env` 并填写真实值（`.env` 不入库）。配置键清单见 [docs/operations.md](docs/operations.md) 第 1 节。后端读环境变量；前端开发经 Vite 代理转发 `/api`，不需要前端持有任何后端秘密。

## 从干净环境安装与初始化

以下命令在仓库根目录执行（当前版本实测通过部分以标注为准）：

1. 确认环境版本（见上表；`java`、`node` 必须可用）。
2. 数据库：安装 PostgreSQL 并建库建用户（步骤与命令：[docs/operations.md](docs/operations.md) 第 2 节）。**实测**：PostgreSQL 18.6 于 2026-11-05 安装建库，Flyway V1–V6 迁移真实生效。
3. 后端：`cd backend && ./mvnw spring-boot:run`——**必须先设置数据库环境变量**（`DB_USERNAME=factory`、`DB_PASSWORD=<本地口令>`，见 `.env`），否则报 "no password was provided" 退出；PowerShell 一键脚本：`.\start-dev.ps1`。
4. 前端：`cd frontend && npm install && npm run dev`。**实测**：`npm run build` 于 2026-11-05 通过。
5. 访问 `http://localhost:5173`，首页应显示"后端就绪（READY，数据库 UP）"——此检查要求第 2 步已完成。

## 启动、访问与停止

- 后端：`cd backend` 后设置 `DB_USERNAME`/`DB_PASSWORD`（PowerShell 可直接 `.\start-dev.ps1`），`./mvnw spring-boot:run`（Git Bash）或 `.\mvnw.cmd spring-boot:run`（PowerShell），监听 `http://localhost:8080`。
- 前端：`cd frontend && npm run dev`，监听 `http://localhost:5173`，`/api` 代理到 8080。
- 停止：终端 Ctrl+C；端口占用先 `netstat -ano | findstr :8080` 确认进程归属再处理，不盲杀 PID。
- 健康检查：`GET /api/v1/health`（进程存活）；`GET /api/v1/ready`（探测数据库，依赖不可用返回 503）。

## 检查命令

| 检查 | 目录 | 命令 | 状态 |
| --- | --- | --- | --- |
| 后端测试（H2 隔离库） | `backend/` | `./mvnw test` | 2026-11-05 通过 |
| 前端类型检查 | `frontend/` | `npm run typecheck` | 2026-11-05 通过 |
| 前端构建 | `frontend/` | `npm run build` | 2026-11-05 通过 |
| 真实 DB 集成 | `backend/` | 待建（等 PostgreSQL 就绪） | 未执行 |

## 备份、恢复与已知问题

备份与恢复流程见 [docs/operations.md](docs/operations.md)（当前为占位流程，随数据库接入补实测记录）。

已知问题与限制：

1. 本机尚未安装 PostgreSQL，运行库检查（`/ready` 探测真实库）未能在 PostgreSQL 上实测；集成测试当前使用 H2 内存库，**并发/事务专项验收（A20/A32）必须在真实 PostgreSQL 隔离测试库上重做**。
2. 无认证、无业务功能；登录页为占位，明确标注未实现。

## 限制、贡献与许可

- 继承内容：Spring Boot 骨架由 start.spring.io 生成；其余代码、文档为本人（借助 AI 协作，方式见 AGENTS.md）完成。
- 第三方库：Spring Boot 4.1.2、Vue 3.5、Vite 6、Flyway、PostgreSQL 驱动。
- 考核资料来源于 `01_考核任务包_v1.2/`（不属于本仓库提交范围）。
