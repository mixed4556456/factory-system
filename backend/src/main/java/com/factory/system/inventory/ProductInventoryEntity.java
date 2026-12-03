package com.factory.system.inventory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** product_inventory 表映射（R14 成品库存，身份=product_key）。结构由 V11__r13_r14_inventory.sql 定义。 */
@Entity
@Table(name = "product_inventory")
public class ProductInventoryEntity {

    @Id
    private UUID id;

    /** 规范化身份：SHA-256(规范化名称|规格|来源)，uk 并发安全。 */
    @Column(name = "product_key", nullable = false, length = 64)
    private String productKey;

    @Column(name = "product_name", nullable = false, length = 255)
    private String productName;

    @Column(length = 255)
    private String spec;

    @Column(length = 255)
    private String source;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public UUID getId() {
        return id;
    }

    public String getProductKey() {
        return productKey;
    }

    public String getProductName() {
        return productName;
    }

    public String getSpec() {
        return spec;
    }

    public String getSource() {
        return source;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void setProductKey(String productKey) {
        this.productKey = productKey;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public void setSpec(String spec) {
        this.spec = spec;
    }

    public void setSource(String source) {
        this.source = source;
    }
}
