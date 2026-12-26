package com.weecan.platform.integration;

import java.util.UUID;

public interface NotificationGateway {
    NotificationResult send(UUID tenantId, String recipient, String message);

    record NotificationResult(boolean accepted, boolean simulated) {}
}
