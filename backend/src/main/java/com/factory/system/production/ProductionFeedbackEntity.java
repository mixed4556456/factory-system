package com.factory.system.production;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** production_feedback 表映射（R07：一次反馈=本次工艺完成量，累计 ≤ 任务量）。 */
@Entity
@Table(name = "production_feedback")
public class ProductionFeedbackEntity {

    @Id
    private UUID id;

    @Column(name = "task_id", nullable = false)
    private UUID taskId;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "produced_by", nullable = false)
    private UUID producedBy;

    @Column(name = "produced_at", nullable = false)
    private OffsetDateTime producedAt;

    @Column(length = 255)
    private String note;

    public UUID getId() {
        return id;
    }

    public UUID getTaskId() {
        return taskId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public UUID getProducedBy() {
        return producedBy;
    }

    public OffsetDateTime getProducedAt() {
        return producedAt;
    }

    public String getNote() {
        return note;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void setTaskId(UUID taskId) {
        this.taskId = taskId;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public void setProducedBy(UUID producedBy) {
        this.producedBy = producedBy;
    }

    public void setProducedAt(OffsetDateTime producedAt) {
        this.producedAt = producedAt;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
