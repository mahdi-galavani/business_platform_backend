package com.weecan.platform.config;

import com.weecan.platform.dao.identity.IdentityQueries;
import com.weecan.platform.service.identity.AuthenticationService;
import com.weecan.platform.service.identity.IdentityUserDetailsService;
import com.weecan.platform.service.identity.TotpMfaService;


import com.weecan.platform.service.audit.SecurityAuditWriter;
import com.weecan.platform.config.PersistenceUnitFactory;
import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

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

    @Bean(name = "identityEntityManagerFactory")
    LocalContainerEntityManagerFactoryBean identityEntityManagerFactory(
            @Qualifier("identityDataSource") DataSource dataSource) {
        return PersistenceUnitFactory.create(dataSource, "identity",
                "com.weecan.platform.model.identity", "com.weecan.platform.model.tenant",
                "com.weecan.platform.model.audit");
    }

    @Bean(name = "identityTransactionManager")
    PlatformTransactionManager identityTransactionManager(
            @Qualifier("identityEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    @Bean
    PasswordEncoder identityPasswordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService identityUserDetailsService(
            @Qualifier("identityEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
        var entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
        return new IdentityUserDetailsService(new IdentityQueries(entityManager));
    }

    @Bean
    AuthenticationManager identityAuthenticationManager(UserDetailsService identityUserDetailsService,
            PasswordEncoder identityPasswordEncoder) {
        var provider = new DaoAuthenticationProvider(identityUserDetailsService);
        provider.setPasswordEncoder(identityPasswordEncoder);
        return new ProviderManager(provider);
    }

    @Bean
    AuthenticationService authenticationService(
            @Qualifier("identityEntityManagerFactory") EntityManagerFactory entityManagerFactory,
            @Qualifier("identityTransactionManager") PlatformTransactionManager transactionManager,
            Environment environment, AuthenticationManager identityAuthenticationManager,
            PasswordEncoder identityPasswordEncoder) {
        var entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
        var queries = new IdentityQueries(entityManager);
        var mfa = new TotpMfaService(queries, environment.getProperty("platform.identity.mfa-encryption-key"),
                transactionManager);
        boolean localAdminMfaBypass = environment.acceptsProfiles(Profiles.of("local", "dev"));
        return new AuthenticationService(queries, new SecurityAuditWriter(entityManager), transactionManager, mfa,
                localAdminMfaBypass, identityAuthenticationManager, identityPasswordEncoder);
    }

    private static String required(Environment environment, String name, String fallbackName) {
        String value = environment.getProperty(name, environment.getProperty(fallbackName));
        if (value == null) {
            throw new IllegalStateException(name + " must be configured");
        }
        if (value.isBlank()) {
            throw new IllegalStateException(name + " must not be blank");
        }
        return value;
    }
}
