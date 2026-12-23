package com.weecan.platform.audit;

import com.github.f4b6a3.uuid.UuidCreator;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository
public class AuditWriter {
    private final JdbcTemplate jdbcTemplate;

    public AuditWriter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public UUID append(AuditEvent event) {
        Objects.requireNonNull(event, "event");
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(jdbcTemplate.getDataSource())) {
            throw new IllegalStateException("Audit events require an active transaction on the audit data source");
        }
        var eventId = UuidCreator.getTimeOrderedEpoch();
        jdbcTemplate.update("""
                INSERT INTO audit_log
                    (tenant_id, id, actor_id, action, outcome, resource_type, resource_id, correlation_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, event.tenantId().toString(), eventId.toString(),
                toStringOrNull(event.actorId()), event.action().name(), event.outcome().name(),
                event.resourceType().name(), toStringOrNull(event.resourceId()), event.correlationId().toString());
        return eventId;
    }

    private String toStringOrNull(UUID value) {
        return value == null ? null : value.toString();
    }
}
