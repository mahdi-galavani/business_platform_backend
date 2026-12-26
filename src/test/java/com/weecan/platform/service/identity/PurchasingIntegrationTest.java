package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weecan.platform.service.purchasing.PurchasingService;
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
class PurchasingIntegrationTest {
    @Autowired PurchasingService purchasing;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
    }

    @Test
    void partialReceiptIsIdempotentAndInvoiceLimitsReturns() {
        UUID tenant = UUID.randomUUID(), actor = UUID.randomUUID(), role = UUID.randomUUID();
        UUID product = UUID.randomUUID(), warehouse = UUID.randomUUID(), location = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'Purchasing test', 'ACTIVE')", tenant.toString());
        jdbc.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')",
                actor.toString(), "purchasing-" + actor);
        jdbc.update("INSERT INTO tenant_membership(tenant_id, user_id, active) VALUES (?, ?, TRUE)", tenant.toString(), actor.toString());
        jdbc.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'purchasing-test')", tenant.toString(), role.toString());
        jdbc.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), actor.toString(), role.toString());
        jdbc.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, 'purchasing.manage', 'ALL')",
                tenant.toString(), role.toString());
        jdbc.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, 'purchasing', TRUE)", tenant.toString());
        jdbc.update("""
                INSERT INTO catalog_product(tenant_id, id, sku, name, unit_name, price, currency)
                VALUES (?, ?, 'TEST', 'Test product', 'unit', 10, 'IRR')
                """, tenant.toString(), product.toString());
        jdbc.update("INSERT INTO inventory_warehouse(tenant_id, id, name) VALUES (?, ?, 'Warehouse')", tenant.toString(), warehouse.toString());
        jdbc.update("INSERT INTO inventory_location(tenant_id, warehouse_id, id, name) VALUES (?, ?, ?, 'Location')",
                tenant.toString(), warehouse.toString(), location.toString());
        var context = new TenantContext(tenant, actor);
        UUID supplier = purchasing.supplier(context, null, new PurchasingService.SupplierInput(null, "Supplier", "30 days", true));
        UUID order = purchasing.order(context, new PurchasingService.OrderInput(supplier, null, "IRR",
                List.of(new PurchasingService.OrderLine(product, new BigDecimal("10"), new BigDecimal("5.00")))));
        purchasing.transition(context, order, true);
        var receiptInput = new PurchasingService.ReceiptInput(UUID.randomUUID(), warehouse, location,
                List.of(new PurchasingService.Item(product, new BigDecimal("4"))));
        UUID receipt = purchasing.receive(context, order, receiptInput);
        assertThat(purchasing.receive(context, order, receiptInput)).isEqualTo(receipt);
        assertThat(jdbc.queryForObject("SELECT on_hand FROM inventory_balance WHERE tenant_id = ? AND product_id = ?",
                BigDecimal.class, tenant.toString(), product.toString())).isEqualByComparingTo("4");
        purchasing.invoice(context, order, new PurchasingService.InvoiceInput("INV-1", LocalDate.now(), BigDecimal.ZERO,
                List.of(new PurchasingService.InvoiceLine(product, new BigDecimal("3"), new BigDecimal("5.00")))));
        purchasing.returnGoods(context, receipt, new PurchasingService.ReturnInput(UUID.randomUUID(), product, BigDecimal.ONE, "Damaged"));
        assertThatThrownBy(() -> purchasing.returnGoods(context, receipt,
                new PurchasingService.ReturnInput(UUID.randomUUID(), product, BigDecimal.ONE, "Damaged")))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(jdbc.queryForObject("SELECT on_hand FROM inventory_balance WHERE tenant_id = ? AND product_id = ?",
                BigDecimal.class, tenant.toString(), product.toString())).isEqualByComparingTo("3");
    }
}
