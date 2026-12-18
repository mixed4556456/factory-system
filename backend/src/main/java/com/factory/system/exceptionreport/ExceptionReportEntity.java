package com.factory.system.exceptionreport;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** exception_report 表映射（R22，A29）。M 只创建与查询；处理流/关闭属 F。 */
@Entity
@Table(name = "exception_report")
public class ExceptionReportEntity {

    @Id
    private UUID id;

    @Column(name = "reported_by", nullable = false)
    private UUID reportedBy;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(name = "resource_type", nullable = false, length = 32)
    private String resourceType;

    @Column(name = "resource_id", nullable = false)
    private UUID resourceId;

    @Column(nullable = false, length = 500)
    private String description;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "admin_reply")
    private String adminReply;

    @Column(name = "admin_reply_by")
    private UUID adminReplyBy;

    @Column(name = "admin_reply_at")
    private OffsetDateTime adminReplyAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getReportedBy() {
        return reportedBy;
    }

    public void setReportedBy(UUID reportedBy) {
        this.reportedBy = reportedBy;
    }

    public UUID getDepartmentId() {
        return departmentId;
    }

    public void setDepartmentId(UUID departmentId) {
        this.departmentId = departmentId;
    }

    public String getResourceType() {
        return resourceType;
    }

    public void setResourceType(String resourceType) {
        this.resourceType = resourceType;
    }

    public UUID getResourceId() {
        return resourceId;
    }

    public void setResourceId(UUID resourceId) {
        this.resourceId = resourceId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getAdminReply() {
        return adminReply;
    }

    public void setAdminReply(String adminReply) {
        this.adminReply = adminReply;
    }

    public UUID getAdminReplyBy() {
        return adminReplyBy;
    }

    public void setAdminReplyBy(UUID adminReplyBy) {
        this.adminReplyBy = adminReplyBy;
    }

    public OffsetDateTime getAdminReplyAt() {
        return adminReplyAt;
    }

    public void setAdminReplyAt(OffsetDateTime adminReplyAt) {
        this.adminReplyAt = adminReplyAt;
    }
}
