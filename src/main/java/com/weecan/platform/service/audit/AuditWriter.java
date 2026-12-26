package com.weecan.platform.service.audit;

import com.weecan.platform.model.audit.AuditEvent;


import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** رویدادهای ممیزی نوع‌بندی‌شده را در همان تراکنش عملیات کسب‌وکار ذخیره می‌کند. */
@Repository
public class AuditWriter {
    @PersistenceContext
    private EntityManager entityManager;
    private final JdbcTemplate provisioningJdbc;
    private final EntityManager provisioningEntityManager;

    public AuditWriter() {
        this.provisioningJdbc = null;
        this.provisioningEntityManager = null;
    }

    /** Dedicated one-shot provisioning still uses its isolated datasource until that unit is migrated. */
    public AuditWriter(JdbcTemplate provisioningJdbc) {
        this.provisioningJdbc = Objects.requireNonNull(provisioningJdbc);
        this.provisioningEntityManager = null;
    }

    public AuditWriter(EntityManager provisioningEntityManager) {
        this.provisioningJdbc = null;
        this.provisioningEntityManager = Objects.requireNonNull(provisioningEntityManager);
    }

    public UUID append(AuditEvent event) {
        Objects.requireNonNull(event, "event");
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Audit events require an active transaction on the audit data source");
        }
        var eventId = UuidCreator.getTimeOrderedEpoch();
        String actorId = toStringOrNull(event.actorId());
        String resourceId = toStringOrNull(event.resourceId());
        if (provisioningJdbc != null) {
            provisioningJdbc.update("""
                    INSERT INTO audit_log
                        (tenant_id, id, actor_id, action, outcome, resource_type, resource_id, correlation_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, event.tenantId().toString(), eventId.toString(), actorId, event.action().name(),
                    event.outcome().name(), event.resourceType().name(), resourceId, event.correlationId().toString());
            return eventId;
        }
        EntityManager target = provisioningEntityManager != null ? provisioningEntityManager : entityManager;
        target.createNativeQuery("""
                INSERT INTO audit_log
                    (tenant_id, id, actor_id, action, outcome, resource_type, resource_id, correlation_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .setParameter(1, event.tenantId().toString()).setParameter(2, eventId.toString())
                .setParameter(3, actorId).setParameter(4, event.action().name())
                .setParameter(5, event.outcome().name()).setParameter(6, event.resourceType().name())
                .setParameter(7, resourceId).setParameter(8, event.correlationId().toString())
                .executeUpdate();
        return eventId;
    }

    private String toStringOrNull(UUID value) {
        return value == null ? null : value.toString();
    }
}
