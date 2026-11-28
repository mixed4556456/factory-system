package com.factory.system.production;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** production_task 表映射（R07/R08）。结构由 V8__r07_production.sql 定义。 */
@Entity
@Table(name = "production_task")
public class ProductionTaskEntity {

    @Id
    private UUID id;

    @Column(name = "task_no", nullable = false, length = 32)
    private String taskNo;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "part_id", nullable = false)
    private UUID partId;

    @Column(nullable = false, length = 128)
    private String process;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "price_visible", nullable = false)
    private boolean priceVisible;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public String getTaskNo() {
        return taskNo;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getPartId() {
        return partId;
    }

    public String getProcess() {
        return process;
    }

    public UUID getDepartmentId() {
        return departmentId;
    }

    public UUID getEmployeeId() {
        return employeeId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public boolean isPriceVisible() {
        return priceVisible;
    }

    public LocalDate getDueDate() {
        return dueDate;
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

    public void setTaskNo(String taskNo) {
        this.taskNo = taskNo;
    }

    public void setOrderId(UUID orderId) {
        this.orderId = orderId;
    }

    public void setPartId(UUID partId) {
        this.partId = partId;
    }

    public void setProcess(String process) {
        this.process = process;
    }

    public void setDepartmentId(UUID departmentId) {
        this.departmentId = departmentId;
    }

    public void setEmployeeId(UUID employeeId) {
        this.employeeId = employeeId;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }

    public void setPriceVisible(boolean priceVisible) {
        this.priceVisible = priceVisible;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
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
