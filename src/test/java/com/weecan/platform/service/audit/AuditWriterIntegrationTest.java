package com.weecan.platform.service.audit;

import com.weecan.platform.model.audit.AuditEvent;


import com.weecan.platform.TestSchema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

class AuditWriterIntegrationTest {
    @Test
    void recordsAndRollsBackEventsAndRejectsCrossTenantActor() {
        var url = System.getenv("MYSQL_TEST_URL");
        var username = System.getenv("MYSQL_TEST_USERNAME");
        var password = System.getenv("MYSQL_TEST_PASSWORD");
        Assumptions.assumeTrue(url != null && username != null && password != null,
                "Set MYSQL_TEST_* to an isolated disposable MySQL database");
        var dataSource = new DriverManagerDataSource(url, username, password);
        TestSchema.apply(dataSource);
        var jdbc = new JdbcTemplate(dataSource);
        var transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        var writer = new AuditWriter(jdbc);
        var tenant = UUID.randomUUID();
        var otherTenant = UUID.randomUUID();
        var actor = UUID.randomUUID();
        var correlation = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'audit test', 'ACTIVE'), (?, 'other', 'ACTIVE')",
                tenant.toString(), otherTenant.toString());
        jdbc.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')",
                actor.toString(), "synthetic-" + actor);
        jdbc.update("INSERT INTO tenant_membership(tenant_id, user_id) VALUES (?, ?)", tenant.toString(), actor.toString());
        var event = new AuditEvent(tenant, actor, AuditEvent.Action.ROLE_GRANTED, AuditEvent.Outcome.SUCCESS,
                AuditEvent.ResourceType.ROLE, UUID.randomUUID(), correlation);

        assertThatThrownBy(() -> writer.append(event)).isInstanceOf(IllegalStateException.class);
        var otherDataSource = new DriverManagerDataSource(url, username, password);
        var unrelatedTransaction = new TransactionTemplate(new DataSourceTransactionManager(otherDataSource));
        assertThatThrownBy(() -> unrelatedTransaction.execute(status -> writer.append(event)))
                .isInstanceOf(IllegalStateException.class);
        var eventId = transactions.execute(status -> writer.append(event));
        assertThat(eventId.version()).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE tenant_id = ? AND id = ? AND correlation_id = ? AND outcome = 'SUCCESS'",
                Integer.class, tenant.toString(), eventId.toString(), correlation.toString())).isEqualTo(1);

        transactions.executeWithoutResult(status -> {
            jdbc.update("UPDATE tenant SET name = ? WHERE id = ?", "changed", tenant.toString());
            writer.append(event);
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE tenant_id = ?", Integer.class, tenant.toString())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT name FROM tenant WHERE id = ?", String.class, tenant.toString())).isEqualTo("audit test");

        var crossTenantEvent = new AuditEvent(otherTenant, actor, AuditEvent.Action.ROLE_GRANTED,
                AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.ROLE, UUID.randomUUID(), correlation);
        assertThatThrownBy(() -> transactions.execute(status -> {
            jdbc.update("UPDATE tenant SET name = ? WHERE id = ?", "must roll back", otherTenant.toString());
            return writer.append(crossTenantEvent);
        }))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT name FROM tenant WHERE id = ?", String.class, otherTenant.toString())).isEqualTo("other");
    }
}
