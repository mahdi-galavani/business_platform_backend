package com.weecan.platform.service.tenant;

import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.audit.SecurityAuditWriter;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import com.weecan.platform.service.access.AuthorizationService;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** نقش‌های tenant و مجوزهایشان را مدیریت می‌کند و تخصیص نقش را با کنترل دسترسی و ممیزی انجام می‌دهد. */
@Service
public class TenantAccessService {
    private final JpaQueries queries;
    private final AuthorizationService authorization;
    private final AuditWriter audit;
    private final SecurityAuditWriter securityAudit;
    private final TransactionTemplate transaction;

    public TenantAccessService(JpaQueries queries, AuthorizationService authorization, AuditWriter audit,
            SecurityAuditWriter securityAudit, PlatformTransactionManager manager) {
        this.queries = queries;
        this.authorization = authorization;
        this.audit = audit;
        this.securityAudit = securityAudit;
        this.transaction = new TransactionTemplate(manager);
    }

    public List<RoleView> roles(TenantContext context, UUID correlationId) {
        requireManager(context, correlationId);
        return queries.list("""
                SELECT role.id, role.role_key, permission.permission_key, permission.scope
                FROM tenant_role role
                LEFT JOIN role_permission permission ON permission.tenant_id = role.tenant_id
                  AND permission.role_id = role.id
                WHERE role.tenant_id = ? ORDER BY role.role_key, permission.permission_key
                """, row -> new RoleView(UUID.fromString((String) row[0]), (String) row[1],
                (String) row[2], (String) row[3]), context.tenantId().toString());
    }

    /** فهرست مجوزهای فعال ثبت‌شده به همراه ماژول و فعال بودن آن ماژول برای سازمان. */
    public List<PermissionView> permissions(TenantContext context, UUID correlationId) {
        requireManager(context, correlationId);
        return queries.list("""
                SELECT permission.permission_key, permission.module_key, permission.description,
                       COALESCE(module.enabled, FALSE)
                FROM platform_permission permission
                JOIN platform_module registry ON registry.module_key = permission.module_key
                  AND registry.status = 'ACTIVE'
                LEFT JOIN tenant_module module ON module.tenant_id = ?
                  AND module.module_key = permission.module_key
                WHERE permission.status = 'ACTIVE'
                ORDER BY permission.module_key, permission.permission_key
                """, row -> new PermissionView((String) row[0], (String) row[1], (String) row[2],
                truthy(row[3])), context.tenantId().toString());
    }

    public UUID createRole(TenantContext context, String roleKey, List<String> permissionKeys, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        if (roleKey == null || !roleKey.matches("[a-z][a-z0-9_-]{1,99}") || java.util.Set.of("tenant_admin", "customer").contains(roleKey)) {
            throw new IllegalArgumentException("Invalid or reserved role key");
        }
        UUID roleId = com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch();
        boolean created = Boolean.TRUE.equals(transaction.execute(status -> {
            if (!hasManagerPermission(context)) {
                return false;
            }
            lockTenant(context.tenantId());
            Set<String> permissions = validatePermissions(context.tenantId(), permissionKeys);
            queries.update("INSERT INTO tenant_role (tenant_id, id, role_key) VALUES (?, ?, ?)",
                    context.tenantId().toString(), roleId.toString(), roleKey);
            insertPermissions(context.tenantId(), roleId, permissions);
            audit.append(new AuditEvent(context.tenantId(), context.actorId(),
                    AuditEvent.Action.PERMISSION_CHANGED, AuditEvent.Outcome.SUCCESS,
                    AuditEvent.ResourceType.ROLE, roleId, correlationId));
            return true;
        }));
        if (!created) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
        return roleId;
    }

    public void assignRole(TenantContext context, UUID userId, UUID roleId, boolean assigned, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(roleId);
        Objects.requireNonNull(correlationId);
        if (userId.equals(context.actorId())) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Role assignment must own its transaction");
        }
        boolean changed = Boolean.TRUE.equals(transaction.execute(status -> {
            if (!hasManagerPermission(context)) {
                return false;
            }
            lockTenant(context.tenantId());
            long target = queries.count("""
                    SELECT COUNT(*) FROM tenant_membership membership
                    JOIN app_user ON app_user.id = membership.user_id AND app_user.enabled = TRUE
                    WHERE membership.tenant_id = ? AND membership.user_id = ? AND membership.active = TRUE
                      AND membership.removed_at IS NULL
                    """, context.tenantId().toString(), userId.toString());
            long role = queries.count("SELECT COUNT(*) FROM tenant_role WHERE tenant_id = ? AND id = ?",
                    context.tenantId().toString(), roleId.toString());
            if (target != 1 || role != 1) {
                throw new IllegalArgumentException("Member or role not found");
            }
            if ("tenant_admin".equals(queries.scalar(
                    "SELECT role_key FROM tenant_role WHERE tenant_id = ? AND id = ?",
                    context.tenantId().toString(), roleId.toString()))) {
                throw new IllegalArgumentException("Initial administrator role cannot be reassigned or revoked through this API");
            }
            int rows = assigned
                    ? queries.update("INSERT IGNORE INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)",
                            context.tenantId().toString(), userId.toString(), roleId.toString())
                    : queries.update("DELETE FROM membership_role WHERE tenant_id = ? AND user_id = ? AND role_id = ?",
                            context.tenantId().toString(), userId.toString(), roleId.toString());
            if (rows > 0) {
                audit.append(new AuditEvent(context.tenantId(), context.actorId(),
                        assigned ? AuditEvent.Action.ROLE_GRANTED : AuditEvent.Action.ROLE_REVOKED,
                        AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.ROLE, roleId, correlationId));
            }
            return true;
        }));
        if (!changed) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
    }

    public void replaceRolePermissions(TenantContext context, UUID roleId, List<String> permissionKeys,
            UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(roleId);
        Objects.requireNonNull(correlationId);
        boolean updated;
        try {
            updated = Boolean.TRUE.equals(transaction.execute(status -> {
            if (!hasManagerPermission(context)) {
                return false;
            }
            lockTenant(context.tenantId());
            var roleRows = queries.list("SELECT role_key FROM tenant_role WHERE tenant_id = ? AND id = ?",
                    row -> (String) row[0], context.tenantId().toString(), roleId.toString());
            String roleKey = roleRows.stream().findFirst().orElseThrow(() -> new IllegalArgumentException("Role not found"));
            if (java.util.Set.of("tenant_admin", "customer").contains(roleKey)) {
                throw new IllegalArgumentException("Initial administrator role cannot be changed through this API");
            }
            long selfAssigned = queries.count("""
                    SELECT COUNT(*) FROM membership_role WHERE tenant_id = ? AND user_id = ? AND role_id = ?
                    """, context.tenantId().toString(), context.actorId().toString(), roleId.toString());
            if (selfAssigned > 0) {
                throw new AccessDeniedException("Operation denied");
            }
            Set<String> permissions = validatePermissions(context.tenantId(), permissionKeys);
            queries.update("DELETE FROM role_permission WHERE tenant_id = ? AND role_id = ?",
                    context.tenantId().toString(), roleId.toString());
            insertPermissions(context.tenantId(), roleId, permissions);
            audit.append(new AuditEvent(context.tenantId(), context.actorId(),
                    AuditEvent.Action.PERMISSION_CHANGED, AuditEvent.Outcome.SUCCESS,
                    AuditEvent.ResourceType.ROLE, roleId, correlationId));
            return true;
            }));
        } catch (AccessDeniedException denied) {
            recordDenied(context, correlationId);
            throw denied;
        }
        if (!updated) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
    }

    public void deleteRole(TenantContext context, UUID roleId, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(roleId);
        Objects.requireNonNull(correlationId);
        boolean deleted = Boolean.TRUE.equals(transaction.execute(status -> {
            if (!hasManagerPermission(context)) {
                return false;
            }
            lockTenant(context.tenantId());
            var roleRows = queries.list("SELECT role_key FROM tenant_role WHERE tenant_id = ? AND id = ?",
                    row -> (String) row[0], context.tenantId().toString(), roleId.toString());
            String roleKey = roleRows.stream().findFirst().orElseThrow(() -> new IllegalArgumentException("Role not found"));
            if (java.util.Set.of("tenant_admin", "customer").contains(roleKey)) {
                throw new IllegalArgumentException("Initial administrator role cannot be deleted");
            }
            long assignments = queries.count("SELECT COUNT(*) FROM membership_role WHERE tenant_id = ? AND role_id = ?",
                    context.tenantId().toString(), roleId.toString());
            if (assignments > 0) {
                throw new IllegalArgumentException("Role is still assigned to members");
            }
            queries.update("DELETE FROM role_permission WHERE tenant_id = ? AND role_id = ?",
                    context.tenantId().toString(), roleId.toString());
            queries.update("DELETE FROM tenant_role WHERE tenant_id = ? AND id = ?",
                    context.tenantId().toString(), roleId.toString());
            audit.append(new AuditEvent(context.tenantId(), context.actorId(), AuditEvent.Action.ROLE_REVOKED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.ROLE, roleId, correlationId));
            return true;
        }));
        if (!deleted) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
    }

    private Set<String> validatePermissions(UUID tenantId, List<String> supplied) {
        if (supplied == null || supplied.size() > 100) {
            throw new IllegalArgumentException("Invalid permission list");
        }
        if (supplied.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Invalid permission key");
        }
        Set<String> permissions = Set.copyOf(supplied);
        if (permissions.stream().anyMatch(value -> value == null || !value.matches("[a-z][a-z0-9-]*\\.[a-z][a-z0-9._-]*"))) {
            throw new IllegalArgumentException("Invalid permission key");
        }
        for (String permission : permissions) {
            long active = queries.count("""
                    SELECT COUNT(*) FROM platform_permission registry
                    JOIN tenant_module module ON module.module_key = registry.module_key
                      AND module.tenant_id = ? AND module.enabled = TRUE
                    WHERE registry.permission_key = ? AND registry.status = 'ACTIVE'
                    """, tenantId.toString(), permission);
            if (active != 1) {
                throw new IllegalArgumentException("Permission is not available");
            }
        }
        return permissions;
    }

    private void insertPermissions(UUID tenantId, UUID roleId, Set<String> permissions) {
        for (String permission : permissions) {
            queries.update("INSERT INTO role_permission (tenant_id, role_id, permission_key, scope) VALUES (?, ?, ?, 'ALL')",
                    tenantId.toString(), roleId.toString(), permission);
        }
    }

    private boolean hasManagerPermission(TenantContext context) {
        return authorization != null
                && authorization.tenantPermissions(context.tenantId(), context.actorId())
                        .contains("tenant.access.manage");
    }

    private static boolean truthy(Object value) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        return value instanceof Number number && number.intValue() != 0;
    }

    private void requireManager(TenantContext context, UUID correlationId) {
        if (!hasManagerPermission(context)) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
    }

    private void lockTenant(UUID tenantId) {
        queries.scalar("SELECT id FROM tenant WHERE id = ? FOR UPDATE", tenantId.toString());
    }

    private void recordDenied(TenantContext context, UUID correlationId) {
        transaction.executeWithoutResult(status -> securityAudit.appendAccessManagementDenied(
                context.tenantId(), context.actorId(), correlationId));
    }

    public record RoleView(UUID id, String roleKey, String permissionKey, String scope) { }

    public record PermissionView(String key, String moduleKey, String description, boolean moduleEnabled) { }
}
