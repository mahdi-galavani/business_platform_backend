package com.weecan.platform.tenant;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.audit.AuditEvent;
import com.weecan.platform.audit.AuditWriter;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** tenant و مدیر نخست آن را در یک عملیات یک‌باره و تراکنشی ایجاد می‌کند؛ برای آن endpoint عمومی وجود ندارد. */
final class TenantProvisioningService {
    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder(12);
    private final JdbcTemplate jdbc;
    private final AuditWriter audit;
    private final TransactionTemplate transaction;

    TenantProvisioningService(JdbcTemplate jdbc, AuditWriter audit, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
    }

    UUID provision(ProvisioningRequest request, UUID correlationId) {
        validate(request);
        Objects.requireNonNull(correlationId);
        UUID tenantId = UuidCreator.getTimeOrderedEpoch();
        UUID userId = UuidCreator.getTimeOrderedEpoch();
        UUID roleId = UuidCreator.getTimeOrderedEpoch();
        String passwordHash = PASSWORD_ENCODER.encode(request.initialAdminPassword());
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO tenant (id, name, status) VALUES (?, ?, 'ACTIVE')",
                    tenantId.toString(), request.displayName().strip());
            jdbc.update("""
                    INSERT INTO tenant_branding_profile (tenant_id, display_name, legal_name, public_slug,
                        default_locale, time_zone, currency_code)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, tenantId.toString(), request.displayName().strip(), trimToNull(request.legalName()),
                    trimToNull(request.publicSlug()), request.locale(), request.timeZone(), request.currencyCode());
            jdbc.update("INSERT INTO app_user (id, username, password_hash) VALUES (?, ?, ?)",
                    userId.toString(), request.initialAdminUsername().strip(), passwordHash);
            jdbc.update("INSERT INTO tenant_membership (tenant_id, user_id, active) VALUES (?, ?, TRUE)",
                    tenantId.toString(), userId.toString());
            jdbc.update("INSERT INTO tenant_role (tenant_id, id, role_key) VALUES (?, ?, 'tenant_admin')",
                    tenantId.toString(), roleId.toString());
            jdbc.update("INSERT INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)",
                    tenantId.toString(), userId.toString(), roleId.toString());
            jdbc.batchUpdate("""
                    INSERT INTO role_permission (tenant_id, role_id, permission_key, scope)
                    VALUES (?, ?, ?, 'ALL')
                    """, java.util.List.of(
                    new Object[] { tenantId.toString(), roleId.toString(), "tenant.profile.read" },
                    new Object[] { tenantId.toString(), roleId.toString(), "tenant.profile.update" },
                    new Object[] { tenantId.toString(), roleId.toString(), "tenant.module.read" },
                    new Object[] { tenantId.toString(), roleId.toString(), "tenant.module.manage" },
                    new Object[] { tenantId.toString(), roleId.toString(), "tenant.access.manage" }));
            jdbc.batchUpdate("""
                    INSERT INTO tenant_module (tenant_id, module_key, enabled) VALUES (?, ?, TRUE)
                    """, java.util.List.of(
                    new Object[] { tenantId.toString(), "tenant" },
                    new Object[] { tenantId.toString(), "identity" },
                    new Object[] { tenantId.toString(), "audit" },
                    new Object[] { tenantId.toString(), "settings" }));
            audit.append(new AuditEvent(tenantId, null, AuditEvent.Action.TENANT_CREATED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.TENANT, tenantId, correlationId));
        });
        return tenantId;
    }

    private static void validate(ProvisioningRequest request) {
        if (request == null || request.displayName() == null || request.displayName().isBlank()
                || request.displayName().strip().length() > 200) {
            throw new IllegalArgumentException("Invalid tenant display name");
        }
        String username = request.initialAdminUsername();
        if (username == null || !username.matches("[a-zA-Z0-9._@+\\-]{1,200}")) {
            throw new IllegalArgumentException("Invalid initial admin username");
        }
        String password = request.initialAdminPassword();
        if (password == null || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Invalid initial admin password");
        }
        if (request.publicSlug() != null && !request.publicSlug().matches("[a-z0-9](?:[a-z0-9-]{0,78}[a-z0-9])?")) {
            throw new IllegalArgumentException("Invalid public slug");
        }
        try {
            if (java.util.Locale.forLanguageTag(request.locale()).getLanguage().isBlank()) {
                throw new IllegalArgumentException("Invalid locale");
            }
            java.time.ZoneId.of(request.timeZone());
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Invalid locale or time zone");
        }
        if (request.currencyCode() == null || !request.currencyCode().matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Invalid currency code");
        }
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    record ProvisioningRequest(String displayName, String legalName, String publicSlug, String locale,
            String timeZone, String currencyCode, String initialAdminUsername, String initialAdminPassword) { }
}
