package com.weecan.platform.tenant;

import com.weecan.platform.audit.AuditEvent;
import com.weecan.platform.audit.AuditWriter;
import com.weecan.platform.audit.SecurityAuditWriter;
import com.weecan.platform.identity.TenantContext;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TenantBrandingService {
    private final JdbcTemplate jdbc;
    private final AuditWriter audit;
    private final SecurityAuditWriter securityAudit;
    private final TransactionTemplate transaction;

    public TenantBrandingService(JdbcTemplate jdbc, AuditWriter audit, SecurityAuditWriter securityAudit,
            PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.securityAudit = securityAudit;
        this.transaction = new TransactionTemplate(manager);
    }

    public BrandingProfile read(TenantContext context) {
        Objects.requireNonNull(context);
        requirePermission(context, "tenant.profile.read");
        return jdbc.queryForObject("""
                SELECT display_name, legal_name, public_slug, default_locale, time_zone,
                       currency_code, logo_file_id, primary_color, accent_color
                FROM tenant_branding_profile WHERE tenant_id = ?
                """, (row, index) -> new BrandingProfile(row.getString("display_name"),
                row.getString("legal_name"), row.getString("public_slug"), row.getString("default_locale"),
                row.getString("time_zone"), row.getString("currency_code"), row.getString("logo_file_id"),
                row.getString("primary_color"), row.getString("accent_color")), context.tenantId().toString());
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
            jdbc.update("UPDATE tenant SET name = ? WHERE id = ?", update.displayName().strip(),
                    context.tenantId().toString());
            int rows = jdbc.update("""
                    UPDATE tenant_branding_profile
                    SET display_name = ?, legal_name = ?, public_slug = ?, default_locale = ?,
                        time_zone = ?, currency_code = ?, primary_color = ?, accent_color = ?
                    WHERE tenant_id = ?
                    """, update.displayName().strip(), trimToNull(update.legalName()),
                    trimToNull(update.publicSlug()), update.locale(), update.timeZone(), update.currencyCode(),
                    update.primaryColor(), update.accentColor(), context.tenantId().toString());
            if (rows != 1) {
                throw new IllegalStateException("Tenant branding profile is missing");
            }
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
        Integer count = jdbc.queryForObject("""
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
                """, Integer.class, context.actorId().toString(), permission, context.tenantId().toString());
        return count != null && count > 0;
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
            String timeZone, String currencyCode, String logoFileId, String primaryColor, String accentColor) { }

    public record BrandingUpdate(String displayName, String legalName, String publicSlug, String locale,
            String timeZone, String currencyCode, String primaryColor, String accentColor) { }
}
