package com.weecan.platform.model.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Objects;

/**
 * ارتباط بین عضویت کاربر در tenant و نقش‌های تخصیص‌یافته به آن عضویت را نگه می‌دارد.
 */
@Entity(name = "MembershipRoleEntity")
@Table(name = "membership_role")
public class MembershipRoleEntity {
    @EmbeddedId
    private MembershipRoleId id;

    protected MembershipRoleEntity() {
    }

    @jakarta.persistence.Embeddable
    public static class MembershipRoleId implements Serializable {
        @Column(name = "tenant_id", length = 36, columnDefinition = "char(36)")
        private String tenantId;
        @Column(name = "user_id", length = 36, columnDefinition = "char(36)")
        private String userId;
        @Column(name = "role_id", length = 36, columnDefinition = "char(36)")
        private String roleId;

        protected MembershipRoleId() {
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof MembershipRoleId x
                    && Objects.equals(tenantId, x.tenantId) && Objects.equals(userId, x.userId)
                    && Objects.equals(roleId, x.roleId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(tenantId, userId, roleId);
        }
    }
}
