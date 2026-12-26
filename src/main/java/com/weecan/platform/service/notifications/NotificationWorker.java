package com.weecan.platform.service.notifications;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** صف اعلان را پردازش و نتیجه را از ارائه‌دهنده دریافت می‌کند. */
@Component
@ConditionalOnProperty(name = "platform.notifications.worker-enabled", havingValue = "true", matchIfMissing = true)
public class NotificationWorker {
    private final NotificationQueue queue;
    private final List<NotificationProvider> providers;

    public NotificationWorker(NotificationQueue queue, List<NotificationProvider> providers) {
        this.queue = queue;
        this.providers = providers;
    }

    @Scheduled(fixedDelayString = "${platform.notifications.poll-delay-ms:10000}")
    public void process() {
        for (int i = 0; i < 50; i++) {
            NotificationQueue.Claim claim = queue.claim();
            if (claim == null) return;
            NotificationProvider.Delivery result;
            try {
                var provider = providers.stream().filter(p -> p.key().equals(claim.provider()) && p.supports(claim.channel())).findFirst();
                result = provider.isEmpty() ? new NotificationProvider.Delivery(false, false, false, null, "PROVIDER_UNAVAILABLE")
                        : provider.get().send(claim.tenantId(), claim.messageId(), claim.channel(), claim.recipient(), claim.body());
                if (result == null) result = new NotificationProvider.Delivery(false, false, true, null, "EMPTY_RESULT");
            } catch (RuntimeException failure) {
                result = new NotificationProvider.Delivery(false, false, true, null, "PROVIDER_ERROR");
            }
            queue.finish(claim, result);
        }
    }
}
