package com.factory.system.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 幂等请求（R25）：作用域 actor+operation+key 联合唯一（uk_idempotency）。
 * request_hash 绑定规范化输入（资源 ID + 业务字段）；同键异体 → 409 IDEMPOTENCY_CONFLICT。
 * result_id 与业务写入同事务保存；重试同键同体重放原业务结果。
 */
@Entity
@Table(name = "idempotency_request")
public class IdempotencyRequestEntity {

    @Id
    private UUID id;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(nullable = false, length = 64)
    private String operation;

    @Column(name = "idem_key", nullable = false, length = 128)
    private String idemKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "result_id")
    private UUID resultId;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public UUID getActorId() {
        return actorId;
    }

    public String getOperation() {
        return operation;
    }

    public String getIdemKey() {
        return idemKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public UUID getResultId() {
        return resultId;
    }

    public String getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void setActorId(UUID actorId) {
        this.actorId = actorId;
    }

    public void setOperation(String operation) {
        this.operation = operation;
    }

    public void setIdemKey(String idemKey) {
        this.idemKey = idemKey;
    }

    public void setRequestHash(String requestHash) {
        this.requestHash = requestHash;
    }

    public void setResultId(UUID resultId) {
        this.resultId = resultId;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
