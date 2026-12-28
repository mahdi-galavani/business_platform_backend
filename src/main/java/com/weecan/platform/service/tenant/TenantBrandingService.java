package com.weecan.platform.service.tenant;

import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.audit.SecurityAuditWriter;
import com.weecan.platform.model.identity.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** پروفایل برند tenant را با کنترل مجوز می‌خواند و ویرایش‌های مجاز را اعتبارسنجی و ممیزی می‌کند. */
@Service
public class TenantBrandingService {
    @PersistenceContext
    private EntityManager entityManager;
    private final AuditWriter audit;
    private final SecurityAuditWriter securityAudit;
    private final TransactionTemplate transaction;

    public TenantBrandingService(AuditWriter audit, SecurityAuditWriter securityAudit,
            PlatformTransactionManager manager) {
        this.audit = audit;
        this.securityAudit = securityAudit;
        this.transaction = new TransactionTemplate(manager);
    }

    public BrandingProfile read(TenantContext context) {
        Objects.requireNonNull(context);
        requirePermission(context, "tenant.profile.read");
        Object[] row = (Object[]) entityManager.createNativeQuery("""
                SELECT display_name, legal_name, public_slug, default_locale, time_zone,
                       currency_code, logo_file_id, primary_color, accent_color, theme_config_json
                FROM tenant_branding_profile WHERE tenant_id = ?
                """).setParameter(1, context.tenantId().toString()).getSingleResult();
        return new BrandingProfile((String) row[0], (String) row[1], (String) row[2], (String) row[3],
                (String) row[4], (String) row[5], (String) row[6], (String) row[7], (String) row[8], (String) row[9]);
    }

    /** Minimal self-service identity used for links back to this member's public tenant site. */
    public PortalIdentity portalIdentity(TenantContext context) {
        Objects.requireNonNull(context);
        Object[] row = (Object[]) entityManager.createNativeQuery("SELECT display_name, public_slug FROM tenant_branding_profile WHERE tenant_id = ?")
                .setParameter(1, context.tenantId().toString()).getSingleResult();
        return new PortalIdentity((String) row[0], (String) row[1]);
    }

    public void update(TenantContext context, BrandingUpdate update, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        validate(update);
        if (!context.mfaVerified()) {
            transaction.executeWithoutResult(status -> securityAudit.appendAccessManagementDenied(
                    context.tenantId(), context.actorId(), correlationId));
            throw new org.springframework.security.access.AccessDeniedException("Operation denied");
        }
        transaction.executeWithoutResult(status -> {
            if (!hasPermission(context, "tenant.profile.update")) {
                throw new AccessDeniedException("Operation denied");
            }
            entityManager.createNativeQuery("UPDATE tenant SET name = ? WHERE id = ?")
                    .setParameter(1, update.displayName().strip()).setParameter(2, context.tenantId().toString())
                    .executeUpdate();
            int rows = entityManager.createNativeQuery("""
                    UPDATE tenant_branding_profile
                    SET display_name = ?, legal_name = ?, public_slug = ?, default_locale = ?,
                        time_zone = ?, currency_code = ?, primary_color = ?, accent_color = ?
                    WHERE tenant_id = ?
                    """)
                    .setParameter(1, update.displayName().strip()).setParameter(2, trimToNull(update.legalName()))
                    .setParameter(3, trimToNull(update.publicSlug())).setParameter(4, update.locale())
                    .setParameter(5, update.timeZone()).setParameter(6, update.currencyCode())
                    .setParameter(7, update.primaryColor()).setParameter(8, update.accentColor())
                    .setParameter(9, context.tenantId().toString()).executeUpdate();
            if (rows != 1) {
                throw new IllegalStateException("Tenant branding profile is missing");
            }
            audit.append(new AuditEvent(context.tenantId(), context.actorId(),
                    AuditEvent.Action.TENANT_BRANDING_UPDATED, AuditEvent.Outcome.SUCCESS,
                    AuditEvent.ResourceType.TENANT, context.tenantId(), correlationId));
        });
    }

    public void updateTheme(TenantContext context, ThemeUpdate update, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        if (update == null || update.themeJson() == null || update.themeJson().length() > 12000
                || !color(update.primaryColor()) || !color(update.accentColor())) {
            throw new IllegalArgumentException("Invalid theme configuration");
        }
        if (!context.mfaVerified()) {
            transaction.executeWithoutResult(status -> securityAudit.appendAccessManagementDenied(
                    context.tenantId(), context.actorId(), correlationId));
            throw new org.springframework.security.access.AccessDeniedException("Operation denied");
        }
        transaction.executeWithoutResult(status -> {
            if (!hasPermission(context, "tenant.profile.update")) {
                throw new AccessDeniedException("Operation denied");
            }
            int rows = entityManager.createNativeQuery("""
                    UPDATE tenant_branding_profile
                    SET theme_config_json = ?, primary_color = ?, accent_color = ?
                    WHERE tenant_id = ?
                    """)
                    .setParameter(1, update.themeJson()).setParameter(2, update.primaryColor())
                    .setParameter(3, update.accentColor()).setParameter(4, context.tenantId().toString())
                    .executeUpdate();
            if (rows != 1) throw new IllegalStateException("Tenant branding profile is missing");
            audit.append(new AuditEvent(context.tenantId(), context.actorId(),
                    AuditEvent.Action.TENANT_BRANDING_UPDATED, AuditEvent.Outcome.SUCCESS,
                    AuditEvent.ResourceType.TENANT, context.tenantId(), correlationId));
        });
    }

    private void requirePermission(TenantContext context, String permission) {
        if (!hasPermission(context, permission)) {
            throw new AccessDeniedException("Operation denied");
        }
    }

    private boolean hasPermission(TenantContext context, String permission) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM tenant
                JOIN tenant_membership membership ON membership.tenant_id = tenant.id
                  AND membership.user_id = ? AND membership.active = TRUE
                JOIN app_user actor ON actor.id = membership.user_id AND actor.enabled = TRUE
                JOIN tenant_module module ON module.tenant_id = tenant.id
                  AND module.module_key = 'tenant' AND module.enabled = TRUE
                JOIN platform_module registry ON registry.module_key = module.module_key AND registry.status = 'ACTIVE'
                JOIN membership_role assignment ON assignment.tenant_id = membership.tenant_id
                  AND assignment.user_id = membership.user_id
                JOIN role_permission permission ON permission.tenant_id = assignment.tenant_id
                  AND permission.role_id = assignment.role_id AND permission.permission_key = ?
                  AND permission.scope = 'ALL'
                JOIN platform_permission catalog ON catalog.permission_key = permission.permission_key
                  AND catalog.module_key = module.module_key AND catalog.status = 'ACTIVE'
                WHERE tenant.id = ? AND tenant.status = 'ACTIVE'
                """)
                .setParameter(1, context.actorId().toString()).setParameter(2, permission)
                .setParameter(3, context.tenantId().toString()).getSingleResult();
        return count.longValue() > 0;
    }

    private static void validate(BrandingUpdate value) {
        if (value == null || value.displayName() == null || value.displayName().isBlank()
                || value.displayName().strip().length() > 200) {
            throw new IllegalArgumentException("Invalid display name");
        }
        if (value.legalName() != null && value.legalName().strip().length() > 250) {
            throw new IllegalArgumentException("Invalid legal name");
        }
        if (value.publicSlug() != null && !value.publicSlug().matches("[a-z0-9](?:[a-z0-9-]{0,78}[a-z0-9])?")) {
            throw new IllegalArgumentException("Invalid public slug");
        }
        try {
            Locale locale = Locale.forLanguageTag(value.locale());
            if (locale.getLanguage().isBlank() || locale.toLanguageTag().equals("und")) {
                throw new IllegalArgumentException("Invalid locale");
            }
            ZoneId.of(value.timeZone());
        } catch (DateTimeException | NullPointerException invalid) {
            throw new IllegalArgumentException("Invalid locale or time zone");
        }
        if (value.currencyCode() == null || !value.currencyCode().matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Invalid currency code");
        }
        if (!color(value.primaryColor()) || !color(value.accentColor())) {
            throw new IllegalArgumentException("Invalid color");
        }
    }

    private static boolean color(String value) {
        return value == null || value.matches("#[0-9A-Fa-f]{6}");
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record BrandingProfile(String displayName, String legalName, String publicSlug, String locale,
            String timeZone, String currencyCode, String logoFileId, String primaryColor, String accentColor,
            String themeJson) { }

    public record ThemeUpdate(String themeJson, String primaryColor, String accentColor) { }

    public record BrandingUpdate(String displayName, String legalName, String publicSlug, String locale,
            String timeZone, String currencyCode, String primaryColor, String accentColor) { }

    public record PortalIdentity(String displayName, String publicSlug) { }
}
