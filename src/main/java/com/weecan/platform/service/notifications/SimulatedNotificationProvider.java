package com.weecan.platform.service.notifications;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** ارسال آزمایشی اعلان را بدون ارتباط با سرویس بیرونی شبیه‌سازی می‌کند. */
@Component
@Profile({"dev", "staging"})
public class SimulatedNotificationProvider implements NotificationProvider {
    @Override public String key() { return "mock"; }
    @Override public boolean supports(String channel) { return "SMS".equals(channel) || "EMAIL".equals(channel); }
    @Override public Delivery send(UUID tenantId, UUID messageId, String channel, String recipient, String body) {
        return new Delivery(true, true, false, "simulated-" + messageId, "SIMULATED");
    }
}
