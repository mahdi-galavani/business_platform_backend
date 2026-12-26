package com.weecan.platform.service.tenant;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** One-shot offline provisioning entry point, enabled only by explicit operator configuration. */
@Component
@ConditionalOnProperty(name = "platform.provisioning.enabled", havingValue = "true")
final class TenantProvisioningRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(TenantProvisioningRunner.class);
    private final TenantProvisioningService provisioning;
    private final Environment environment;
    private final ConfigurableApplicationContext context;

    TenantProvisioningRunner(TenantProvisioningService provisioning, Environment environment,
            ConfigurableApplicationContext context) {
        this.provisioning = provisioning;
        this.environment = environment;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!"CREATE_TENANT".equals(environment.getProperty("PLATFORM_PROVISIONING_CONFIRMATION"))) {
            throw new IllegalStateException("Explicit provisioning confirmation is required");
        }
        var request = new TenantProvisioningService.ProvisioningRequest(
                required("PLATFORM_TENANT_NAME"), environment.getProperty("PLATFORM_TENANT_LEGAL_NAME"),
                environment.getProperty("PLATFORM_TENANT_SLUG"), required("PLATFORM_TENANT_LOCALE"),
                required("PLATFORM_TENANT_TIME_ZONE"), required("PLATFORM_TENANT_CURRENCY"),
                required("PLATFORM_INITIAL_ADMIN_USERNAME"), required("PLATFORM_INITIAL_ADMIN_PASSWORD"));
        UUID tenantId = provisioning.provision(request, UUID.randomUUID());
        log.info("Provisioned tenant {}", tenantId);
        SpringApplication.exit(context, () -> 0);
    }

    private String required(String property) {
        String value = environment.getProperty(property);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(property + " must be provided for one-shot provisioning");
        }
        return value;
    }
}
