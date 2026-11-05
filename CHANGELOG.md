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

### 已知限制

- 本机尚未安装 PostgreSQL，运行库链路未实测。
- 无认证与业务功能（R01 起步中）。
