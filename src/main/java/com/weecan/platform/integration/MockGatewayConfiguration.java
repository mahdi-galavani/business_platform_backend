package com.weecan.platform.integration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile({"dev", "staging"})
public class MockGatewayConfiguration {
    @Bean
    PaymentGateway mockPaymentGateway() {
        return (tenantId, reference, amount) -> new PaymentGateway.PaymentResult(false, true);
    }

    @Bean
    NotificationGateway mockNotificationGateway() {
        return (tenantId, recipient, message) -> new NotificationGateway.NotificationResult(false, true);
    }
}
