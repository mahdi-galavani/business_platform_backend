package com.weecan.platform.service.audit;

import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** رویدادهای امنیتی مانند رد دسترسی، ورود و ابطال نشست را در تراکنش جاری ثبت می‌کند. */
@Repository
public class SecurityAuditWriter {
    @PersistenceContext
    private EntityManager entityManager;
    private final JdbcTemplate identityJdbc;
    private final EntityManager identityEntityManager;

    public SecurityAuditWriter() { this.identityJdbc = null; this.identityEntityManager = null; }

    /** Temporary bridge for the separately configured identity datasource. */
    public SecurityAuditWriter(JdbcTemplate identityJdbc) {
        this.identityJdbc = Objects.requireNonNull(identityJdbc);
        this.identityEntityManager = null;
    }

    public SecurityAuditWriter(EntityManager identityEntityManager) {
        this.identityJdbc = null;
        this.identityEntityManager = Objects.requireNonNull(identityEntityManager);
    }

    public void appendTenantRenameFailure(UUID tenantId, UUID actorId, UUID correlationId, Outcome outcome) {
        Objects.requireNonNull(outcome);
        if (outcome == Outcome.SUCCESS) throw new IllegalArgumentException("Expected failed outcome");
        append(tenantId, actorId, correlationId, "TENANT_RENAMED", outcome);
    }

    public void appendAuthentication(UUID tenantId, UUID actorId, UUID correlationId, Outcome outcome) {
        append(tenantId, actorId, correlationId, "AUTHENTICATION", outcome);
    }

    public void appendModuleChangeDenied(UUID tenantId, UUID actorId, UUID correlationId) {
        append(tenantId, actorId, correlationId, "MODULE_CHANGE", Outcome.DENIED);
    }

    public void appendAccessManagementDenied(UUID tenantId, UUID actorId, UUID correlationId) {
        append(tenantId, actorId, correlationId, "ACCESS_MANAGEMENT", Outcome.DENIED);
    }

    public void appendSessionRevoked(UUID tenantId, UUID actorId, UUID correlationId) {
        append(tenantId, actorId, correlationId, "SESSION_REVOKED", Outcome.SUCCESS);
    }

    public void appendMfaEvent(UUID tenantId, UUID actorId, UUID correlationId, Outcome outcome) {
        append(tenantId, actorId, correlationId, "MFA_ENROLLMENT", outcome);
    }

    private void append(UUID tenantId, UUID actorId, UUID correlationId, String action, Outcome outcome) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(correlationId);
        Objects.requireNonNull(outcome);
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Security audit requires an active transaction");
        }
        String id = UuidCreator.getTimeOrderedEpoch().toString();
        String actor = actorId == null ? null : actorId.toString();
        if (identityJdbc != null) {
            identityJdbc.update("""
                    INSERT INTO security_audit_log (id, claimed_tenant_id, actor_id, action, outcome, correlation_id)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, id, tenantId.toString(), actor, action, outcome.name(), correlationId.toString());
            return;
        }
        EntityManager target = identityEntityManager != null ? identityEntityManager : entityManager;
        target.createNativeQuery("""
                INSERT INTO security_audit_log (id, claimed_tenant_id, actor_id, action, outcome, correlation_id)
                VALUES (?, ?, ?, ?, ?, ?)
                """)
                .setParameter(1, id)
                .setParameter(2, tenantId.toString())
                .setParameter(3, actor)
                .setParameter(4, action).setParameter(5, outcome.name())
                .setParameter(6, correlationId.toString()).executeUpdate();
    }

    public enum Outcome { SUCCESS, DENIED, FAILURE }
}
