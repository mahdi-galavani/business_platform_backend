package com.weecan.platform.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MockGatewayConfigurationTest {
    private final MockGatewayConfiguration configuration = new MockGatewayConfiguration();

    @Test
    void paymentSimulationNeverAssertsRealPaymentSuccess() {
        var result = configuration.mockPaymentGateway().verify(UUID.randomUUID(), "test-reference", BigDecimal.TEN);
        assertThat(result.simulated()).isTrue();
        assertThat(result.verified()).isFalse();
    }

    @Test
    void notificationSimulationNeverClaimsDelivery() {
        var result = configuration.mockNotificationGateway().send(UUID.randomUUID(), "test-recipient", "test-message");
        assertThat(result.simulated()).isTrue();
        assertThat(result.accepted()).isFalse();
    }
}
