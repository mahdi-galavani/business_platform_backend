package com.weecan.platform.service.tenant;

import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Seeds the default tenant admin when missing so a fresh database is immediately usable. */
@Component
@ConditionalOnProperty(name = "platform.dev.bootstrap-admin.enabled", havingValue = "true", matchIfMissing = true)
final class LocalDefaultAdminRunner implements ApplicationRunner {
    static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ROLE_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final Logger log = LoggerFactory.getLogger(LocalDefaultAdminRunner.class);

    private final JdbcTemplate jdbc;
    private final AuditWriter audit;
    private final TransactionTemplate transaction;
    private final com.weecan.platform.service.storefront.StorefrontSeedService storefrontSeed;

    LocalDefaultAdminRunner(JdbcTemplate jdbc, AuditWriter audit, PlatformTransactionManager manager,
            com.weecan.platform.service.storefront.StorefrontSeedService storefrontSeed) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
        this.storefrontSeed = storefrontSeed;
    }

    @Override
    public void run(ApplicationArguments args) {
        transaction.executeWithoutResult(status -> {
            String tenantKey = TENANT_ID.toString();
            boolean newTenant = jdbc.queryForObject("SELECT COUNT(*) FROM tenant WHERE id = ?", Integer.class,
                    tenantKey) == 0;
            if (newTenant) {
                jdbc.update("INSERT INTO tenant (id, name, status) VALUES (?, ?, 'ACTIVE')", tenantKey, "Fandoq Local");
            }
            jdbc.update("""
                    INSERT INTO tenant_branding_profile
                        (tenant_id, display_name, public_slug, default_locale, time_zone, currency_code)
                    SELECT ?, 'Fandoq', 'fandoq', 'fa-IR', 'Asia/Tehran', 'IRR'
                    WHERE NOT EXISTS (SELECT 1 FROM tenant_branding_profile WHERE tenant_id = ?)
                    """, tenantKey, tenantKey);

            var userIds = jdbc.query("SELECT id FROM app_user WHERE username = 'admin'",
                    (rs, rowNum) -> UUID.fromString(rs.getString(1)));
            UUID userId;
            if (userIds.isEmpty()) {
                userId = USER_ID;
                Integer reserved = jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE id = ?", Integer.class,
                        userId.toString());
                if (reserved != null && reserved > 0) userId = UUID.randomUUID();
                jdbc.update("INSERT INTO app_user (id, username, password_hash, created_by, updated_by) VALUES (?, 'admin', ?, ?, ?)",
                        userId.toString(), new BCryptPasswordEncoder(12).encode("admin"),
                        userId.toString(), userId.toString());
            } else {
                userId = userIds.getFirst();
                jdbc.update("UPDATE app_user SET enabled = TRUE WHERE id = ?", userId.toString());
            }

            jdbc.update("""
                    INSERT INTO tenant_membership (tenant_id, user_id, active)
                    VALUES (?, ?, TRUE)
                    ON DUPLICATE KEY UPDATE active = TRUE, removed_at = NULL
                    """, tenantKey, userId.toString());
            jdbc.update("""
                    INSERT INTO tenant_role (tenant_id, id, role_key)
                    SELECT ?, ?, 'tenant_admin' WHERE NOT EXISTS (
                        SELECT 1 FROM tenant_role WHERE tenant_id = ? AND role_key = 'tenant_admin')
                    """, tenantKey, ROLE_ID.toString(), tenantKey);
            String roleId = jdbc.queryForObject("SELECT id FROM tenant_role WHERE tenant_id = ? AND role_key = 'tenant_admin'",
                    String.class, tenantKey);
            jdbc.update("""
                    INSERT IGNORE INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)
                    """, tenantKey, userId.toString(), roleId);
            jdbc.update("""
                    INSERT IGNORE INTO role_permission (tenant_id, role_id, permission_key, scope)
                    SELECT ?, ?, permission_key, 'ALL' FROM platform_permission WHERE status = 'ACTIVE'
                    """, tenantKey, roleId);
            jdbc.update("""
                    INSERT INTO tenant_role (tenant_id, id, role_key)
                    SELECT ?, UUID(), 'customer' WHERE NOT EXISTS (
                        SELECT 1 FROM tenant_role WHERE tenant_id = ? AND role_key = 'customer')
                    """, tenantKey, tenantKey);
            jdbc.update("""
                    INSERT IGNORE INTO role_permission (tenant_id, role_id, permission_key, scope)
                    SELECT role_row.tenant_id, role_row.id, permission.permission_key, 'ALL'
                    FROM tenant_role role_row
                    JOIN platform_permission permission
                      ON permission.permission_key IN ('identity.profile.read', 'identity.profile.update')
                     AND permission.status = 'ACTIVE'
                    WHERE role_row.tenant_id = ? AND role_row.role_key = 'customer'
                    """, tenantKey);
            // Only enable modules that have no tenant row yet; respect modules disabled by the admin.
            jdbc.update("""
                    INSERT IGNORE INTO tenant_module (tenant_id, module_key, enabled)
                    SELECT ?, module_key, TRUE FROM platform_module WHERE status = 'ACTIVE'
                    """, tenantKey);
            storefrontSeed.seedIfEmpty(tenantKey);

            if (newTenant) {
                audit.append(new AuditEvent(TENANT_ID, null, AuditEvent.Action.TENANT_CREATED,
                        AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.TENANT, TENANT_ID, UUID.randomUUID()));
            }
        });
        log.warn("Local admin bootstrap synchronized. Change/remove admin/admin before exposing this local profile.");
        log.info("Local default tenant ID: {}", TENANT_ID);
    }
}
