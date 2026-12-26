package com.weecan.platform.model.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;

/** نقش‌های تعریف‌شده در هر tenant را نگه می‌دارد و شناسه نقش را در همان tenant یکتا می‌کند. */
@Entity(name = "TenantRoleEntity")
@Table(name = "tenant_role")
public class TenantRoleEntity {
    @EmbeddedId private TenantRoleId id;
    @Column(name = "role_key", nullable = false, length = 100) private String roleKey;
    protected TenantRoleEntity() { }
    @jakarta.persistence.Embeddable
    public static class TenantRoleId implements Serializable {
        @Column(name = "tenant_id", length = 36, columnDefinition = "char(36)") private String tenantId;
        @Column(name = "id", length = 36, columnDefinition = "char(36)") private String id;
        protected TenantRoleId() { }
        @Override public boolean equals(Object other) { return other instanceof TenantRoleId x
                && Objects.equals(tenantId, x.tenantId) && Objects.equals(id, x.id); }
        @Override public int hashCode() { return Objects.hash(tenantId, id); }
    }
}
