package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import com.weecan.platform.TestSchema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weecan.platform.service.audit.SecurityAuditWriter;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.tenant.TenantProfileService;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AuthenticationIntegrationTest {
    @Test
    void verifiesCredentialsMembershipRevocationAndAuditsWithDedicatedAccount() {
        String url = System.getenv("MYSQL_TEST_URL");
        String adminUser = System.getenv("MYSQL_TEST_USERNAME");
        String adminPassword = System.getenv("MYSQL_TEST_PASSWORD");
        String identityUser = System.getenv("MYSQL_IDENTITY_TEST_USERNAME");
        String identityPassword = System.getenv("MYSQL_IDENTITY_TEST_PASSWORD");
        String runtimeUser = System.getenv("MYSQL_RUNTIME_TEST_USERNAME");
        String runtimePassword = System.getenv("MYSQL_RUNTIME_TEST_PASSWORD");
        Assumptions.assumeTrue(url != null && adminUser != null && adminPassword != null
                && identityUser != null && identityPassword != null && runtimeUser != null && runtimePassword != null);
        var adminDataSource = new DriverManagerDataSource(url, adminUser, adminPassword);
        TestSchema.apply(adminDataSource);
        var admin = new JdbcTemplate(adminDataSource);
        var identityDataSource = new DriverManagerDataSource(url, identityUser, identityPassword);
        var identityJdbc = new JdbcTemplate(identityDataSource);
        var service = new AuthenticationService(identityJdbc, new SecurityAuditWriter(identityJdbc),
                new DataSourceTransactionManager(identityDataSource));
        UUID tenant = UUID.randomUUID();
        UUID otherTenant = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID role = UUID.randomUUID();
        String username = "synthetic-" + user;
        String password = "test-only-password";
        admin.update("INSERT INTO tenant(id, name, status) VALUES (?, 'test', 'ACTIVE'), (?, 'other', 'ACTIVE')", tenant.toString(), otherTenant.toString());
        admin.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, ?)", user.toString(), username, new BCryptPasswordEncoder(12).encode(password));
        admin.update("INSERT INTO tenant_membership(tenant_id, user_id) VALUES (?, ?)", tenant.toString(), user.toString());
        admin.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'manager')", tenant.toString(), role.toString());
        admin.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), user.toString(), role.toString());
        admin.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, 'tenant', TRUE)", tenant.toString());
        admin.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, 'tenant.profile.update', 'ALL')", tenant.toString(), role.toString());

        UUID success = UUID.randomUUID();
        TenantContext context = service.authenticate(username, password, tenant, success);
        assertThat(context.tenantId()).isEqualTo(tenant);
        assertThat(context.actorId()).isEqualTo(user);
        assertThat(service.isActive(context)).isTrue();
        var runtimeDataSource = new DriverManagerDataSource(url, runtimeUser, runtimePassword);
        var runtime = new JdbcTemplate(runtimeDataSource);
        var profile = new TenantProfileService(runtime, new AuditWriter(runtime), new SecurityAuditWriter(runtime), new DataSourceTransactionManager(runtimeDataSource));
        profile.rename(context, "authenticated rename", UUID.randomUUID());
        assertThat(admin.queryForObject("SELECT name FROM tenant WHERE id = ?", String.class, tenant.toString())).isEqualTo("authenticated rename");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM security_audit_log WHERE correlation_id = ? AND outcome = 'SUCCESS' AND actor_id = ?", Integer.class, success.toString(), user.toString())).isEqualTo(1);
        UUID denied = UUID.randomUUID();
        assertThatThrownBy(() -> service.authenticate(username, "wrong", tenant, denied)).isInstanceOf(BadCredentialsException.class).hasMessage("Invalid credentials");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM security_audit_log WHERE correlation_id = ? AND outcome = 'DENIED' AND actor_id IS NULL", Integer.class, denied.toString())).isEqualTo(1);
        assertThatThrownBy(() -> service.authenticate("unknown", password, tenant, UUID.randomUUID())).isInstanceOf(BadCredentialsException.class).hasMessage("Invalid credentials");
        assertThatThrownBy(() -> service.authenticate(username, password, otherTenant, UUID.randomUUID())).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> service.authenticate(username, "x".repeat(73), tenant, UUID.randomUUID())).isInstanceOf(BadCredentialsException.class);
        admin.update("UPDATE tenant SET status = 'SUSPENDED' WHERE id = ?", tenant.toString());
        assertThat(service.isActive(context)).isFalse();
        assertThatThrownBy(() -> service.authenticate(username, password, tenant, UUID.randomUUID())).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> profile.rename(context, "forbidden", UUID.randomUUID())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        admin.update("UPDATE tenant SET status = 'ACTIVE' WHERE id = ?", tenant.toString());
        admin.update("UPDATE tenant_membership SET active = FALSE WHERE tenant_id = ? AND user_id = ?", tenant.toString(), user.toString());
        assertThat(service.isActive(context)).isFalse();
        assertThatThrownBy(() -> service.authenticate(username, password, tenant, UUID.randomUUID())).isInstanceOf(BadCredentialsException.class);
        admin.update("UPDATE tenant_membership SET active = TRUE WHERE tenant_id = ? AND user_id = ?", tenant.toString(), user.toString());
        admin.update("UPDATE app_user SET enabled = FALSE WHERE id = ?", user.toString());
        assertThat(service.isActive(context)).isFalse();
        assertThatThrownBy(() -> service.authenticate(username, password, tenant, UUID.randomUUID())).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> identityJdbc.update("DELETE FROM security_audit_log")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> identityJdbc.update("UPDATE app_user SET enabled = TRUE")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> identityJdbc.execute("ALTER TABLE app_user ADD COLUMN forbidden INT")).isInstanceOf(DataAccessException.class);
        admin.update("UPDATE app_user SET enabled = TRUE WHERE id = ?", user.toString());
        var failingAudit = new SecurityAuditWriter(identityJdbc) {
            @Override
            public void appendAuthentication(UUID tenantId, UUID actorId, UUID correlationId, Outcome outcome) {
                throw new org.springframework.dao.DataAccessResourceFailureException("simulated audit failure");
            }
        };
        var unavailableAudit = new AuthenticationService(identityJdbc, failingAudit, new DataSourceTransactionManager(identityDataSource));
        assertThatThrownBy(() -> unavailableAudit.authenticate(username, password, tenant, UUID.randomUUID())).isInstanceOf(DataAccessException.class);
        String throttledUsername = "throttled-" + UUID.randomUUID();
        UUID throttledUser = UUID.randomUUID();
        admin.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, ?)", throttledUser.toString(), throttledUsername, new BCryptPasswordEncoder(12).encode(password));
        admin.update("INSERT INTO tenant_membership(tenant_id, user_id) VALUES (?, ?)", tenant.toString(), throttledUser.toString());
        var limiter = new LoginRateLimiter(identityJdbc, new DataSourceTransactionManager(identityDataSource), 10, 3000);
        for (int attempt = 0; attempt < 10; attempt++) {
            assertThat(limiter.acquire(throttledUsername)).isTrue();
        }
        UUID throttled = UUID.randomUUID();
        assertThatThrownBy(() -> service.authenticate(throttledUsername, password, tenant, throttled))
                .isInstanceOf(BadCredentialsException.class).hasMessage("Invalid credentials");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM security_audit_log WHERE correlation_id = ? AND outcome = 'DENIED'", Integer.class, throttled.toString())).isEqualTo(1);
    }
}
