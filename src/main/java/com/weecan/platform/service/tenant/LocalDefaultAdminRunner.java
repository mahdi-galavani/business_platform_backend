package com.weecan.platform.service.tenant;

import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Qualifier;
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

    LocalDefaultAdminRunner(JdbcTemplate jdbc, AuditWriter audit,
                            @Qualifier("transactionManager") PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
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
            restoreLocalAdminPermissions(tenantKey, roleId);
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
            verifyLocalAdmin(tenantKey, userId, roleId);

            if (newTenant) {
                audit.append(new AuditEvent(TENANT_ID, null, AuditEvent.Action.TENANT_CREATED,
                        AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.TENANT, TENANT_ID, UUID.randomUUID()));
            }
        });
        log.warn("Local admin bootstrap synchronized. Change/remove admin/admin before exposing this local profile.");
        log.info("Local default tenant ID: {}", TENANT_ID);
    }

    /** Restores missing built-in definitions without reactivating suspended permissions. */
    private void restoreLocalAdminPermissions(String tenantKey, String roleId) {
        jdbc.update("""
                INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
                ('academy.manage', 'academy', 'Manage academy records', 'ACTIVE'),
                ('academy.read', 'academy', 'Read academy records', 'ACTIVE'),
                ('cms.page.manage', 'cms', 'Manage and publish tenant website pages', 'ACTIVE'),
                ('cms.page.read', 'cms', 'Read tenant website pages', 'ACTIVE'),
                ('commerce.manage', 'commerce', 'Manage catalog and orders', 'ACTIVE'),
                ('commerce.read', 'commerce', 'Read catalog and orders', 'ACTIVE'),
                ('crm.manage', 'crm', 'Manage CRM records', 'ACTIVE'),
                ('crm.read', 'crm', 'Read CRM records', 'ACTIVE'),
                ('data-import.manage', 'data-import', 'Stage and commit imports', 'ACTIVE'),
                ('data-import.read', 'data-import', 'Read import previews and results', 'ACTIVE'),
                ('finance.manage', 'finance', 'Manage financial records', 'ACTIVE'),
                ('finance.read', 'finance', 'Read financial records', 'ACTIVE'),
                ('identity.profile.read', 'identity', 'Read user profile', 'ACTIVE'),
                ('identity.profile.update', 'identity', 'Update user profile', 'ACTIVE'),
                ('inventory.manage', 'inventory', 'Manage inventory', 'ACTIVE'),
                ('inventory.read', 'inventory', 'Read inventory', 'ACTIVE'),
                ('lms.manage', 'lms', 'Manage learning records', 'ACTIVE'),
                ('lms.read', 'lms', 'Read learning records', 'ACTIVE'),
                ('notifications.manage', 'notifications', 'Manage notification records', 'ACTIVE'),
                ('notifications.read', 'notifications', 'Read notification records', 'ACTIVE'),
                ('purchasing.manage', 'purchasing', 'Manage purchasing records', 'ACTIVE'),
                ('purchasing.read', 'purchasing', 'Read purchasing records', 'ACTIVE'),
                ('reporting.read', 'reporting', 'Read business reports', 'ACTIVE'),
                ('settings.read', 'settings', 'Read tenant settings', 'ACTIVE'),
                ('tenant.access.manage', 'tenant', 'Create tenant roles and assign them to members', 'ACTIVE'),
                ('tenant.module.manage', 'tenant', 'Enable and disable tenant modules', 'ACTIVE'),
                ('tenant.module.read', 'tenant', 'Read tenant module configuration', 'ACTIVE'),
                ('tenant.profile.read', 'tenant', 'Read tenant profile and branding', 'ACTIVE'),
                ('tenant.profile.update', 'tenant', 'Update tenant profile and branding', 'ACTIVE')
                ON DUPLICATE KEY UPDATE permission_key = platform_permission.permission_key
                """);
        jdbc.update("""
                INSERT INTO role_permission (tenant_id, role_id, permission_key, scope)
                SELECT ?, ?, permission_key, 'ALL' FROM platform_permission WHERE status = 'ACTIVE'
                ON DUPLICATE KEY UPDATE scope = role_permission.scope
                """, tenantKey, roleId);
    }

    /** Check actual membership and module availability, not just the existence of grants. */
    private void verifyLocalAdmin(String tenantKey, UUID userId, String roleId) {
        Set<String> expected = new java.util.TreeSet<>(jdbc.queryForList(
                "SELECT permission_key FROM platform_permission WHERE status='ACTIVE'", String.class));
        var effective = jdbc.queryForList("""
                SELECT p.permission_key FROM platform_permission p
                JOIN platform_module m ON m.module_key=p.module_key AND m.status='ACTIVE'
                JOIN tenant_module tm ON tm.module_key=m.module_key AND tm.tenant_id=? AND tm.enabled=TRUE
                JOIN tenant t ON t.id=tm.tenant_id AND t.status='ACTIVE'
                JOIN role_permission rp ON rp.tenant_id=t.id AND rp.permission_key=p.permission_key AND rp.scope='ALL'
                JOIN membership_role mr ON mr.tenant_id=t.id AND mr.role_id=rp.role_id
                JOIN tenant_membership member_row ON member_row.tenant_id=t.id AND member_row.user_id=mr.user_id
                JOIN app_user actor ON actor.id=mr.user_id AND actor.enabled=TRUE
                WHERE p.status='ACTIVE' AND mr.user_id=? AND mr.role_id=?
                  AND member_row.active=TRUE AND member_row.removed_at IS NULL
                """, String.class, tenantKey, userId.toString(), roleId);
        log.info("Local tenant_admin effective permissions: {}/{}", effective.size(), expected.size());
        expected.removeAll(effective);
        if (!expected.isEmpty()) log.warn("Unavailable local tenant_admin permissions: {}", expected);
    }
}
