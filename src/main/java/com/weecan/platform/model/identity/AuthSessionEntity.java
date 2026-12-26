package com.weecan.platform.model.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** نشست Bearer را با hash توکن، tenant و کاربر مربوط، انقضا و وضعیت MFA نگه می‌دارد. */
@Entity(name = "AuthSessionEntity")
@Table(name = "auth_session")
public class AuthSessionEntity {
    @Id @Column(name = "token_hash", length = 64, columnDefinition = "char(64)")
    private String tokenHash;
    @Column(name = "tenant_id", nullable = false, length = 36, columnDefinition = "char(36)")
    private String tenantId;
    @Column(name = "user_id", nullable = false, length = 36, columnDefinition = "char(36)")
    private String userId;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "revoked_at")
    private Instant revokedAt;
    @Column(name = "mfa_verified", nullable = false)
    private boolean mfaVerified;
    protected AuthSessionEntity() { }
}
