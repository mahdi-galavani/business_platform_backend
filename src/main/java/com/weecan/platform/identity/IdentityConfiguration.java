package com.weecan.platform.identity;

import com.weecan.platform.audit.SecurityAuditWriter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
public class IdentityConfiguration {
    @Bean
    AuthenticationService authenticationService(Environment environment) {
        String url = required(environment, "IDENTITY_DATABASE_URL");
        String username = required(environment, "IDENTITY_DATABASE_USERNAME");
        String password = required(environment, "IDENTITY_DATABASE_PASSWORD");
        var source = new DriverManagerDataSource(url, username, password);
        var jdbc = new JdbcTemplate(source);
        var mfa = new TotpMfaService(jdbc, environment.getProperty("platform.identity.mfa-encryption-key"));
        return new AuthenticationService(jdbc, new SecurityAuditWriter(jdbc),
                new DataSourceTransactionManager(source), mfa);
    }

    private static String required(Environment environment, String name) {
        String value = environment.getRequiredProperty(name);
        if (value.isBlank()) {
            throw new IllegalStateException(name + " must not be blank");
        }
        return value;
    }
}
