package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weecan.platform.service.finance.FinanceService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class FinanceAllocationIntegrationTest {
    @Autowired FinanceService finance;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
    }

    @Test
    void allocatesAndReversesAnInstallmentWithoutExceedingItsBalance() {
        UUID tenant = UUID.randomUUID(), actor = UUID.randomUUID(), role = UUID.randomUUID();
        UUID warehouse = UUID.randomUUID(), location = UUID.randomUUID(), order = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'Finance test', 'ACTIVE')", tenant.toString());
        jdbc.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')",
                actor.toString(), "finance-" + actor);
        jdbc.update("INSERT INTO tenant_membership(tenant_id, user_id, active) VALUES (?, ?, TRUE)", tenant.toString(), actor.toString());
        jdbc.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'finance-test')", tenant.toString(), role.toString());
        jdbc.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), actor.toString(), role.toString());
        jdbc.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, 'finance.manage', 'ALL')",
                tenant.toString(), role.toString());
        jdbc.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, 'finance', TRUE)", tenant.toString());
        jdbc.update("INSERT INTO inventory_warehouse(tenant_id, id, name) VALUES (?, ?, 'Warehouse')", tenant.toString(), warehouse.toString());
        jdbc.update("INSERT INTO inventory_location(tenant_id, warehouse_id, id, name) VALUES (?, ?, ?, 'Location')",
                tenant.toString(), warehouse.toString(), location.toString());
        jdbc.update("""
                INSERT INTO commerce_order(tenant_id, id, actor_id, request_id, warehouse_id, location_id, currency, total, status)
                VALUES (?, ?, ?, ?, ?, ?, 'IRR', 100, 'FULFILLED')
                """, tenant.toString(), order.toString(), actor.toString(), UUID.randomUUID().toString(), warehouse.toString(), location.toString());
        var context = new TenantContext(tenant, actor);
        LocalDate today = LocalDate.now();
        UUID obligation = finance.draft(context, new FinanceService.DraftInput("SALE_ORDER", order, "Customer", today));
        finance.installments(context, obligation, List.of(new FinanceService.InstallmentInput(today, new BigDecimal("40")),
                new FinanceService.InstallmentInput(today.plusDays(30), new BigDecimal("60"))));
        UUID installment = UUID.fromString((String) jdbc.queryForObject("""
                SELECT id FROM finance_installment WHERE tenant_id = ? AND obligation_id = ? AND sequence_number = 1
                """, String.class, tenant.toString(), obligation.toString()));
        finance.post(context, obligation, "Manual recognition");
        UUID payment = finance.payment(context, new FinanceService.PaymentInput(UUID.randomUUID(), "USER", actor, "IN",
                "CASH", "IRR", new BigDecimal("50"), today, null));
        UUID allocation = finance.allocate(context, new FinanceService.AllocationInput(UUID.randomUUID(), payment, obligation,
                new BigDecimal("40"), installment));
        assertThatThrownBy(() -> finance.allocate(context, new FinanceService.AllocationInput(UUID.randomUUID(), payment,
                obligation, BigDecimal.ONE, installment))).isInstanceOf(ResponseStatusException.class);
        finance.reverseAllocation(context, allocation, "Correction");
        finance.reversePayment(context, payment, "Correction");
        assertThat(jdbc.queryForObject("SELECT allocated_amount FROM finance_obligation WHERE tenant_id = ? AND id = ?",
                BigDecimal.class, tenant.toString(), obligation.toString())).isEqualByComparingTo("0");
    }
}
