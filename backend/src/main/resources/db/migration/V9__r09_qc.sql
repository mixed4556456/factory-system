-- V9: R09 质检（M：一次质检全合格；录入与管理员 PASS 决策分离，A12）
-- 口径：ADM 下发质检（M 一次，uk 兜底）→ QC 录入（合格+不合格=检验量，M 全合格）→ ADM PASS 放行。
-- 只有 PASS 的放行量（released_quantity）可供给包装；品控保存不等于放行。

CREATE TABLE IF NOT EXISTS qc_record (
    id                   UUID PRIMARY KEY,
    task_id              UUID NOT NULL REFERENCES production_task(id),
    inspected_quantity   INTEGER CHECK (inspected_quantity IS NULL OR inspected_quantity > 0),
    qualified_quantity   INTEGER CHECK (qualified_quantity IS NULL OR qualified_quantity >= 0),
    unqualified_quantity INTEGER CHECK (unqualified_quantity IS NULL OR unqualified_quantity >= 0),
    decision             VARCHAR(16) NOT NULL DEFAULT 'PENDING'
                         CHECK (decision IN ('PENDING', 'PASS')),
    released_quantity    INTEGER NOT NULL DEFAULT 0 CHECK (released_quantity >= 0),
    dispatched_by        UUID NOT NULL,
    dispatched_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    inspected_by         UUID,
    inspected_at         TIMESTAMP WITH TIME ZONE,
    decided_by           UUID,
    decided_at           TIMESTAMP WITH TIME ZONE,
    note                 VARCHAR(255),
    -- 录入后三者恒等式（M 全合格在服务端守卫）；决策行锁守卫在服务端
    CONSTRAINT uk_qc_record_task UNIQUE (task_id),
    CONSTRAINT ck_qc_record_decision_only_pass CHECK (decision NOT IN ('REWORK', 'SCRAP'))
);

CREATE INDEX IF NOT EXISTS idx_qc_record_task ON qc_record(task_id);
