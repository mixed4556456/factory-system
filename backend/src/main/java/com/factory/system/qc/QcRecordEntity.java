package com.factory.system.qc;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** qc_record 表映射（R09 M：下发质检 → QC 录入 → ADM PASS 放行）。结构由 V9__r09_qc.sql 定义。 */
@Entity
@Table(name = "qc_record")
public class QcRecordEntity {

    @Id
    private UUID id;

    @Column(name = "task_id", nullable = false)
    private UUID taskId;

    @Column(name = "inspected_quantity")
    private Integer inspectedQuantity;

    @Column(name = "qualified_quantity")
    private Integer qualifiedQuantity;

    @Column(name = "unqualified_quantity")
    private Integer unqualifiedQuantity;

    @Column(nullable = false, length = 16)
    private String decision;

    @Column(name = "released_quantity", nullable = false)
    private Integer releasedQuantity;

    @Column(name = "dispatched_by", nullable = false)
    private UUID dispatchedBy;

    @Column(name = "dispatched_at", nullable = false)
    private OffsetDateTime dispatchedAt;

    @Column(name = "inspected_by")
    private UUID inspectedBy;

    @Column(name = "inspected_at")
    private OffsetDateTime inspectedAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(length = 255)
    private String note;

    public UUID getId() {
        return id;
    }

    public UUID getTaskId() {
        return taskId;
    }

    public Integer getInspectedQuantity() {
        return inspectedQuantity;
    }

    public Integer getQualifiedQuantity() {
        return qualifiedQuantity;
    }

    public Integer getUnqualifiedQuantity() {
        return unqualifiedQuantity;
    }

    public String getDecision() {
        return decision;
    }

    public Integer getReleasedQuantity() {
        return releasedQuantity;
    }

    public UUID getDispatchedBy() {
        return dispatchedBy;
    }

    public OffsetDateTime getDispatchedAt() {
        return dispatchedAt;
    }

    public UUID getInspectedBy() {
        return inspectedBy;
    }

    public OffsetDateTime getInspectedAt() {
        return inspectedAt;
    }

    public UUID getDecidedBy() {
        return decidedBy;
    }

    public OffsetDateTime getDecidedAt() {
        return decidedAt;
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

    public void setInspectedQuantity(Integer inspectedQuantity) {
        this.inspectedQuantity = inspectedQuantity;
    }

    public void setQualifiedQuantity(Integer qualifiedQuantity) {
        this.qualifiedQuantity = qualifiedQuantity;
    }

    public void setUnqualifiedQuantity(Integer unqualifiedQuantity) {
        this.unqualifiedQuantity = unqualifiedQuantity;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public void setReleasedQuantity(Integer releasedQuantity) {
        this.releasedQuantity = releasedQuantity;
    }

    public void setDispatchedBy(UUID dispatchedBy) {
        this.dispatchedBy = dispatchedBy;
    }

    public void setDispatchedAt(OffsetDateTime dispatchedAt) {
        this.dispatchedAt = dispatchedAt;
    }

    public void setInspectedBy(UUID inspectedBy) {
        this.inspectedBy = inspectedBy;
    }

    public void setInspectedAt(OffsetDateTime inspectedAt) {
        this.inspectedAt = inspectedAt;
    }

    public void setDecidedBy(UUID decidedBy) {
        this.decidedBy = decidedBy;
    }

    public void setDecidedAt(OffsetDateTime decidedAt) {
        this.decidedAt = decidedAt;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
