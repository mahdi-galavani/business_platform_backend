package com.weecan.platform.service.tenant;

import com.weecan.platform.TestSchema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.audit.SecurityAuditWriter;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.access.AccessDeniedException;

class TenantProfileSecurityIntegrationTest {
    @Test
    void auditsRealChangesAndFailedAttemptsWithRestrictedDatabaseAccount() {
        var url = System.getenv("MYSQL_TEST_URL");
        var adminUser = System.getenv("MYSQL_TEST_USERNAME");
        var adminPassword = System.getenv("MYSQL_TEST_PASSWORD");
        var runtimeUser = System.getenv("MYSQL_RUNTIME_TEST_USERNAME");
        var runtimePassword = System.getenv("MYSQL_RUNTIME_TEST_PASSWORD");
        Assumptions.assumeTrue(url != null && adminUser != null && adminPassword != null
                && runtimeUser != null && runtimePassword != null,
                "Set MYSQL_TEST_* and MYSQL_RUNTIME_TEST_* for an isolated disposable database");
        var adminDataSource = new DriverManagerDataSource(url, adminUser, adminPassword);
        TestSchema.apply(adminDataSource);
        var admin = new JdbcTemplate(adminDataSource);
        var runtimeDataSource = new DriverManagerDataSource(url, runtimeUser, runtimePassword);
        var runtime = new JdbcTemplate(runtimeDataSource);
        var transactionManager = new DataSourceTransactionManager(runtimeDataSource);
        var writer = new AuditWriter(runtime);
        var securityWriter = new SecurityAuditWriter(runtime);
        var service = new TenantProfileService(runtime, writer, securityWriter, transactionManager);
        var tenant = UUID.randomUUID();
        var actor = UUID.randomUUID();
        var role = UUID.randomUUID();
        admin.update("INSERT INTO tenant(id, name, status) VALUES (?, 'original', 'ACTIVE')", tenant.toString());
        admin.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')", actor.toString(), "synthetic-" + actor);
        admin.update("INSERT INTO tenant_membership(tenant_id, user_id) VALUES (?, ?)", tenant.toString(), actor.toString());
        admin.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'manager')", tenant.toString(), role.toString());
        admin.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), actor.toString(), role.toString());
        admin.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, 'tenant', TRUE)", tenant.toString());
        admin.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, 'tenant.profile.update', 'ALL')", tenant.toString(), role.toString());

        var successCorrelation = UUID.randomUUID();
        service.rename(tenant, actor, "updated", successCorrelation);
        assertThat(admin.queryForObject("SELECT name FROM tenant WHERE id = ?", String.class, tenant.toString())).isEqualTo("updated");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM audit_log WHERE tenant_id = ? AND actor_id = ? AND action = 'TENANT_RENAMED' AND outcome = 'SUCCESS' AND correlation_id = ?", Integer.class,
                tenant.toString(), actor.toString(), successCorrelation.toString())).isEqualTo(1);

        var deniedCorrelation = UUID.randomUUID();
        assertThatThrownBy(() -> service.rename(tenant, UUID.randomUUID(), "forbidden", deniedCorrelation)).isInstanceOf(AccessDeniedException.class);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM security_audit_log WHERE correlation_id = ? AND outcome = 'DENIED'", Integer.class, deniedCorrelation.toString())).isEqualTo(1);
        var invalidCorrelation = UUID.randomUUID();
        assertThatThrownBy(() -> service.rename(tenant, actor, " ", invalidCorrelation)).isInstanceOf(IllegalArgumentException.class);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM security_audit_log WHERE correlation_id = ? AND outcome = 'FAILURE'", Integer.class, invalidCorrelation.toString())).isEqualTo(1);

        var failingWriter = new AuditWriter(runtime) {
            @Override
            public UUID append(AuditEvent event) {
                throw new DataAccessResourceFailureException("simulated audit failure");
            }
        };
        var failingService = new TenantProfileService(runtime, failingWriter, securityWriter, transactionManager);
        var failureCorrelation = UUID.randomUUID();
        assertThatThrownBy(() -> failingService.rename(tenant, actor, "must roll back", failureCorrelation)).isInstanceOf(DataAccessException.class);
        assertThat(admin.queryForObject("SELECT name FROM tenant WHERE id = ?", String.class, tenant.toString())).isEqualTo("updated");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM security_audit_log WHERE correlation_id = ? AND outcome = 'FAILURE'", Integer.class, failureCorrelation.toString())).isEqualTo(1);

        var failingSecurityWriter = new SecurityAuditWriter(runtime) {
            @Override
            public void appendTenantRenameFailure(UUID tenantId, UUID actorId, UUID correlationId, Outcome outcome) {
                throw new DataAccessResourceFailureException("simulated security audit failure");
            }
        };
        var unavailableAuditService = new TenantProfileService(runtime, writer, failingSecurityWriter, transactionManager);
        assertThatThrownBy(() -> unavailableAuditService.rename(tenant, UUID.randomUUID(), "forbidden", UUID.randomUUID()))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(admin.queryForObject("SELECT name FROM tenant WHERE id = ?", String.class, tenant.toString())).isEqualTo("updated");

        assertThatThrownBy(() -> runtime.update("UPDATE audit_log SET action = 'TAMPERED'")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> runtime.update("DELETE FROM audit_log")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> runtime.queryForList("SELECT password_hash FROM app_user")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> runtime.execute("ALTER TABLE audit_log ADD COLUMN tampered INT")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> runtime.update("DELETE FROM security_audit_log")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> runtime.update("UPDATE security_audit_log SET outcome = 'FAILURE'")).isInstanceOf(DataAccessException.class);
    }
}
