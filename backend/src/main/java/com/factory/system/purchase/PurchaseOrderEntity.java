package com.factory.system.purchase;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 采购单（R04 M：一订单一采购单、单配件、手选供应商、价格快照）。 */
@Entity
@Table(name = "purchase_order")
public class PurchaseOrderEntity {

    @Id
    private UUID id;

    @Column(name = "purchase_no", nullable = false, length = 32)
    private String purchaseNo;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "part_id", nullable = false)
    private UUID partId;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(length = 255)
    private String note;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public String getPurchaseNo() {
        return purchaseNo;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getPartId() {
        return partId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public String getNote() {
        return note;
    }

    public String getStatus() {
        return status;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void setPurchaseNo(String purchaseNo) {
        this.purchaseNo = purchaseNo;
    }

    public void setOrderId(UUID orderId) {
        this.orderId = orderId;
    }

    public void setSupplierId(UUID supplierId) {
        this.supplierId = supplierId;
    }

    public void setPartId(UUID partId) {
        this.partId = partId;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setCreatedBy(UUID createdBy) {
        this.createdBy = createdBy;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
