package com.weecan.platform.model.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** رویدادهای امنیتی، از جمله تلاش‌های ردشده با tenant ادعاشده، را مستقل از موجودیت‌های tenant ثبت می‌کند. */
@Entity(name = "SecurityAuditEntity")
@Table(name = "security_audit_log")
public class SecurityAuditEntity {
    @Id @Column(name = "id", length = 36, columnDefinition = "char(36)")
    private String id;
    @Column(name = "claimed_tenant_id", nullable = false, length = 36, columnDefinition = "char(36)")
    private String claimedTenantId;
    @Column(name = "actor_id", length = 36, columnDefinition = "char(36)")
    private String actorId;
    @Column(name = "action", nullable = false, length = 150)
    private String action;
    @Column(name = "outcome", nullable = false, length = 16)
    private String outcome;
    @Column(name = "correlation_id", nullable = false, length = 36, columnDefinition = "char(36)")
    private String correlationId;
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
    protected SecurityAuditEntity() { }
}
