package com.weecan.platform.web.controller;

import com.weecan.platform.service.catalog.PublicCatalogService;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Public, read-only products and course listings for a tenant with a public slug. */
@RestController
public class PublicCatalogController {
    private static final CacheControl PUBLIC_CACHE = CacheControl.maxAge(60, TimeUnit.SECONDS)
            .cachePublic().mustRevalidate();
    private final PublicCatalogService catalog;

    public PublicCatalogController(PublicCatalogService catalog) { this.catalog = catalog; }

    @GetMapping("/api/v1/public/{tenantSlug}/products")
    public ResponseEntity<List<PublicCatalogService.Product>> products(@PathVariable String tenantSlug) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.products(tenantSlug));
    }

    @GetMapping("/api/v1/public/{tenantSlug}/courses")
    public ResponseEntity<List<PublicCatalogService.Course>> courses(@PathVariable String tenantSlug) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.courses(tenantSlug));
    }
}
