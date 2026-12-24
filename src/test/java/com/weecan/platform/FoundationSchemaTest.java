package com.weecan.platform;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class FoundationSchemaTest {
    @Test
    void schemaRejectsRoleAssignmentAcrossTenants() throws Exception {
        var url = System.getenv("MYSQL_TEST_URL");
        var username = System.getenv("MYSQL_TEST_USERNAME");
        var password = System.getenv("MYSQL_TEST_PASSWORD");
        Assumptions.assumeTrue(url != null && username != null && password != null,
                "Set MYSQL_TEST_* to an isolated disposable MySQL database");
        TestSchema.apply(new org.springframework.jdbc.datasource.DriverManagerDataSource(url, username, password));
        try (var connection = DriverManager.getConnection(url, username, password); var statement = connection.createStatement()) {
                try (var cmsSchema = connection.prepareStatement("""
                        SELECT COUNT(*) FROM information_schema.tables
                        WHERE table_schema = DATABASE() AND table_name = 'cms_page'
                        """)) {
                    try (var result = cmsSchema.executeQuery()) {
                        assertThat(result.next()).isTrue();
                        assertThat(result.getInt(1)).isEqualTo(1);
                    }
                }
                var firstTenant = UUID.randomUUID();
                var secondTenant = UUID.randomUUID();
                var user = UUID.randomUUID();
                var role = UUID.randomUUID();
                var localRole = UUID.randomUUID();
                statement.execute("INSERT INTO tenant(id, name, status) VALUES ('" + firstTenant + "', 'first', 'ACTIVE'), ('" + secondTenant + "', 'second', 'ACTIVE')");
                statement.execute("INSERT INTO app_user(id, username, password_hash) VALUES ('" + user + "', 'synthetic-" + user + "', 'not-a-real-hash')");
                statement.execute("INSERT INTO tenant_membership(tenant_id, user_id) VALUES ('" + firstTenant + "', '" + user + "')");
                statement.execute("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES ('" + secondTenant + "', '" + role + "', 'test')");
                statement.execute("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES ('" + firstTenant + "', '" + localRole + "', 'local')");
                assertThat(statement.executeUpdate("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES ('" + firstTenant + "', '" + user + "', '" + localRole + "')")).isEqualTo(1);
                assertThatThrownBy(() -> statement.execute("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES ('" + firstTenant + "', '" + user + "', '" + role + "')"))
                        .isInstanceOfSatisfying(SQLException.class, exception -> assertThat(exception.getErrorCode()).isEqualTo(1452));
        }
    }
}
