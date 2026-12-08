-- V12: R23 审计日志 + R22 现场异常上报
-- 审计口径（A30）：关键写操作（POST/PUT/DELETE/PATCH /api/v1/**）由过滤器统一落审计，
--   requestId/主体/资源(path)/结果；审计只读（仅 ADMIN 查询端点，无任何改删入口）。
-- 异常口径（A29）：现场角色上报问题，资源必须属于本部门（服务端校验）；不改业务数量。

CREATE TABLE IF NOT EXISTS audit_log (
    id             UUID PRIMARY KEY,
    request_id     UUID NOT NULL,
    actor_user_id  UUID,
    actor_username VARCHAR(64),
    actor_role     VARCHAR(16),
    method         VARCHAR(8) NOT NULL,
    path           VARCHAR(255) NOT NULL,
    status_code    INT NOT NULL,
    result         VARCHAR(16) NOT NULL, -- SUCCESS / ERROR
    at             TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_audit_at ON audit_log (at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_request ON audit_log (request_id);

CREATE TABLE IF NOT EXISTS exception_report (
    id            UUID PRIMARY KEY,
    reported_by   UUID NOT NULL REFERENCES admin_user(id),
    department_id UUID NOT NULL REFERENCES department(id),
    resource_type VARCHAR(32) NOT NULL,   -- M: PRODUCTION_TASK
    resource_id   UUID NOT NULL,
    description   VARCHAR(500) NOT NULL,
    status        VARCHAR(16) NOT NULL DEFAULT 'OPEN', -- OPEN；关闭/处理流属 F
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_exception_dept ON exception_report (department_id, created_at DESC);
