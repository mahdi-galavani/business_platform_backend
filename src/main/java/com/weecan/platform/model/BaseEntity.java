package com.weecan.platform.model;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import java.time.Instant;

/** Shared persistence metadata for records that need creation and update attribution. */
@MappedSuperclass
public abstract class BaseEntity {
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "created_by", length = 36, updatable = false)
    private String createdBy;

    @Column(name = "updated_by", length = 36)
    private String updatedBy;

    @Column(name = "ip", length = 45)
    private String ip;

    protected BaseEntity() { }

    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getCreatedBy() { return createdBy; }
    public String getUpdatedBy() { return updatedBy; }
    public String getIp() { return ip; }

    protected void markCreated(String actorId, String clientIp) {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
        createdBy = actorId;
        updatedBy = actorId;
        ip = clientIp;
    }

    protected void markUpdated(String actorId, String clientIp) {
        updatedAt = Instant.now();
        updatedBy = actorId;
        ip = clientIp;
    }
}
