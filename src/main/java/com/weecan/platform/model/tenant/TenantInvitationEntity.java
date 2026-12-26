package com.weecan.platform.model.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** دعوت tenant-scoped را همراه hash توکن، نقش هدف، انقضا و وضعیت مصرف یا لغو نگه می‌دارد. */
@Entity(name = "TenantInvitationEntity")
@Table(name = "tenant_invitation")
public class TenantInvitationEntity {
    @Id @Column(name = "id", length = 36, columnDefinition = "char(36)")
    private String id;
    @Column(name = "tenant_id", nullable = false, length = 36, columnDefinition = "char(36)")
    private String tenantId;
    @Column(name = "username", nullable = false, length = 200)
    private String username;
    @Column(name = "role_id", nullable = false, length = 36, columnDefinition = "char(36)")
    private String roleId;
    @Column(name = "token_hash", nullable = false, unique = true, length = 64, columnDefinition = "char(64)")
    private String tokenHash;
    @Column(name = "created_by", nullable = false, length = 36, columnDefinition = "char(36)")
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "consumed_at")
    private Instant consumedAt;
    @Column(name = "accepted_user_id", length = 36, columnDefinition = "char(36)")
    private String acceptedUserId;
    @Column(name = "revoked_at")
    private Instant revokedAt;
    @Column(name = "revoked_by", length = 36, columnDefinition = "char(36)")
    private String revokedBy;
    protected TenantInvitationEntity() { }
}
