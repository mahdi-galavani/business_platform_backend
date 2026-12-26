package com.weecan.platform.model.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;

/** وضعیت روشن یا خاموش بودن هر ماژول را برای هر tenant نگه می‌دارد. */
@Entity(name = "TenantModuleEntity")
@Table(name = "tenant_module")
public class TenantModuleEntity {
    @EmbeddedId
    private TenantModuleId id;
    @Column(name = "enabled", nullable = false)
    private boolean enabled;
    protected TenantModuleEntity() { }

    @jakarta.persistence.Embeddable
    public static class TenantModuleId implements Serializable {
        @Column(name = "tenant_id", length = 36, columnDefinition = "char(36)")
        private String tenantId;
        @Column(name = "module_key", length = 100)
        private String moduleKey;
        protected TenantModuleId() { }
        @Override public boolean equals(Object other) {
            return other instanceof TenantModuleId id && Objects.equals(tenantId, id.tenantId)
                    && Objects.equals(moduleKey, id.moduleKey);
        }
        @Override public int hashCode() { return Objects.hash(tenantId, moduleKey); }
    }
}
