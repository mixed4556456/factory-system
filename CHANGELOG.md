# CHANGELOG

格式参考 Keep a Changelog；每个交付版本一节，含迁移提示。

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
