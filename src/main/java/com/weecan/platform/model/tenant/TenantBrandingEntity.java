package com.weecan.platform.model.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** پروفایل برند و تنظیمات نمایشی هر tenant مانند نام، زبان، منطقه زمانی و رنگ‌ها را نگه می‌دارد. */
@Entity(name = "TenantBrandingEntity")
@Table(name = "tenant_branding_profile")
public class TenantBrandingEntity {
    @Id @Column(name = "tenant_id", length = 36, columnDefinition = "char(36)")
    private String tenantId;
    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;
    @Column(name = "legal_name", length = 250)
    private String legalName;
    @Column(name = "public_slug", unique = true, length = 80)
    private String publicSlug;
    @Column(name = "default_locale", nullable = false, length = 20)
    private String defaultLocale;
    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone;
    @Column(name = "currency_code", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currencyCode;
    @Column(name = "logo_file_id", length = 36, columnDefinition = "char(36)")
    private String logoFileId;
    @Column(name = "primary_color", length = 7, columnDefinition = "char(7)")
    private String primaryColor;
    @Column(name = "accent_color", length = 7, columnDefinition = "char(7)")
    private String accentColor;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    protected TenantBrandingEntity() { }
}
