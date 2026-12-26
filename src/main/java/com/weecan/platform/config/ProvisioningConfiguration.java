package com.weecan.platform.config;

import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.tenant.TenantProvisioningService;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "platform.provisioning.enabled", havingValue = "true")
class ProvisioningConfiguration {
    @Bean(name = "provisioningDataSource")
    DataSource provisioningDataSource(Environment environment) {
        String url = required(environment, "PROVISIONING_DATABASE_URL");
        String username = required(environment, "PROVISIONING_DATABASE_USERNAME");
        String password = required(environment, "PROVISIONING_DATABASE_PASSWORD");
        return new DriverManagerDataSource(url, username, password);
    }

    @Bean(name = "provisioningEntityManagerFactory")
    LocalContainerEntityManagerFactoryBean provisioningEntityManagerFactory(
            @Qualifier("provisioningDataSource") DataSource dataSource) {
        return PersistenceUnitFactory.create(dataSource, "provisioning",
                "com.weecan.platform.model.tenant", "com.weecan.platform.model.identity",
                "com.weecan.platform.model.audit");
    }

    @Bean(name = "provisioningTransactionManager")
    PlatformTransactionManager provisioningTransactionManager(
            @Qualifier("provisioningEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    @Bean
    TenantProvisioningService tenantProvisioningService(
            @Qualifier("provisioningEntityManagerFactory") EntityManagerFactory entityManagerFactory,
            @Qualifier("provisioningTransactionManager") PlatformTransactionManager transactionManager) {
        var entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
        return new TenantProvisioningService(entityManager, new AuditWriter(entityManager), transactionManager);
    }

    private static String required(Environment environment, String property) {
        String value = environment.getRequiredProperty(property);
        if (value.isBlank()) {
            throw new IllegalStateException(property + " must not be blank");
        }
        return value;
    }
}
