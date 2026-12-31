package com.weecan.platform.service.tenant;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** tenant و مدیر نخست آن را در یک عملیات یک‌باره و تراکنشی ایجاد می‌کند؛ برای آن endpoint عمومی وجود ندارد. */
public final class TenantProvisioningService {
    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder(12);
    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;
    private final AuditWriter audit;
    private final TransactionTemplate transaction;

    public TenantProvisioningService(JdbcTemplate jdbc, AuditWriter audit, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.entityManager = null;
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
    }

    public TenantProvisioningService(EntityManager entityManager, AuditWriter audit, PlatformTransactionManager manager) {
        this.jdbc = null;
        this.entityManager = Objects.requireNonNull(entityManager);
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
    }

    UUID provision(ProvisioningRequest request, UUID correlationId) {
        validate(request);
        Objects.requireNonNull(correlationId);
        UUID tenantId = UuidCreator.getTimeOrderedEpoch();
        UUID userId = UuidCreator.getTimeOrderedEpoch();
        UUID roleId = UuidCreator.getTimeOrderedEpoch();
        UUID customerRoleId = UuidCreator.getTimeOrderedEpoch();
        String passwordHash = PASSWORD_ENCODER.encode(request.initialAdminPassword());
        transaction.executeWithoutResult(status -> {
            update("INSERT INTO tenant (id, name, status) VALUES (?, ?, 'ACTIVE')",
                    tenantId.toString(), request.displayName().strip());
            update("""
                    INSERT INTO tenant_branding_profile (tenant_id, display_name, legal_name, public_slug,
                        default_locale, time_zone, currency_code)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, tenantId.toString(), request.displayName().strip(), trimToNull(request.legalName()),
                    trimToNull(request.publicSlug()), request.locale(), request.timeZone(), request.currencyCode());
            update("INSERT INTO app_user (id, username, password_hash, created_by, updated_by) VALUES (?, ?, ?, ?, ?)",
                    userId.toString(), request.initialAdminUsername().strip(), passwordHash,
                    userId.toString(), userId.toString());
            update("INSERT INTO tenant_membership (tenant_id, user_id, active) VALUES (?, ?, TRUE)",
                    tenantId.toString(), userId.toString());
            update("INSERT INTO tenant_role (tenant_id, id, role_key) VALUES (?, ?, 'tenant_admin')",
                    tenantId.toString(), roleId.toString());
            update("INSERT INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)",
                    tenantId.toString(), userId.toString(), roleId.toString());
            update("""
                    INSERT INTO role_permission (tenant_id, role_id, permission_key, scope)
                    SELECT ?, ?, permission_key, 'ALL' FROM platform_permission WHERE status = 'ACTIVE'
                    """, tenantId.toString(), roleId.toString());
            update("INSERT INTO tenant_role (tenant_id, id, role_key) VALUES (?, ?, 'customer')",
                    tenantId.toString(), customerRoleId.toString());
            update("""
                    INSERT INTO role_permission (tenant_id, role_id, permission_key, scope)
                    SELECT ?, ?, permission_key, 'ALL' FROM platform_permission
                    WHERE status = 'ACTIVE'
                      AND permission_key IN ('identity.profile.read', 'identity.profile.update')
                    """, tenantId.toString(), customerRoleId.toString());
            update("""
                    INSERT INTO tenant_module (tenant_id, module_key, enabled)
                    SELECT ?, module_key, TRUE FROM platform_module WHERE status = 'ACTIVE'
                    """, tenantId.toString());
            audit.append(new AuditEvent(tenantId, null, AuditEvent.Action.TENANT_CREATED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.TENANT, tenantId, correlationId));
        });
        return tenantId;
    }

    private int update(String sql, Object... parameters) {
        if (jdbc != null) {
            Object[] normalized = parameters.clone();
            for (int i = 0; i < normalized.length; i++) {
                if (normalized[i] instanceof java.time.Instant instant) {
                    normalized[i] = java.sql.Timestamp.from(instant);
                }
            }
            return jdbc.update(sql, normalized);
        }
        var query = entityManager.createNativeQuery(sql);
        for (int i = 0; i < parameters.length; i++) query.setParameter(i + 1, parameters[i]);
        return query.executeUpdate();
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
