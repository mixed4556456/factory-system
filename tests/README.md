# tests：测试导航与证据

| 位置 | 内容 | 入口 | 是否写库 |
| --- | --- | --- | --- |
| `backend/src/test/` | H2 内存库集成测试（结构/权限/守卫） | `cd backend && ./mvnw test` | 否（H2 内存） |
| `backend/src/test/`（规划） | 真实 PostgreSQL 隔离库并发/幂等/事务专项（A19/A20/A32） | 待建，显式 factory_test 配置 | 是（仅 factory_test） |
| `frontend/`（规划） | 组件与交互测试 | 待建 | 否 |
| `tests/e2e/`（规划） | 浏览器多角色闭环 | 待建 | 经后端指向隔离库 |
| `tests/reports/` | 实测记录（按 04 号规范第 6 节模板，含失败历史） | 人工 | — |
| `tests/evidence/` | 脱敏截图、日志片段、导出样例 | 人工 | — |

## 记录规则

- 只检查 HTTP 200 不算通过；必须核对资源、数量、流水、审计。
- 未执行标"未执行"；失败保留原现象，修复后追加复测，不覆盖。
- 并发/事务专项在 H2 上通过的结论**无效**，必须来自真实 PostgreSQL 隔离库。

## 已有记录

| 日期 | 版本 | 内容 | 结果 |
| --- | --- | --- | --- |
| 2026-11-05 | 0.1.0 | 后端冒烟 3 例（H2）：health/ready/上下文 | 通过（Tests run: 3, Failures: 0） |
| 2026-11-05 | 0.1.0 | 前端 `npm run typecheck` + `npm run build` | 通过 |
