package com.weecan.platform.service.identity;

import com.weecan.platform.config.IdentityConfiguration;


import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IdentityConfigurationTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(IdentityConfiguration.class);

    @Test
    void identityIsDisabledByDefault() {
        contextRunner.run(context -> assertThat(context).doesNotHaveBean(AuthenticationService.class));
    }

    @Test
    void enabledIdentityUsesExplicitSeparateCredentials() {
        contextRunner.withPropertyValues("platform.identity.enabled=true",
                "IDENTITY_DATABASE_URL=jdbc:mysql://localhost/isolated", "IDENTITY_DATABASE_USERNAME=test",
                "IDENTITY_DATABASE_PASSWORD=synthetic").run(context -> assertThat(context).hasSingleBean(AuthenticationService.class));
    }

    @Test
    void enabledIdentityWithoutCredentialsFailsClosed() {
        contextRunner.withPropertyValues("platform.identity.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }
}
