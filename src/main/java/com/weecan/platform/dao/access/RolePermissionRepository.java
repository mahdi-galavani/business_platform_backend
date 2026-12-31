package com.weecan.platform.dao.access;

import com.weecan.platform.model.tenant.RolePermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface RolePermissionRepository
        extends JpaRepository<RolePermissionEntity, RolePermissionEntity.RolePermissionId> {

    @Query(value = """
            SELECT CASE WHEN COUNT(*) > 0 THEN TRUE ELSE FALSE END
            FROM tenant_membership membership
            JOIN tenant ON tenant.id = membership.tenant_id AND tenant.status = 'ACTIVE'
            JOIN app_user actor ON actor.id = membership.user_id AND actor.enabled = TRUE
            JOIN tenant_module module ON module.tenant_id = membership.tenant_id
                AND module.module_key = :moduleKey AND module.enabled = TRUE
            JOIN platform_module registry ON registry.module_key = module.module_key
                AND registry.status = 'ACTIVE'
            JOIN membership_role assignment ON assignment.tenant_id = membership.tenant_id
                AND assignment.user_id = membership.user_id
            JOIN role_permission permission ON permission.tenant_id = assignment.tenant_id
                AND permission.role_id = assignment.role_id AND permission.scope = 'ALL'
            JOIN platform_permission catalog ON catalog.permission_key = permission.permission_key
                AND catalog.module_key = module.module_key AND catalog.status = 'ACTIVE'
            WHERE membership.tenant_id = :tenantId AND membership.user_id = :userId
                AND membership.active = TRUE AND permission.permission_key = :permissionKey
            """, nativeQuery = true)
    boolean hasTenantPermission(@Param("tenantId") String tenantId, @Param("userId") String userId,
            @Param("moduleKey") String moduleKey, @Param("permissionKey") String permissionKey);

    @Query(value = """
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
            WHERE membership.tenant_id = :tenantId AND membership.user_id = :userId AND membership.active = TRUE
            """, nativeQuery = true)
    List<String> findTenantPermissions(@Param("tenantId") String tenantId, @Param("userId") String userId);

    @Query(value = """
            SELECT DISTINCT module.module_key
            FROM tenant_membership membership
            JOIN tenant ON tenant.id = membership.tenant_id AND tenant.status = 'ACTIVE'
            JOIN app_user actor ON actor.id = membership.user_id AND actor.enabled = TRUE
            JOIN tenant_module module ON module.tenant_id = membership.tenant_id AND module.enabled = TRUE
            JOIN platform_module registry ON registry.module_key = module.module_key AND registry.status = 'ACTIVE'
            WHERE membership.tenant_id = :tenantId AND membership.user_id = :userId
                AND membership.active = TRUE
            ORDER BY module.module_key
            """, nativeQuery = true)
    List<String> findEnabledTenantModules(@Param("tenantId") String tenantId, @Param("userId") String userId);
}
