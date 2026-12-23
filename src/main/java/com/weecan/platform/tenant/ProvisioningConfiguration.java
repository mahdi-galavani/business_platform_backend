package com.weecan.platform.tenant;

import com.weecan.platform.audit.AuditWriter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "platform.provisioning.enabled", havingValue = "true")
class ProvisioningConfiguration {
    @Bean
    TenantProvisioningService tenantProvisioningService(Environment environment) {
        String url = required(environment, "PROVISIONING_DATABASE_URL");
        String username = required(environment, "PROVISIONING_DATABASE_USERNAME");
        String password = required(environment, "PROVISIONING_DATABASE_PASSWORD");
        var source = new DriverManagerDataSource(url, username, password);
        var jdbc = new JdbcTemplate(source);
        return new TenantProvisioningService(jdbc, new AuditWriter(jdbc), new DataSourceTransactionManager(source));
    }

    private static String required(Environment environment, String property) {
        String value = environment.getRequiredProperty(property);
        if (value.isBlank()) {
            throw new IllegalStateException(property + " must not be blank");
        }
        return value;
    }
}
