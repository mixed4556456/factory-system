# 运行手册

## 1. 配置

| 配置键 | 读取位置 | 用途 | 必填/占位 |
| --- | --- | --- | --- |
| SERVER_PORT | backend application.yml | 后端端口 | 否（默认 8080） |
| DB_URL | backend application.yml | PostgreSQL JDBC 地址 | 是（有默认值，须按环境改） |
| DB_USERNAME / DB_PASSWORD | backend application.yml | 数据库凭据 | 密码必填；不设真实值于库 |
| CORS_ALLOWED_ORIGINS | backend application.yml | 前端 Origin 白名单 | 否（默认含 5173 两种写法） |

模板：`.env.example` → 复制为 `.env`（不入库）。前端不持有后端秘密。配置错误的表现：数据库连接失败时后端启动即报错，`/api/v1/ready` 返回 503。

## 2. PostgreSQL 安装与建库（本机待执行）

1. 官网下载 Windows 安装包（或便携 zip），记住端口（默认 5432）与超级用户口令。
2. 建运行库与用户（psql 或图形工具）：

```sql
CREATE USER factory WITH PASSWORD '在此填写真实口令';
CREATE DATABASE factory_dev OWNER factory;
CREATE DATABASE factory_test OWNER factory;   -- 隔离测试库，供并发/事务专项使用
```

3. 写入 `.env` 的 DB_URL/DB_USERNAME/DB_PASSWORD；**不要**把口令提交进仓库或截图。
4. 实测记录（A33 证据，2026-11-05）：
   - 安装：PostgreSQL **18.6**（Windows x64 安装包），服务名 `postgresql-x64-18`，状态 Running，端口 5432，认证 scram-sha-256。`psql --version` → `psql (PostgreSQL) 18.6`。
   - 建库：以 postgres 超级用户执行上文三条 SQL（CREATE USER factory；CREATE DATABASE factory_dev OWNER factory；CREATE DATABASE factory_test OWNER factory），均成功。
   - 连接验证：`psql -U factory -h localhost -d factory_dev -c "SELECT current_user, current_database();"` 成功；对 factory_test 同样成功。
   - 应用实测：后端以真实 PG 启动（SERVER_PORT=8080，DB_URL/DB_USERNAME/DB_PASSWORD 经环境变量注入），Flyway V1__baseline.sql 在 factory_dev 自动执行生效（`\dt` 可见 admin_user 与 flyway_schema_history）；`GET /api/v1/health` → 200 `{"status":"UP"}`；`GET /api/v1/ready` → 200 `{"database":"UP","status":"READY"}`。
   - 口令仅存本机 `.env`（已 gitignore），未提交仓库。
   - 环境注意：本机沙箱会向子进程注入 SERVER_PORT 环境变量（其值 63670 被宿主进程占用），启动后端必须显式传 `SERVER_PORT=8080`；本机 8080 空闲。

## 3. 启动与停止

| 终端 | 目录 | 命令 | 说明 |
| --- | --- | --- | --- |
| 后端 | `backend/` | `./mvnw spring-boot:run` | 首次自动下载依赖；监听 8080 |
| 前端 | `frontend/` | `npm install && npm run dev` | 监听 5173，`/api` 代理后端 |

停止：终端 Ctrl+C。端口占用：`netstat -ano | findstr :8080` 确认进程再处理，不盲杀。

## 4. 健康与就绪

- `GET /api/v1/health` → 进程存活（不探测依赖）。
- `GET /api/v1/ready` → 探测数据库；503 表示数据库不可达。两者含义不同，验收分别检查（A33）。

## 5. 备份与恢复（已实测，2026-12-08）

- 备份（覆盖库与附件的一致时间点）：`pg_dump -U factory -Fc factory_dev > backups/factory_dev_日期.dump`（Windows 下注意路径与权限）。
- 恢复：只恢复到**新隔离环境**（factory_restore），不覆盖源库：`bash scripts/restore-verify.sh backups/factory_dev_20261208.dump factory_restore`（脚本拒绝指向 factory_dev/factory_test，恢复后逐表核对行数）。
- **实测记录（2026-12-08）**：pg_dump 生成 63KB dump → 恢复到隔离库 factory_restore → 20 张业务表行数全部与源库一致（orders 35 / purchase_order 24 / inventory_log 48 / idempotency_request 64 等）。恢复库核对后保留作证据，可随时 drop。
- 核对：订单数量、金额、关键记录、附件可下载（A34 步骤）；实测后在此登记命令、日志与结果。
- Git 回退只回代码，不回数据；不可逆迁移用恢复而非回退。

## 6. 排错速查

| 现象 | 定位 | 处理 |
| --- | --- | --- |
| 后端启动失败提示数据库 | `.env` 配置、PG 服务是否启动 | `pg_isready`；核对 DB_URL/口令 |
| 前端请求 404/CORS | 后端端口、CORS_ALLOWED_ORIGINS | localhost 与 127.0.0.1 需分别列入 |
| ready 503 | 后端日志 + requestId | 数据库连接问题；不泄露细节属预期 |
| 端口被占 | `netstat -ano` | 确认归属后换端口（同步 CORS/文档） |

## 8. 演示账号（仅限本地开发/演示）

全部由 Flyway 种子自动创建（V2/V8/V10），口令统一为 `Admin@2026!`。**此口令仅限本地演示，严禁用于任何真实环境**；更换方式：更新对应 V*.sql 中的 BCrypt 哈希并重建库。

| 账号 | 角色 | 来源迁移 | 可用页面/能力 |
| --- | --- | --- | --- |
| `admin` | ADMIN | V2 | 全部页面：订单/采购（含到货登记）、生产（下发/单价开关/反馈）、质检（下发/PASS）、物流（下发包装/触发发货）、基础数据管理 |
| `prod_a` | PRODUCTION（生产一部·张三） | V8 | 生产页：本部门任务反馈 |
| `prod_b` | PRODUCTION（生产二部·李四） | V8 | 生产页：本部门任务反馈（跨部门任务不可见/不可反馈） |
| `log_a` | LOGISTICS | V10 | 采购页到货登记；物流页发货登记（幂等键自动生成） |
| `pack_a` | PACKING | V10 | 物流页包装登记 |
| `qc_a` | QC | V10 | 质检页检验录入（保存 ≠ 放行，PASS 仅 admin） |

演示链路（五角色切换，对应验收场景 A07/A10/A12/A14/A15）：
建单（admin）→ 采购 + 到货（admin/log_a）→ 下发生产 + 反馈（admin/prod_a）→ 下发质检 + 录入 + PASS（admin/qc_a/admin）→ 下发包装 + 包装（admin/pack_a）→ 触发发货 + 发货至完成（admin/log_a）。

安全说明：会话为内存 Session（后端重启全部失效）；口令哈希 BCrypt；以上账号凭据不进入任何构建产物，仅存于迁移 SQL 与本文档（本地演示用途）。

## 7. 危险命令边界

任何 reset/drop/migrate/seed/恢复操作：先确认目标库名（factory_dev / factory_test / factory_restore），禁止对运行库执行破坏性命令；seed 只允许显式指定目标库。


## 8. 发货全流程实测记录（2026-12-18）

API 端到端跑通 12 步：建单→采购→到货→派工→反馈→质检→放行→包装→发货→完成（SO-20261218-0036）。
手动操作步骤见父文件夹《手动操作全流程指南.md》；证据与断言见《发货全流程_验收记录_2026-12-18.md》。
