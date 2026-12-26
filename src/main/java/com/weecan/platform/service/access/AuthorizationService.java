package com.weecan.platform.service.access;

import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** بررسی می‌کند کاربر فعالِ عضو tenant، مجوز سراسری لازم را از یک نقش معتبر داشته باشد. */
@Service
public class AuthorizationService {
    @PersistenceContext
    private EntityManager entityManager;
    private final JdbcTemplate fixtureJdbc;

    public AuthorizationService() { this.fixtureJdbc = null; }
    public AuthorizationService(JdbcTemplate jdbcTemplate) { this.fixtureJdbc = Objects.requireNonNull(jdbcTemplate); }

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
        Number count = (Number) entityManager.createNativeQuery(sql)
                .setParameter(1, moduleKey)
                .setParameter(2, tenantId.toString())
                .setParameter(3, userId.toString())
                .setParameter(4, permissionKey)
                .getSingleResult();
        return count.longValue() > 0;
    }
}
