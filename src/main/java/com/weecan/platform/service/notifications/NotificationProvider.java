package com.weecan.platform.service.notifications;

import java.util.UUID;

/** قرارداد ارائه‌دهنده اعلان را برای کانال‌های مختلف تعریف می‌کند. */
public interface NotificationProvider {
    String key();
    boolean supports(String channel);
    Delivery send(UUID tenantId, UUID messageId, String channel, String recipient, String body);

    record Delivery(boolean accepted, boolean simulated, boolean retryable, String reference, String code) { }
}
