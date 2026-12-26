package com.weecan.platform.model.audit;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/** رویداد ممیزی عادی tenant را با شناسه رویداد، actor، نتیجه و منبع نگه می‌دارد. */
@Entity(name = "AuditLogEntity")
@Table(name = "audit_log")
public class AuditLogEntity {
    @EmbeddedId
    private AuditLogId id;
    @Column(name = "actor_id", length = 36, columnDefinition = "char(36)")
    private String actorId;
    @Column(name = "action", nullable = false, length = 150)
    private String action;
    @Column(name = "outcome", nullable = false, length = 16)
    private String outcome;
    @Column(name = "resource_type", nullable = false, length = 100)
    private String resourceType;
    @Column(name = "resource_id", length = 36, columnDefinition = "char(36)")
    private String resourceId;
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
    @Column(name = "correlation_id", length = 36, columnDefinition = "char(36)")
    private String correlationId;

    protected AuditLogEntity() {
    }

    @jakarta.persistence.Embeddable
    public static class AuditLogId implements Serializable {
        @Column(name = "tenant_id", length = 36, columnDefinition = "char(36)")
        private String tenantId;
        @Column(name = "id", length = 36, columnDefinition = "char(36)")
        private String id;

        protected AuditLogId() {
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof AuditLogId x
                    && Objects.equals(tenantId, x.tenantId) && Objects.equals(id, x.id);
        }

        @Override
        public int hashCode() {
            return Objects.hash(tenantId, id);
        }
    }
}
