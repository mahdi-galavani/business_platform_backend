package com.weecan.platform.service.cms;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class CmsPublicPageCacheTest {
    @Test
    void cacheIsTenantScopedAndCanBeEvictedForOneTenant() {
        var cache = new CmsPublicPageCache(Clock.fixed(Instant.parse("2026-12-24T00:00:00Z"), ZoneOffset.UTC));
        var firstTenant = new CmsService.PublicPage("about", "First", null, "body", null, null,
                Instant.parse("2026-12-24T00:00:00Z"));
        var secondTenant = new CmsService.PublicPage("about", "Second", null, "body", null, null,
                Instant.parse("2026-12-24T00:00:00Z"));
        cache.put("tenant-a", "about", firstTenant);
        cache.put("tenant-b", "about", secondTenant);

        assertThat(cache.get("tenant-a", "about")).contains(firstTenant);
        assertThat(cache.get("tenant-b", "about")).contains(secondTenant);
        cache.evictTenant("tenant-a");
        assertThat(cache.get("tenant-a", "about")).isEmpty();
        assertThat(cache.get("tenant-b", "about")).contains(secondTenant);
    }
}
