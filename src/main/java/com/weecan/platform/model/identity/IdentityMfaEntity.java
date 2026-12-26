package com.weecan.platform.model.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** وضعیت MFA کاربر و داده رمز‌شده لازم برای TOTP را ذخیره می‌کند. */
@Entity(name = "IdentityMfaEntity")
@Table(name = "identity_mfa")
public class IdentityMfaEntity {
    @Id @Column(name = "user_id", length = 36, columnDefinition = "char(36)")
    private String userId;
    @Column(name = "secret_nonce", nullable = false, length = 12)
    private byte[] secretNonce;
    @Column(name = "secret_ciphertext", nullable = false, length = 64)
    private byte[] secretCiphertext;
    @Column(name = "enabled", nullable = false)
    private boolean enabled;
    @Column(name = "pending_until")
    private Instant pendingUntil;
    @Column(name = "confirmed_at")
    private Instant confirmedAt;
    @Column(name = "last_used_step")
    private Long lastUsedStep;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    protected IdentityMfaEntity() { }
}
