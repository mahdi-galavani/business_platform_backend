package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import static org.assertj.core.api.Assertions.assertThat;

import com.weecan.platform.service.commerce.InventoryService;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class InventoryReservationIntegrationTest {
    @Autowired InventoryService inventory;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
    }

    @Test
    void onlyOneReservationCanClaimTheLastUnit() throws Exception {
        UUID tenant = UUID.randomUUID(), product = UUID.randomUUID(), warehouse = UUID.randomUUID(), location = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'Stock test', 'ACTIVE')", tenant.toString());
        jdbc.update("""
                INSERT INTO catalog_product(tenant_id, id, sku, name, unit_name, price, currency)
                VALUES (?, ?, 'TEST', 'Test product', 'unit', 10, 'IRR')
                """, tenant.toString(), product.toString());
        jdbc.update("INSERT INTO inventory_warehouse(tenant_id, id, name) VALUES (?, ?, 'Warehouse')",
                tenant.toString(), warehouse.toString());
        jdbc.update("INSERT INTO inventory_location(tenant_id, warehouse_id, id, name) VALUES (?, ?, ?, 'Location')",
                tenant.toString(), warehouse.toString(), location.toString());
        jdbc.update("""
                INSERT INTO inventory_balance(tenant_id, warehouse_id, location_id, product_id, on_hand)
                VALUES (?, ?, ?, ?, 1)
                """, tenant.toString(), warehouse.toString(), location.toString(), product.toString());
        var context = new TenantContext(tenant, UUID.randomUUID());
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> reserve(start, context, warehouse, location, product));
            var second = pool.submit(() -> reserve(start, context, warehouse, location, product));
            start.countDown();
            assertThat(first.get() + second.get()).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("SELECT reserved FROM inventory_balance WHERE tenant_id = ? AND product_id = ?",
                BigDecimal.class, tenant.toString(), product.toString())).isEqualByComparingTo("1");
    }

    private int reserve(CountDownLatch start, TenantContext context, UUID warehouse, UUID location, UUID product)
            throws InterruptedException {
        start.await();
        var transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        try {
            transaction.executeWithoutResult(status -> inventory.hold(context, "ORDER", UUID.randomUUID(),
                    warehouse, location, Map.of(product, BigDecimal.ONE)));
            return 1;
        } catch (ResponseStatusException insufficient) {
            assertThat(insufficient.getStatusCode().value()).isEqualTo(409);
            return 0;
        }
    }
}
