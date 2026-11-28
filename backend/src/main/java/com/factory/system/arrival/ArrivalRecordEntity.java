package com.factory.system.arrival;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 到货记录（R05 M）：正量、累计受控（SUM ≤ 采购量，服务端行锁守卫）、操作者留痕。 */
@Entity
@Table(name = "arrival_record")
public class ArrivalRecordEntity {

    @Id
    private UUID id;

    @Column(name = "purchase_order_id", nullable = false)
    private UUID purchaseOrderId;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "arrived_by", nullable = false)
    private UUID arrivedBy;

    @Column(name = "arrived_at", nullable = false)
    private OffsetDateTime arrivedAt;

    @Column(length = 255)
    private String note;

    public UUID getId() {
        return id;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public UUID getArrivedBy() {
        return arrivedBy;
    }

    public OffsetDateTime getArrivedAt() {
        return arrivedAt;
    }

    public String getNote() {
        return note;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void setPurchaseOrderId(UUID purchaseOrderId) {
        this.purchaseOrderId = purchaseOrderId;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public void setArrivedBy(UUID arrivedBy) {
        this.arrivedBy = arrivedBy;
    }

    public void setArrivedAt(OffsetDateTime arrivedAt) {
        this.arrivedAt = arrivedAt;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
