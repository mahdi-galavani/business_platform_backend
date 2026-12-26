package com.weecan.platform.model.config;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** جدول قفل ShedLock را برای جلوگیری از اجرای هم‌زمان jobها در چند نمونه برنامه مدل می‌کند. */
@Entity(name = "ShedLockEntity")
@Table(name = "shedlock")
public class ShedLockEntity {
    @Id @Column(name = "name", length = 64)
    private String name;
    @Column(name = "lock_until", nullable = false)
    private Instant lockUntil;
    @Column(name = "locked_at", nullable = false)
    private Instant lockedAt;
    @Column(name = "locked_by", nullable = false, length = 255)
    private String lockedBy;
    protected ShedLockEntity() { }
}
