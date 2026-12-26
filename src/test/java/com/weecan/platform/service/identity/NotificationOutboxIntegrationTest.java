package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import static org.assertj.core.api.Assertions.assertThat;

import com.weecan.platform.service.notifications.NotificationProvider;
import com.weecan.platform.service.notifications.NotificationQueue;
import com.weecan.platform.service.notifications.NotificationService;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class NotificationOutboxIntegrationTest {
    @Autowired NotificationService notifications;
    @Autowired NotificationQueue queue;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
        properties.add("platform.notifications.worker-enabled", () -> "false");
    }

    @Test
    void queuesOnceAndRecordsRetryAndSimulation() {
        UUID tenant = UUID.randomUUID(), actor = UUID.randomUUID(), role = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'Notification test', 'ACTIVE')", tenant.toString());
        jdbc.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')", actor.toString(), "notice-" + actor);
        jdbc.update("INSERT INTO tenant_membership(tenant_id, user_id, active) VALUES (?, ?, TRUE)", tenant.toString(), actor.toString());
        jdbc.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'notice-test')", tenant.toString(), role.toString());
        jdbc.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), actor.toString(), role.toString());
        jdbc.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, 'notifications.manage', 'ALL')",
                tenant.toString(), role.toString());
        jdbc.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, 'notifications', TRUE)", tenant.toString());
        var context = new TenantContext(tenant, actor);
        notifications.configure(context, new NotificationService.ConfigInput("SMS", "mock", true, 100, 3));
        notifications.template(context, new NotificationService.TemplateInput("enrollment", "SMS", "سلام {{name}}", "TRANSACTIONAL"));
        var input = new NotificationService.MessageInput(UUID.randomUUID(), "enrollment", "SMS", "sample-recipient", null,
                null, Map.of("name", "سارا"), null, null);
        UUID message = notifications.enqueue(context, input);
        assertThat(notifications.enqueue(context, input)).isEqualTo(message);
        var first = queue.claim();
        assertThat(first.messageId()).isEqualTo(message);
        queue.finish(first, new NotificationProvider.Delivery(false, false, true, null, "TEMPORARY"));
        jdbc.update("UPDATE notification_message SET next_attempt_at = CURRENT_TIMESTAMP(6) WHERE tenant_id = ? AND id = ?",
                tenant.toString(), message.toString());
        var second = queue.claim();
        queue.finish(second, new NotificationProvider.Delivery(true, true, false, "mock-ref", "SIMULATED"));
        assertThat(jdbc.queryForObject("SELECT status FROM notification_message WHERE tenant_id = ? AND id = ?",
                String.class, tenant.toString(), message.toString())).isEqualTo("SIMULATED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_attempt WHERE tenant_id = ? AND message_id = ?",
                Integer.class, tenant.toString(), message.toString())).isEqualTo(2);
    }
}
