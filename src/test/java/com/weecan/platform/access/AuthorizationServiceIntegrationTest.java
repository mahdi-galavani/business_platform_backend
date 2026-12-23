package com.weecan.platform.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class AuthorizationServiceIntegrationTest {
    @Test
    void requiresActiveMembershipUserTenantModuleAndMatchingPermission() {
        var url = System.getenv("MYSQL_TEST_URL");
        var username = System.getenv("MYSQL_TEST_USERNAME");
        var password = System.getenv("MYSQL_TEST_PASSWORD");
        Assumptions.assumeTrue(url != null && username != null && password != null,
                "Set MYSQL_TEST_* to an isolated disposable MySQL database");
        var dataSource = new DriverManagerDataSource(url, username, password);
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        var access = new AuthorizationService(jdbc);
        var tenant = UUID.randomUUID();
        var otherTenant = UUID.randomUUID();
        var user = UUID.randomUUID();
        var role = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'first', 'ACTIVE'), (?, 'second', 'ACTIVE')", tenant.toString(), otherTenant.toString());
        jdbc.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')", user.toString(), "synthetic-" + user);
        jdbc.update("INSERT INTO tenant_membership(tenant_id, user_id) VALUES (?, ?)", tenant.toString(), user.toString());
        jdbc.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'admin')", tenant.toString(), role.toString());
        jdbc.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), user.toString(), role.toString());
        jdbc.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, 'settings', TRUE)", tenant.toString());
        jdbc.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, 'other', TRUE)", tenant.toString());
        jdbc.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, 'settings.read', 'ALL')", tenant.toString(), role.toString());

        assertThat(access.hasTenantWidePermission(tenant, user, "settings", "settings.read")).isTrue();
        assertThat(access.hasTenantWidePermission(otherTenant, user, "settings", "settings.read")).isFalse();
        assertThat(access.hasTenantWidePermission(tenant, user, "settings", "settings.write")).isFalse();
        assertThat(access.hasTenantWidePermission(tenant, user, "other", "settings.read")).isFalse();
        jdbc.update("UPDATE role_permission SET scope = 'OWN' WHERE tenant_id = ? AND role_id = ?", tenant.toString(), role.toString());
        assertThat(access.hasTenantWidePermission(tenant, user, "settings", "settings.read")).isFalse();
        jdbc.update("UPDATE role_permission SET scope = 'ALL' WHERE tenant_id = ? AND role_id = ?", tenant.toString(), role.toString());
        jdbc.update("UPDATE tenant_module SET enabled = FALSE WHERE tenant_id = ?", tenant.toString());
        assertThat(access.hasTenantWidePermission(tenant, user, "settings", "settings.read")).isFalse();
        jdbc.update("UPDATE tenant_module SET enabled = TRUE WHERE tenant_id = ?", tenant.toString());
        jdbc.update("UPDATE tenant_membership SET active = FALSE WHERE tenant_id = ? AND user_id = ?", tenant.toString(), user.toString());
        assertThat(access.hasTenantWidePermission(tenant, user, "settings", "settings.read")).isFalse();
        jdbc.update("UPDATE tenant_membership SET active = TRUE WHERE tenant_id = ? AND user_id = ?", tenant.toString(), user.toString());
        jdbc.update("UPDATE app_user SET enabled = FALSE WHERE id = ?", user.toString());
        assertThat(access.hasTenantWidePermission(tenant, user, "settings", "settings.read")).isFalse();
        jdbc.update("UPDATE app_user SET enabled = TRUE WHERE id = ?", user.toString());
        jdbc.update("UPDATE tenant SET status = 'SUSPENDED' WHERE id = ?", tenant.toString());
        assertThat(access.hasTenantWidePermission(tenant, user, "settings", "settings.read")).isFalse();
    }
}
