-- V8: R07 生产下发与反馈 + R08 单价开关（前置：R02 部门/员工基础数据）
-- 设计口径：docs/state-and-quantity.md（M 单部门任务、一订单一生产任务、一次反馈累计受限）。

-- 部门：基础数据，停用不删行
CREATE TABLE IF NOT EXISTS department (
    id         UUID PRIMARY KEY,
    code       VARCHAR(32) NOT NULL UNIQUE,
    name       VARCHAR(128) NOT NULL,
    active     BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- 员工：一名系统账号（admin_user）至多一条员工档案；员工必须属于且仅属于一个部门（R07：员工属于目标部门且有效）
CREATE TABLE IF NOT EXISTS employee (
    id            UUID PRIMARY KEY,
    admin_user_id UUID NOT NULL UNIQUE,
    name          VARCHAR(128) NOT NULL,
    department_id UUID NOT NULL REFERENCES department(id),
    active        BOOLEAN NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_employee_department ON employee(department_id);

-- 生产任务：M 一订单一任务（uk 兜底并发）；单价开关 price_visible 为 R08 服务端字段裁剪依据
CREATE TABLE IF NOT EXISTS production_task (
    id            UUID PRIMARY KEY,
    task_no       VARCHAR(32) NOT NULL UNIQUE,
    order_id      UUID NOT NULL REFERENCES orders(id),
    part_id       UUID NOT NULL REFERENCES part(id),
    process       VARCHAR(128) NOT NULL,
    department_id UUID NOT NULL REFERENCES department(id),
    employee_id   UUID NOT NULL REFERENCES employee(id),
    quantity      INTEGER NOT NULL CHECK (quantity > 0),
    unit_price    NUMERIC(12,2) NOT NULL,
    price_visible BOOLEAN NOT NULL DEFAULT FALSE,
    due_date      DATE NOT NULL,
    status        VARCHAR(32) NOT NULL CHECK (status IN ('PENDING_FEEDBACK', 'FEEDBACK_DONE')),
    created_by    UUID NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_production_task_order UNIQUE (order_id)
);

CREATE INDEX IF NOT EXISTS idx_production_task_department ON production_task(department_id);

-- 生产反馈：正量、累计 ≤ 任务量（服务端行锁守卫）；操作者留痕
CREATE TABLE IF NOT EXISTS production_feedback (
    id          UUID PRIMARY KEY,
    task_id     UUID NOT NULL REFERENCES production_task(id),
    quantity    INTEGER NOT NULL CHECK (quantity > 0),
    produced_by UUID NOT NULL,
    produced_at TIMESTAMP WITH TIME ZONE NOT NULL,
    note        VARCHAR(255)
);

CREATE INDEX IF NOT EXISTS idx_production_feedback_task ON production_feedback(task_id);

-- 生产任务号发号器（与订单/采购同模式：sequence_counter 行锁串行取号）
INSERT INTO sequence_counter (name, current_value)
SELECT 'production_no', 0
WHERE NOT EXISTS (SELECT 1 FROM sequence_counter WHERE name = 'production_no');

-- 演示部门：A02 需要两个不同生产部门（PRO-A / PRO-B）
INSERT INTO department (id, code, name, active, created_at)
SELECT '55555555-5555-5555-5555-555555555501', 'DEPT-A', '生产一部', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM department WHERE code = 'DEPT-A');

INSERT INTO department (id, code, name, active, created_at)
SELECT '55555555-5555-5555-5555-555555555502', 'DEPT-B', '生产二部', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM department WHERE code = 'DEPT-B');

-- 演示生产账号（PRO-A / PRO-B）：口令与种子管理员相同（仅限本地开发/演示，见 docs/operations.md）
INSERT INTO admin_user (id, username, password_hash, role, active, created_at)
SELECT '11111111-1111-1111-1111-111111111112', 'prod_a',
       '$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO',
       'PRODUCTION', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = 'prod_a');

INSERT INTO admin_user (id, username, password_hash, role, active, created_at)
SELECT '11111111-1111-1111-1111-111111111113', 'prod_b',
       '$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO',
       'PRODUCTION', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = 'prod_b');

-- 员工档案：把生产账号归属部门（R08 资源范围依据）
INSERT INTO employee (id, admin_user_id, name, department_id, active, created_at)
SELECT '66666666-6666-6666-6666-666666666601',
       '11111111-1111-1111-1111-111111111112', '张三',
       '55555555-5555-5555-5555-555555555501', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM employee WHERE admin_user_id = '11111111-1111-1111-1111-111111111112');

INSERT INTO employee (id, admin_user_id, name, department_id, active, created_at)
SELECT '66666666-6666-6666-6666-666666666602',
       '11111111-1111-1111-1111-111111111113', '李四',
       '55555555-5555-5555-5555-555555555502', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM employee WHERE admin_user_id = '11111111-1111-1111-1111-111111111113');
