package com.factory.system.ship;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** package_record 表映射（R10 包装，累计式）。结构由 V10__r10_r11_packaging_shipping.sql 定义。 */
@Entity
@Table(name = "package_record")
public class PackageRecordEntity {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "packed_by", nullable = false)
    private UUID packedBy;

    @Column(name = "packed_at", nullable = false)
    private OffsetDateTime packedAt;

    @Column(length = 255)
    private String note;

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public UUID getPackedBy() {
        return packedBy;
    }

    public OffsetDateTime getPackedAt() {
        return packedAt;
    }

    public String getNote() {
        return note;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void setOrderId(UUID orderId) {
        this.orderId = orderId;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public void setPackedBy(UUID packedBy) {
        this.packedBy = packedBy;
    }

    public void setPackedAt(OffsetDateTime packedAt) {
        this.packedAt = packedAt;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
