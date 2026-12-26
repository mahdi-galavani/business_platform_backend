package com.weecan.platform.model.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;

/** عضویت یک کاربر در یک tenant و وضعیت فعال یا غیرفعال آن را مدل می‌کند. */
@Entity(name = "TenantMembershipEntity")
@Table(name = "tenant_membership")
public class TenantMembershipEntity {
    @EmbeddedId
    private MembershipId id;

    @Column(name = "active", nullable = false)
    private boolean active;

    protected TenantMembershipEntity() { }

    @jakarta.persistence.Embeddable
    public static class MembershipId implements Serializable {
        @Column(name = "tenant_id", length = 36, columnDefinition = "char(36)")
        private String tenantId;
        @Column(name = "user_id", length = 36, columnDefinition = "char(36)")
        private String userId;
        protected MembershipId() { }
        @Override public boolean equals(Object other) {
            return other instanceof MembershipId id && Objects.equals(tenantId, id.tenantId)
                    && Objects.equals(userId, id.userId);
        }
        @Override public int hashCode() { return Objects.hash(tenantId, userId); }
    }
}
