package com.weecan.platform.config;

import com.weecan.platform.service.identity.AuthService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
public class IdentityConfiguration {

    @Bean(name = "identityDataSource")
    DataSource identityDataSource(Environment environment) {
        String url = required(environment, "IDENTITY_DATABASE_URL", "spring.datasource.url");
        String username = required(environment, "IDENTITY_DATABASE_USERNAME", "spring.datasource.username");
        String password = required(environment, "IDENTITY_DATABASE_PASSWORD", "spring.datasource.password");
        return new DriverManagerDataSource(url, username, password);
    }

    @Bean(name = "identityTransactionManager")
    PlatformTransactionManager identityTransactionManager(@Qualifier("identityDataSource") DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean
    AuthService authService(
            @Qualifier("identityDataSource") DataSource dataSource,
            @Qualifier("identityTransactionManager") PlatformTransactionManager transactionManager) {
        return new AuthService(new JdbcTemplate(dataSource), transactionManager);
    }

    private static String required(Environment environment, String name, String fallbackName) {
        String value = environment.getProperty(name, environment.getProperty(fallbackName));
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be configured");
        }
        return value;
    }
}
