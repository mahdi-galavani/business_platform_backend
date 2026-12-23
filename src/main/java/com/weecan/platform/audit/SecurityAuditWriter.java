package com.weecan.platform.audit;

import com.github.f4b6a3.uuid.UuidCreator;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository
public class SecurityAuditWriter {
    private final JdbcTemplate jdbcTemplate;

    public SecurityAuditWriter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void appendTenantRenameFailure(UUID tenantId, UUID actorId, UUID correlationId, Outcome outcome) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(correlationId, "correlationId");
        Objects.requireNonNull(outcome, "outcome");
        if (outcome == Outcome.SUCCESS) {
            throw new IllegalArgumentException("A failed rename cannot have a successful outcome");
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(jdbcTemplate.getDataSource())) {
            throw new IllegalStateException("Security audit requires an active transaction on its data source");
        }
        jdbcTemplate.update("""
                INSERT INTO security_audit_log (id, claimed_tenant_id, actor_id, action, outcome, correlation_id)
                VALUES (?, ?, ?, 'TENANT_RENAMED', ?, ?)
                """, UuidCreator.getTimeOrderedEpoch().toString(), tenantId.toString(), actorId.toString(),
                outcome.name(), correlationId.toString());
    }

    public void appendAuthentication(UUID tenantId, UUID actorId, UUID correlationId, Outcome outcome) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(correlationId, "correlationId");
        Objects.requireNonNull(outcome, "outcome");
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(jdbcTemplate.getDataSource())) {
            throw new IllegalStateException("Security audit requires an active transaction on its data source");
        }
        jdbcTemplate.update("""
                INSERT INTO security_audit_log (id, claimed_tenant_id, actor_id, action, outcome, correlation_id)
                VALUES (?, ?, ?, 'AUTHENTICATION', ?, ?)
                """, UuidCreator.getTimeOrderedEpoch().toString(), tenantId.toString(),
                actorId == null ? null : actorId.toString(), outcome.name(), correlationId.toString());
    }

    public void appendModuleChangeDenied(UUID tenantId, UUID actorId, UUID correlationId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(correlationId, "correlationId");
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(jdbcTemplate.getDataSource())) {
            throw new IllegalStateException("Security audit requires an active transaction on its data source");
        }
        jdbcTemplate.update("""
                INSERT INTO security_audit_log (id, claimed_tenant_id, actor_id, action, outcome, correlation_id)
                VALUES (?, ?, ?, 'MODULE_CHANGE', 'DENIED', ?)
                """, UuidCreator.getTimeOrderedEpoch().toString(), tenantId.toString(), actorId.toString(),
                correlationId.toString());
    }

    public void appendAccessManagementDenied(UUID tenantId, UUID actorId, UUID correlationId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(correlationId, "correlationId");
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(jdbcTemplate.getDataSource())) {
            throw new IllegalStateException("Security audit requires an active transaction on its data source");
        }
        jdbcTemplate.update("""
                INSERT INTO security_audit_log (id, claimed_tenant_id, actor_id, action, outcome, correlation_id)
                VALUES (?, ?, ?, 'ACCESS_MANAGEMENT', 'DENIED', ?)
                """, UuidCreator.getTimeOrderedEpoch().toString(), tenantId.toString(), actorId.toString(),
                correlationId.toString());
    }

    public void appendSessionRevoked(UUID tenantId, UUID actorId, UUID correlationId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(correlationId, "correlationId");
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(jdbcTemplate.getDataSource())) {
            throw new IllegalStateException("Security audit requires an active transaction on its data source");
        }
        jdbcTemplate.update("""
                INSERT INTO security_audit_log (id, claimed_tenant_id, actor_id, action, outcome, correlation_id)
                VALUES (?, ?, ?, 'SESSION_REVOKED', 'SUCCESS', ?)
                """, UuidCreator.getTimeOrderedEpoch().toString(), tenantId.toString(),
                actorId == null ? null : actorId.toString(), correlationId.toString());
    }

    public void appendMfaEvent(UUID tenantId, UUID actorId, UUID correlationId, Outcome outcome) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(correlationId, "correlationId");
        Objects.requireNonNull(outcome, "outcome");
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(jdbcTemplate.getDataSource())) {
            throw new IllegalStateException("Security audit requires an active transaction on its data source");
        }
        jdbcTemplate.update("""
                INSERT INTO security_audit_log (id, claimed_tenant_id, actor_id, action, outcome, correlation_id)
                VALUES (?, ?, ?, 'MFA_ENROLLMENT', ?, ?)
                """, UuidCreator.getTimeOrderedEpoch().toString(), tenantId.toString(), actorId.toString(),
                outcome.name(), correlationId.toString());
    }

    public enum Outcome { SUCCESS, DENIED, FAILURE }
}
