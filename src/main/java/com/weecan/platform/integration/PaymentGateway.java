package com.weecan.platform.integration;

import java.math.BigDecimal;
import java.util.UUID;

public interface PaymentGateway {
    PaymentResult verify(UUID tenantId, String reference, BigDecimal amount);

    record PaymentResult(boolean verified, boolean simulated) {}
}
