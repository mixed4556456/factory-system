package com.factory.system.master;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "part")
public class PartEntity {

    @Id
    private UUID id;

    @Column(name = "part_no", nullable = false, length = 64)
    private String partNo;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(length = 255)
    private String spec;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public String getPartNo() {
        return partNo;
    }

    public String getName() {
        return name;
    }

    public String getSpec() {
        return spec;
    }

    public boolean isActive() {
        return active;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void setPartNo(String partNo) {
        this.partNo = partNo;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setSpec(String spec) {
        this.spec = spec;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
