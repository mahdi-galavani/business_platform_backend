package com.weecan.platform.service.cms;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** کش محدود و کوتاه‌عمر صفحات منتشرشده با کلید دارای شناسه tenant. */
@Component
public class CmsPublicPageCache {
    private static final int MAX_ENTRIES = 2_000;
    private static final Duration TTL = Duration.ofSeconds(60);
    private final Clock clock;
    private final Map<String, CacheEntry> entries = new LinkedHashMap<>(128, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, CacheEntry> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    public CmsPublicPageCache() { this(Clock.systemUTC()); }

    CmsPublicPageCache(Clock clock) { this.clock = clock; }

    public synchronized Optional<CmsService.PublicPage> get(String tenantId, String pageSlug) {
        String key = key(tenantId, pageSlug);
        CacheEntry entry = entries.get(key);
        if (entry == null) return Optional.empty();
        if (entry.expiresAt().isBefore(clock.instant())) {
            entries.remove(key);
            return Optional.empty();
        }
        return Optional.of(entry.page());
    }

    public synchronized void put(String tenantId, String pageSlug, CmsService.PublicPage page) {
        entries.put(key(tenantId, pageSlug), new CacheEntry(page, clock.instant().plus(TTL)));
    }

    public synchronized void evictTenant(String tenantId) {
        String prefix = tenantId + ":";
        entries.keySet().removeIf(key -> key.startsWith(prefix));
    }

    private static String key(String tenantId, String slug) { return tenantId + ":" + slug; }
    private record CacheEntry(CmsService.PublicPage page, Instant expiresAt) { }
}
