package com.weecan.platform.model.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;

/** مجوزها و محدوده دسترسی هر نقش tenant را ذخیره می‌کند. */
@Entity(name = "RolePermissionEntity")
@Table(name = "role_permission")
public class RolePermissionEntity {
    @EmbeddedId private RolePermissionId id;
    @Column(name = "scope", nullable = false, length = 20) private String scope;
    protected RolePermissionEntity() { }
    @jakarta.persistence.Embeddable
    public static class RolePermissionId implements Serializable {
        @Column(name = "tenant_id", length = 36, columnDefinition = "char(36)") private String tenantId;
        @Column(name = "role_id", length = 36, columnDefinition = "char(36)") private String roleId;
        @Column(name = "permission_key", length = 150) private String permissionKey;
        @Column(name = "scope", length = 20, insertable = false, updatable = false) private String scope;
        protected RolePermissionId() { }
        @Override public boolean equals(Object other) { return other instanceof RolePermissionId x
                && Objects.equals(tenantId, x.tenantId) && Objects.equals(roleId, x.roleId)
                && Objects.equals(permissionKey, x.permissionKey) && Objects.equals(scope, x.scope); }
        @Override public int hashCode() { return Objects.hash(tenantId, roleId, permissionKey, scope); }
    }
}
