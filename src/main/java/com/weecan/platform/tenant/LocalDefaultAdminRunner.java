package com.weecan.platform.tenant;

import com.weecan.platform.audit.AuditEvent;
import com.weecan.platform.audit.AuditWriter;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Seeds a local-only tenant admin to make a fresh development database immediately usable. */
@Component
@Profile({"local", "dev"})
@ConditionalOnProperty(name = "platform.dev.bootstrap-admin.enabled", havingValue = "true", matchIfMissing = true)
final class LocalDefaultAdminRunner implements ApplicationRunner {
    static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ROLE_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final Logger log = LoggerFactory.getLogger(LocalDefaultAdminRunner.class);

    private final JdbcTemplate jdbc;
    private final AuditWriter audit;
    private final TransactionTemplate transaction;

    LocalDefaultAdminRunner(JdbcTemplate jdbc, AuditWriter audit, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
    }

    @Override
    public void run(ApplicationArguments args) {
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username = 'admin'", Integer.class);
        if (existing != null && existing > 0) {
            log.info("Local default admin already exists; bootstrap skipped.");
            return;
        }
        Integer tenantExists = jdbc.queryForObject("SELECT COUNT(*) FROM tenant WHERE id = ?", Integer.class,
                TENANT_ID.toString());
        if (tenantExists != null && tenantExists > 0) {
            throw new IllegalStateException("Reserved local bootstrap tenant ID is already in use.");
        }

        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO tenant (id, name, status) VALUES (?, ?, 'ACTIVE')",
                    TENANT_ID.toString(), "Fandoq Local");
            jdbc.update("""
                    INSERT INTO tenant_branding_profile
                        (tenant_id, display_name, public_slug, default_locale, time_zone, currency_code)
                    VALUES (?, 'Fandoq', 'fandoq', 'fa-IR', 'Asia/Tehran', 'IRR')
                    """, TENANT_ID.toString());
            jdbc.update("INSERT INTO app_user (id, username, password_hash) VALUES (?, 'admin', ?)",
                    USER_ID.toString(), new BCryptPasswordEncoder(12).encode("admin"));
            jdbc.update("INSERT INTO tenant_membership (tenant_id, user_id, active) VALUES (?, ?, TRUE)",
                    TENANT_ID.toString(), USER_ID.toString());
            jdbc.update("INSERT INTO tenant_role (tenant_id, id, role_key) VALUES (?, ?, 'tenant_admin')",
                    TENANT_ID.toString(), ROLE_ID.toString());
            jdbc.update("INSERT INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)",
                    TENANT_ID.toString(), USER_ID.toString(), ROLE_ID.toString());
            jdbc.update("""
                    INSERT INTO role_permission (tenant_id, role_id, permission_key, scope)
                    SELECT ?, ?, permission_key, 'ALL' FROM platform_permission WHERE status = 'ACTIVE'
                    """, TENANT_ID.toString(), ROLE_ID.toString());
            jdbc.update("""
                    INSERT INTO tenant_module (tenant_id, module_key, enabled)
                    SELECT ?, module_key, TRUE FROM platform_module WHERE status = 'ACTIVE'
                    """, TENANT_ID.toString());
            audit.append(new AuditEvent(TENANT_ID, null, AuditEvent.Action.TENANT_CREATED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.TENANT, TENANT_ID, UUID.randomUUID()));
        });
        log.warn("Local default admin created. Change/remove admin/admin before exposing this local profile.");
        log.info("Local default tenant ID: {}", TENANT_ID);
    }
}
