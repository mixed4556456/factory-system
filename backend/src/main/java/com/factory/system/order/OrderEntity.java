package com.factory.system.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** orders 表映射（R03，M 单产品）。结构由 V5__r03_orders.sql 定义。 */
@Entity
@Table(name = "orders")
public class OrderEntity {

    @Id
    private UUID id;

    @Column(name = "order_no", nullable = false, length = 32)
    private String orderNo;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "part_id", nullable = false)
    private UUID partId;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(length = 255)
    private String spec;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(length = 500)
    private String note;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    /** R10：管理员是否已下发包装。 */
    @Column(name = "packaging_dispatched", nullable = false)
    private boolean packagingDispatched;

    /** R11：管理员是否已触发发货。 */
    @Column(name = "shipping_triggered", nullable = false)
    private boolean shippingTriggered;

    public UUID getId() {
        return id;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public UUID getCustomerId() {
        return customerId;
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

    public String getSpec() {
        return spec;
    }

    public LocalDate getDueDate() {
        return dueDate;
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

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public void setCustomerId(UUID customerId) {
        this.customerId = customerId;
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

    public void setSpec(String spec) {
        this.spec = spec;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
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

    public boolean isPackagingDispatched() {
        return packagingDispatched;
    }

    public void setPackagingDispatched(boolean packagingDispatched) {
        this.packagingDispatched = packagingDispatched;
    }

    public boolean isShippingTriggered() {
        return shippingTriggered;
    }

    public void setShippingTriggered(boolean shippingTriggered) {
        this.shippingTriggered = shippingTriggered;
    }
}
