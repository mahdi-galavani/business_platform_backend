package com.weecan.platform.service.identity;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** به‌صورت زمان‌بندی‌شده نشست‌های منقضی و شمارنده‌های قدیمی محدودسازی ورود را پاک‌سازی می‌کند. */
@Component
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
public class IdentityMaintenanceJob {
    private final AuthenticationService authentication;

    public IdentityMaintenanceJob(AuthenticationService authentication) {
        this.authentication = authentication;
    }

    @Scheduled(cron = "0 17 2 * * *", zone = "UTC")
    @SchedulerLock(name = "identityMaintenance", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    public void cleanupExpiredState() {
        authentication.cleanupExpiredState();
    }
}
