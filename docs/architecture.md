# 架构说明（骨架版 v0.1）

版本基线：0.1.0（2026-11-05）。

## 系统上下文

浏览器（管理员桌面 / 现场平板）→ Vue 3 前端（Vite dev 代理 `/api` → 后端）→ Spring Boot 后端（`/api/v1`）→ PostgreSQL（Flyway 管理结构）。无外部服务、无消息队列。

## 一次真实请求的路径（以将来的"手工调减库存"为例）

```
页面 src/pages/... → lib/api.ts（认证头 + 幂等键）
→ 路由/认证过滤器（确认主体与角色）
→ @Valid 参数校验（schema）
→ Controller（HTTP 适配，取主体与请求键）
→ Service（@Transactional：状态/数量守卫 → 条件 UPDATE → 流水/审计/通知同事务 → 幂等结果保存）
→ 数据库约束（UNIQUE/CHECK 兜底）
→ 统一响应 {data|error, requestId} → 前端按服务端结果刷新
```

前端不得根据中文文案推断阶段、不得用订单总量判定允许动作；允许动作以后端 operation-summary 为准（业务接口实现时提供）。

## 模块与职责

| 目录 | 职责 | 现状 |
| --- | --- | --- |
| `backend/src/main/java/com/factory/system/common/web/` | 健康检查、统一错误 | 已实现 |
| `backend/.../common/`（规划） | 认证、幂等、配置、日期 | 待实现（R01 后逐步补充） |
| `backend/.../modules/<业务>/`（规划） | auth/orders/inventory/... 每模块 routes/service/rules | 待实现 |
| `frontend/src/lib/api.ts` | API 客户端：错误映射、结果未知、幂等键 | 已实现（骨架） |
| `frontend/src/pages/` | 管理员页与现场页 | 首页状态页 + 登录占位 |
| `backend/src/main/resources/db/migration/` | Flyway 结构变更（唯一结构变更入口） | V1 基线 |

## 运行拓扑与端口

- 后端 `SERVER_PORT`（默认 8080）；前端 dev 5173；PostgreSQL 5432（`factory_dev` 运行库；`factory_test` 隔离测试库，绝不混用）。
- CORS 白名单来自 `CORS_ALLOWED_ORIGINS`；localhost 与 127.0.0.1 是不同 Origin，需分别列出。CORS 不是鉴权。

## 关键技术机制（实现时的硬约定）

1. **幂等**：作用域 actor+operation+key；服务端保存规范化输入摘要；同键同输入返回同一业务结果，同键异输入 409 IDEMPOTENCY_CONFLICT；并发同键只产生一次业务影响；成功结果与业务同事务保存。
2. **库存原子调整**：`UPDATE ... SET quantity=quantity+:delta WHERE id=:id AND quantity+:delta>=0`，校验受影响行数，再读 before/after 写流水；首次创建靠 UNIQUE 约束，冲突重读重试。禁止"先读后无条件写"。
3. **事务边界**：业务记录、累计量、流水、审计、通知同事务提交；文件生成等外部副作用不与事务混同（用 PENDING/READY/FAILED 元数据）。
4. **金额**：BigDecimal；明细乘积先舍入到分再汇总。
5. **时区**：会话/连接统一 Asia/Shanghai；接口时间戳 ISO8601 带时区。

## 取舍与限制

- 单体后端、单库；无微服务/消息队列/Redis（需求不要求）。
- H2 仅用于结构/权限级集成测试；并发专项结论必须来自真实 PostgreSQL。
- 已知限制清单见 README 与 feature-status。
