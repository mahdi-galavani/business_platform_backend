package com.weecan.platform.service.access;

import com.weecan.platform.dao.access.RolePermissionRepository;
import java.util.Objects;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** بررسی می‌کند کاربر فعالِ عضو tenant، مجوز سراسری لازم را از یک نقش معتبر داشته باشد. */
@Service
public class AuthorizationService {
    private final RolePermissionRepository rolePermissions;
    private final JdbcTemplate fixtureJdbc;

    @Autowired
    public AuthorizationService(RolePermissionRepository rolePermissions) {
        this.rolePermissions = Objects.requireNonNull(rolePermissions);
        this.fixtureJdbc = null;
    }

    public AuthorizationService() {
        this.rolePermissions = null;
        this.fixtureJdbc = null;
    }

    public AuthorizationService(JdbcTemplate jdbcTemplate) {
        this.rolePermissions = null;
        this.fixtureJdbc = Objects.requireNonNull(jdbcTemplate);
    }

    public boolean hasTenantWidePermission(UUID tenantId, UUID userId, String moduleKey, String permissionKey) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(moduleKey, "moduleKey");
        Objects.requireNonNull(permissionKey, "permissionKey");
        if (moduleKey.isBlank() || !permissionKey.startsWith(moduleKey + ".")) {
            return false;
        }
        String sql = """
                SELECT COUNT(*) FROM tenant_membership membership
                JOIN tenant ON tenant.id = membership.tenant_id AND tenant.status = 'ACTIVE'
                JOIN app_user ON app_user.id = membership.user_id AND app_user.enabled = TRUE
                JOIN tenant_module module ON module.tenant_id = membership.tenant_id
                    AND module.module_key = ? AND module.enabled = TRUE
                JOIN platform_module registry ON registry.module_key = module.module_key AND registry.status = 'ACTIVE'
                JOIN membership_role assignment ON assignment.tenant_id = membership.tenant_id
                    AND assignment.user_id = membership.user_id
                JOIN role_permission permission ON permission.tenant_id = assignment.tenant_id
                    AND permission.role_id = assignment.role_id
                WHERE membership.tenant_id = ? AND membership.user_id = ? AND membership.active = TRUE
                    AND permission.permission_key = ? AND permission.scope = 'ALL'
                    AND EXISTS (SELECT 1 FROM platform_permission catalog
                        WHERE catalog.permission_key = permission.permission_key
                          AND catalog.module_key = module.module_key AND catalog.status = 'ACTIVE')
                """;
        if (fixtureJdbc != null) {
            Integer count = fixtureJdbc.queryForObject(sql, Integer.class, moduleKey, tenantId.toString(),
                    userId.toString(), permissionKey);
            return count != null && count > 0;
        }
        return rolePermissions.hasTenantPermission(tenantId.toString(), userId.toString(), moduleKey, permissionKey);
    }

    public Set<String> tenantRoleAuthorities(UUID tenantId, UUID userId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(userId, "userId");
        if (rolePermissions != null) {
            return rolePermissions.findTenantPermissions(tenantId.toString(), userId.toString()).stream()
                    .map(permission -> "ROLE_" + permission).collect(Collectors.toUnmodifiableSet());
        }
        if (fixtureJdbc != null) {
            List<String> permissions = fixtureJdbc.queryForList("""
                    SELECT DISTINCT permission.permission_key
                    FROM tenant_membership membership
                    JOIN tenant ON tenant.id = membership.tenant_id AND tenant.status = 'ACTIVE'
                    JOIN app_user actor ON actor.id = membership.user_id AND actor.enabled = TRUE
                    JOIN tenant_module module ON module.tenant_id = membership.tenant_id AND module.enabled = TRUE
                    JOIN platform_module registry ON registry.module_key = module.module_key AND registry.status = 'ACTIVE'
                    JOIN membership_role assignment ON assignment.tenant_id = membership.tenant_id
                        AND assignment.user_id = membership.user_id
                    JOIN role_permission permission ON permission.tenant_id = assignment.tenant_id
                        AND permission.role_id = assignment.role_id AND permission.scope = 'ALL'
                    JOIN platform_permission catalog ON catalog.permission_key = permission.permission_key
                        AND catalog.module_key = module.module_key AND catalog.status = 'ACTIVE'
                    WHERE membership.tenant_id = ? AND membership.user_id = ? AND membership.active = TRUE
                    """, String.class, tenantId.toString(), userId.toString());
            return permissions.stream().map(permission -> "ROLE_" + permission).collect(Collectors.toUnmodifiableSet());
        }
        return Set.of();
    }
}
