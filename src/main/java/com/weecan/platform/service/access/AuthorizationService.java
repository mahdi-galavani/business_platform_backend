package com.weecan.platform.service.access;

import com.weecan.platform.dao.access.RolePermissionRepository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** سطوح دسترسی (roles) کاربر در یک tenant را استخراج می‌کند. */
@Service
public class AuthorizationService {
    private final RolePermissionRepository rolePermissions;

    public AuthorizationService(RolePermissionRepository rolePermissions) {
        this.rolePermissions = rolePermissions;
    }

    public Set<String> tenantRoleAuthorities(UUID tenantId, UUID userId) {
        return tenantPermissions(tenantId, userId).stream()
                .map(permission -> "ROLE_" + permission).collect(Collectors.toUnmodifiableSet());
    }

    /** Raw permission keys (without the {@code ROLE_} prefix) granted to a member in a tenant. */
    public Set<String> tenantPermissions(UUID tenantId, UUID userId) {
        if (rolePermissions == null) {
            return Set.of();
        }
        return rolePermissions.findTenantPermissions(tenantId.toString(), userId.toString()).stream()
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Enabled module keys for an active tenant member, used to gate frontend navigation. */
    public List<String> tenantModules(UUID tenantId, UUID userId) {
        if (rolePermissions == null) {
            return List.of();
        }
        return rolePermissions.findEnabledTenantModules(tenantId.toString(), userId.toString()).stream()
                .sorted().toList();
    }
}
