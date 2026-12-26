package com.weecan.platform.service.tenant;

import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.audit.SecurityAuditWriter;
import com.weecan.platform.model.identity.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** ماژول‌های قابل استفاده tenant را فهرست می‌کند و تغییر وضعیت را با بررسی وابستگی و ممیزی انجام می‌دهد. */
@Service
public class TenantModuleService {
    @PersistenceContext
    private EntityManager entityManager;
    private final AuthorizationService authorization;
    private final AuditWriter audit;
    private final SecurityAuditWriter securityAudit;
    private final TransactionTemplate transaction;

    public TenantModuleService(AuthorizationService authorization, AuditWriter audit,
            SecurityAuditWriter securityAudit, PlatformTransactionManager manager) {
        this.authorization = authorization;
        this.audit = audit;
        this.securityAudit = securityAudit;
        this.transaction = new TransactionTemplate(manager);
    }

    public List<ModuleView> list(TenantContext context, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        if (!authorization.hasTenantWidePermission(context.tenantId(), context.actorId(), "tenant", "tenant.module.read")) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
        List<?> rows = entityManager.createNativeQuery("""
                SELECT registry.module_key, registry.contract_version, registry.status,
                       tenant_module.enabled
                FROM platform_module registry
                LEFT JOIN tenant_module ON tenant_module.module_key = registry.module_key
                  AND tenant_module.tenant_id = ?
                ORDER BY registry.module_key
                """).setParameter(1, context.tenantId().toString()).getResultList();
        return rows.stream().map(value -> {
            Object[] row = (Object[]) value;
            return new ModuleView((String) row[0], (String) row[1], (String) row[2],
                    row[3] != null && (Boolean) row[3]);
        }).toList();
    }

    public void setEnabled(TenantContext context, String moduleKey, boolean enabled, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        if (moduleKey == null || !moduleKey.matches("[a-z][a-z0-9-]{0,99}")) {
            throw new IllegalArgumentException("Invalid module key");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Module update must own its transaction");
        }
        try {
            boolean changed = Boolean.TRUE.equals(transaction.execute(status -> {
                if (!authorization.hasTenantWidePermission(context.tenantId(), context.actorId(),
                        "tenant", "tenant.module.manage") || !context.mfaVerified()) {
                    return false;
                }
                entityManager.createNativeQuery("SELECT id FROM tenant WHERE id = ? FOR UPDATE")
                        .setParameter(1, context.tenantId().toString()).getSingleResult();
                List<?> moduleRows = entityManager.createNativeQuery("""
                        SELECT module_key, status FROM platform_module WHERE module_key = ?
                        """).setParameter(1, moduleKey).getResultList();
                if (moduleRows.isEmpty()) throw new IllegalArgumentException("Unknown module");
                Object[] moduleRow = (Object[]) moduleRows.getFirst();
                RegistryModule module = new RegistryModule((String) moduleRow[0], (String) moduleRow[1]);
                if (!"ACTIVE".equals(module.status())) {
                    throw new IllegalArgumentException("Module is not available");
                }
                if (SetModules.CORE.contains(moduleKey) && !enabled) {
                    throw new IllegalArgumentException("Core modules cannot be disabled");
                }
                if (enabled) {
                    ensureHardDependenciesEnabled(context.tenantId(), moduleKey);
                } else {
                    ensureNoEnabledDependents(context.tenantId(), moduleKey);
                }
                int rows = entityManager.createNativeQuery("""
                        INSERT INTO tenant_module (tenant_id, module_key, enabled) VALUES (?, ?, ?)
                        ON DUPLICATE KEY UPDATE enabled = VALUES(enabled)
                        """).setParameter(1, context.tenantId().toString()).setParameter(2, moduleKey)
                        .setParameter(3, enabled).executeUpdate();
                if (rows > 0) {
                    audit.append(new AuditEvent(context.tenantId(), context.actorId(),
                            enabled ? AuditEvent.Action.MODULE_ENABLED : AuditEvent.Action.MODULE_DISABLED,
                            AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.MODULE, null, correlationId));
                }
                return true;
            }));
            if (!changed) {
                recordDenied(context, correlationId);
                throw new AccessDeniedException("Operation denied");
            }
        } catch (AccessDeniedException denied) {
            throw denied;
        }
    }

    private void ensureHardDependenciesEnabled(UUID tenantId, String moduleKey) {
        List<?> rows = entityManager.createNativeQuery("""
                SELECT dependency.dependency_key FROM module_dependency dependency
                LEFT JOIN tenant_module enabled ON enabled.tenant_id = ?
                  AND enabled.module_key = dependency.dependency_key AND enabled.enabled = TRUE
                WHERE dependency.module_key = ? AND dependency.dependency_type = 'HARD'
                  AND enabled.module_key IS NULL
                """).setParameter(1, tenantId.toString()).setParameter(2, moduleKey).getResultList();
        List<String> missing = rows.stream().map(String.class::cast).toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Missing hard module dependencies: " + String.join(",", missing));
        }
    }

    private void ensureNoEnabledDependents(UUID tenantId, String moduleKey) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM module_dependency dependency
                JOIN tenant_module enabled ON enabled.tenant_id = ?
                  AND enabled.module_key = dependency.module_key AND enabled.enabled = TRUE
                WHERE dependency.dependency_key = ? AND dependency.dependency_type = 'HARD'
                """).setParameter(1, tenantId.toString()).setParameter(2, moduleKey).getSingleResult();
        if (count.longValue() > 0) {
            throw new IllegalArgumentException("Enabled modules depend on this module");
        }
    }

    private void recordDenied(TenantContext context, UUID correlationId) {
        transaction.executeWithoutResult(status -> securityAudit.appendModuleChangeDenied(
                context.tenantId(), context.actorId(), correlationId));
    }

    private record RegistryModule(String key, String status) { }
    private static final class SetModules {
        private static final java.util.Set<String> CORE = java.util.Set.of("tenant", "identity", "audit", "settings");
    }

    public record ModuleView(String key, String contractVersion, String status, boolean enabled) { }
}
