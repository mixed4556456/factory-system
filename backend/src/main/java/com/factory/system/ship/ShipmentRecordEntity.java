package com.factory.system.ship;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** shipment_record 表映射（R11 发货，累计式）。结构由 V10__r10_r11_packaging_shipping.sql 定义。 */
@Entity
@Table(name = "shipment_record")
public class ShipmentRecordEntity {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "shipped_by", nullable = false)
    private UUID shippedBy;

    @Column(name = "shipped_at", nullable = false)
    private OffsetDateTime shippedAt;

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

    public UUID getShippedBy() {
        return shippedBy;
    }

    public OffsetDateTime getShippedAt() {
        return shippedAt;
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

    public void setShippedBy(UUID shippedBy) {
        this.shippedBy = shippedBy;
    }

    public void setShippedAt(OffsetDateTime shippedAt) {
        this.shippedAt = shippedAt;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
