package com.weecan.platform.service.tenant;

import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.audit.SecurityAuditWriter;
import com.weecan.platform.model.identity.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** نام عملیاتی tenant را با بررسی مجوز تغییر می‌دهد و رویداد موفقیت یا شکست را ممیزی می‌کند. */
@Service
public class TenantProfileService {
    @PersistenceContext
    private EntityManager entityManager;
    private final JdbcTemplate fixtureJdbc;
    private final AuditWriter auditWriter;
    private final SecurityAuditWriter securityAuditWriter;
    private final TransactionTemplate transaction;

    @Autowired
    public TenantProfileService(AuditWriter auditWriter,
            SecurityAuditWriter securityAuditWriter, PlatformTransactionManager transactionManager) {
        this.fixtureJdbc = null;
        this.auditWriter = auditWriter;
        this.securityAuditWriter = securityAuditWriter;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Compatibility constructor for existing isolated JDBC integration fixtures. */
    public TenantProfileService(JdbcTemplate jdbc, AuditWriter auditWriter,
            SecurityAuditWriter securityAuditWriter, PlatformTransactionManager transactionManager) {
        this.fixtureJdbc = Objects.requireNonNull(jdbc);
        this.auditWriter = auditWriter;
        this.securityAuditWriter = securityAuditWriter;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public void rename(UUID tenantId, UUID actorId, String name, UUID correlationId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(correlationId, "correlationId");
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Tenant rename must be invoked without an existing transaction");
        }
        try {
            if (name == null || name.isBlank() || name.strip().length() > 200) {
                throw new IllegalArgumentException("Invalid tenant name");
            }
            boolean updated = Boolean.TRUE.equals(transaction.execute(status -> {
                int rows = fixtureJdbc != null ? fixtureJdbc.update("""
                        UPDATE tenant SET name = ?
                        WHERE id = ? AND status = 'ACTIVE' AND EXISTS (
                          SELECT 1 FROM tenant_membership membership
                          JOIN app_user actor ON actor.id = membership.user_id AND actor.enabled = TRUE
                          JOIN tenant_module module ON module.tenant_id = membership.tenant_id
                            AND module.module_key = 'tenant' AND module.enabled = TRUE
                          JOIN platform_module registry ON registry.module_key = module.module_key AND registry.status = 'ACTIVE'
                          JOIN membership_role assignment ON assignment.tenant_id = membership.tenant_id
                            AND assignment.user_id = membership.user_id
                          JOIN role_permission permission ON permission.tenant_id = assignment.tenant_id
                            AND permission.role_id = assignment.role_id
                          JOIN platform_permission catalog ON catalog.permission_key = permission.permission_key
                            AND catalog.module_key = module.module_key AND catalog.status = 'ACTIVE'
                          WHERE membership.tenant_id = tenant.id AND membership.user_id = ?
                            AND membership.active = TRUE AND permission.permission_key = 'tenant.profile.update'
                            AND permission.scope = 'ALL'
                        )
                        """, name.strip(), tenantId.toString(), actorId.toString())
                        : entityManager.createNativeQuery("""
                        UPDATE tenant SET name = ?
                        WHERE id = ? AND status = 'ACTIVE' AND EXISTS (
                          SELECT 1 FROM tenant_membership membership
                          JOIN app_user actor ON actor.id = membership.user_id AND actor.enabled = TRUE
                          JOIN tenant_module module ON module.tenant_id = membership.tenant_id
                            AND module.module_key = 'tenant' AND module.enabled = TRUE
                          JOIN platform_module registry ON registry.module_key = module.module_key AND registry.status = 'ACTIVE'
                          JOIN membership_role assignment ON assignment.tenant_id = membership.tenant_id
                            AND assignment.user_id = membership.user_id
                          JOIN role_permission permission ON permission.tenant_id = assignment.tenant_id
                            AND permission.role_id = assignment.role_id
                          JOIN platform_permission catalog ON catalog.permission_key = permission.permission_key
                            AND catalog.module_key = module.module_key AND catalog.status = 'ACTIVE'
                          WHERE membership.tenant_id = tenant.id AND membership.user_id = ?
                            AND membership.active = TRUE AND permission.permission_key = 'tenant.profile.update'
                            AND permission.scope = 'ALL'
                        )
                        """).setParameter(1, name.strip()).setParameter(2, tenantId.toString())
                        .setParameter(3, actorId.toString()).executeUpdate();
                if (rows == 0) {
                    return false;
                }
                int profileRows = fixtureJdbc != null
                        ? fixtureJdbc.update("UPDATE tenant_branding_profile SET display_name = ? WHERE tenant_id = ?",
                                name.strip(), tenantId.toString())
                        : entityManager.createNativeQuery("UPDATE tenant_branding_profile SET display_name = ? WHERE tenant_id = ?")
                        .setParameter(1, name.strip()).setParameter(2, tenantId.toString()).executeUpdate();
                if (profileRows != 1) {
                    throw new IllegalStateException("Tenant branding profile is missing");
                }
                auditWriter.append(new AuditEvent(tenantId, actorId, AuditEvent.Action.TENANT_RENAMED,
                        AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.TENANT, tenantId, correlationId));
                return true;
            }));
            if (!updated) {
                recordFailure(tenantId, actorId, correlationId, SecurityAuditWriter.Outcome.DENIED);
                throw new AccessDeniedException("Operation denied");
            }
        } catch (AccessDeniedException denied) {
            throw denied;
        } catch (RuntimeException failure) {
            try {
                recordFailure(tenantId, actorId, correlationId, SecurityAuditWriter.Outcome.FAILURE);
            } catch (RuntimeException auditFailure) {
                failure.addSuppressed(auditFailure);
            }
            throw failure;
        }
    }

    public void rename(TenantContext context, String name, UUID correlationId) {
        Objects.requireNonNull(context, "context");
        rename(context.tenantId(), context.actorId(), name, correlationId);
    }

    private void recordFailure(UUID tenantId, UUID actorId, UUID correlationId, SecurityAuditWriter.Outcome outcome) {
        transaction.executeWithoutResult(status -> securityAuditWriter.appendTenantRenameFailure(
                tenantId, actorId, correlationId, outcome));
    }
}
