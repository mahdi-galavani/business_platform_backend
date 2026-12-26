package com.weecan.platform.model.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** شمارنده تلاش‌های ورود را برای هر bucket و بازه زمانی نگه می‌دارد. */
@Entity(name = "LoginRateLimitEntity")
@Table(name = "login_rate_limit")
public class LoginRateLimitEntity {
    @Id @Column(name = "bucket_key", length = 64, columnDefinition = "char(64)")
    private String bucketKey;
    @Column(name = "window_started_at", nullable = false)
    private Instant windowStartedAt;
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;
    protected LoginRateLimitEntity() { }
}
