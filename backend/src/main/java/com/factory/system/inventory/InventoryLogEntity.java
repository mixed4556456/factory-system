package com.factory.system.inventory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** inventory_log 表映射（R13/R14 库存流水，before/delta/after 留痕）。结构由 V11__r13_r14_inventory.sql 定义。 */
@Entity
@Table(name = "inventory_log")
public class InventoryLogEntity {

    public static final String TYPE_PART = "PART";
    public static final String TYPE_PRODUCT = "PRODUCT";

    @Id
    private UUID id;

    /** PART / PRODUCT。 */
    @Column(name = "inventory_type", nullable = false, length = 8)
    private String inventoryType;

    @Column(name = "inventory_id", nullable = false)
    private UUID inventoryId;

    @Column(name = "part_id")
    private UUID partId;

    @Column(name = "product_key", length = 64)
    private String productKey;

    @Column(nullable = false)
    private Integer delta;

    @Column(name = "before_quantity", nullable = false)
    private Integer beforeQuantity;

    @Column(name = "after_quantity", nullable = false)
    private Integer afterQuantity;

    @Column(nullable = false, length = 255)
    private String reason;

    @Column(name = "operator_id", nullable = false)
    private UUID operatorId;

    @Column(name = "operated_at", nullable = false)
    private OffsetDateTime operatedAt;

    public UUID getId() {
        return id;
    }

    public String getInventoryType() {
        return inventoryType;
    }

    public UUID getInventoryId() {
        return inventoryId;
    }

    public UUID getPartId() {
        return partId;
    }

    public String getProductKey() {
        return productKey;
    }

    public Integer getDelta() {
        return delta;
    }

    public Integer getBeforeQuantity() {
        return beforeQuantity;
    }

    public Integer getAfterQuantity() {
        return afterQuantity;
    }

    public String getReason() {
        return reason;
    }

    public UUID getOperatorId() {
        return operatorId;
    }

    public OffsetDateTime getOperatedAt() {
        return operatedAt;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void setInventoryType(String inventoryType) {
        this.inventoryType = inventoryType;
    }

    public void setInventoryId(UUID inventoryId) {
        this.inventoryId = inventoryId;
    }

    public void setPartId(UUID partId) {
        this.partId = partId;
    }

    public void setProductKey(String productKey) {
        this.productKey = productKey;
    }

    public void setDelta(Integer delta) {
        this.delta = delta;
    }

    public void setBeforeQuantity(Integer beforeQuantity) {
        this.beforeQuantity = beforeQuantity;
    }

    public void setAfterQuantity(Integer afterQuantity) {
        this.afterQuantity = afterQuantity;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public void setOperatorId(UUID operatorId) {
        this.operatorId = operatorId;
    }

    public void setOperatedAt(OffsetDateTime operatedAt) {
        this.operatedAt = operatedAt;
    }
}
