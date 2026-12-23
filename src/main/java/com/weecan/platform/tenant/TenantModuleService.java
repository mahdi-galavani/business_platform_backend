package com.weecan.platform.tenant;

import com.weecan.platform.access.AuthorizationService;
import com.weecan.platform.audit.AuditEvent;
import com.weecan.platform.audit.AuditWriter;
import com.weecan.platform.audit.SecurityAuditWriter;
import com.weecan.platform.identity.TenantContext;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TenantModuleService {
    private final JdbcTemplate jdbc;
    private final AuthorizationService authorization;
    private final AuditWriter audit;
    private final SecurityAuditWriter securityAudit;
    private final TransactionTemplate transaction;

    public TenantModuleService(JdbcTemplate jdbc, AuthorizationService authorization, AuditWriter audit,
            SecurityAuditWriter securityAudit, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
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
        return jdbc.query("""
                SELECT registry.module_key, registry.contract_version, registry.status,
                       tenant_module.enabled
                FROM platform_module registry
                LEFT JOIN tenant_module ON tenant_module.module_key = registry.module_key
                  AND tenant_module.tenant_id = ?
                ORDER BY registry.module_key
                """, (row, index) -> new ModuleView(row.getString("module_key"),
                row.getString("contract_version"), row.getString("status"), row.getBoolean("enabled")),
                context.tenantId().toString());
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
                jdbc.queryForObject("SELECT id FROM tenant WHERE id = ? FOR UPDATE",
                        (row, index) -> row.getString(1), context.tenantId().toString());
                RegistryModule module = jdbc.query("""
                        SELECT module_key, status FROM platform_module WHERE module_key = ?
                        """, (row, index) -> new RegistryModule(row.getString("module_key"), row.getString("status")),
                        moduleKey).stream().findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown module"));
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
                int rows = jdbc.update("""
                        INSERT INTO tenant_module (tenant_id, module_key, enabled) VALUES (?, ?, ?)
                        ON DUPLICATE KEY UPDATE enabled = VALUES(enabled)
                        """, context.tenantId().toString(), moduleKey, enabled);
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
        List<String> missing = jdbc.query("""
                SELECT dependency.dependency_key FROM module_dependency dependency
                LEFT JOIN tenant_module enabled ON enabled.tenant_id = ?
                  AND enabled.module_key = dependency.dependency_key AND enabled.enabled = TRUE
                WHERE dependency.module_key = ? AND dependency.dependency_type = 'HARD'
                  AND enabled.module_key IS NULL
                """, (row, index) -> row.getString(1), tenantId.toString(), moduleKey);
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Missing hard module dependencies: " + String.join(",", missing));
        }
    }

    private void ensureNoEnabledDependents(UUID tenantId, String moduleKey) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM module_dependency dependency
                JOIN tenant_module enabled ON enabled.tenant_id = ?
                  AND enabled.module_key = dependency.module_key AND enabled.enabled = TRUE
                WHERE dependency.dependency_key = ? AND dependency.dependency_type = 'HARD'
                """, Integer.class, tenantId.toString(), moduleKey);
        if (count != null && count > 0) {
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
