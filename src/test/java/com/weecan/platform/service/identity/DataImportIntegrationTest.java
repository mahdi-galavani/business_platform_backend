package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weecan.platform.service.importing.DataImportService;
import java.nio.charset.StandardCharsets;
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
class DataImportIntegrationTest {
    @Autowired DataImportService imports;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
    }

    @Test
    void validatesBeforeCommitAndDoesNotDuplicateCommittedProducts() {
        UUID tenant = UUID.randomUUID(), actor = UUID.randomUUID(), role = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'Import test', 'ACTIVE')", tenant.toString());
        jdbc.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')", actor.toString(), "import-" + actor);
        jdbc.update("INSERT INTO tenant_membership(tenant_id, user_id, active) VALUES (?, ?, TRUE)", tenant.toString(), actor.toString());
        jdbc.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'import-test')", tenant.toString(), role.toString());
        jdbc.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), actor.toString(), role.toString());
        for (String module : new String[]{"data-import", "commerce"}) {
            jdbc.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, ?, TRUE)", tenant.toString(), module);
            jdbc.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, ?, 'ALL')",
                    tenant.toString(), role.toString(), module + ".manage");
        }
        var context = new TenantContext(tenant, actor);
        String header = "sku,name,unit,price,discount,currency\n";
        var bad = imports.preview(context, "PRODUCTS", "CSV", (header + "A,One,unit,10,0,IRR\nA,Two,unit,10,0,IRR\n").getBytes(StandardCharsets.UTF_8));
        assertThat(bad.status()).isEqualTo("INVALID");
        assertThat(bad.errorCount()).isEqualTo(2);
        assertThatThrownBy(() -> imports.commit(context, bad.id())).isInstanceOf(ResponseStatusException.class);
        var good = imports.preview(context, "PRODUCTS", "CSV", (header + "A,One,unit,10,0,IRR\n").getBytes(StandardCharsets.UTF_8));
        assertThat(imports.commit(context, good.id()).status()).isEqualTo("COMMITTED");
        assertThat(imports.commit(context, good.id()).status()).isEqualTo("COMMITTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM catalog_product WHERE tenant_id = ?", Integer.class, tenant.toString())).isEqualTo(1);
    }
}
