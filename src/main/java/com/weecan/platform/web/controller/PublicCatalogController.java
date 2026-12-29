package com.weecan.platform.web.controller;

import com.weecan.platform.service.storefront.StorefrontCatalogService;
import com.weecan.platform.service.storefront.StorefrontDtos.Course;
import com.weecan.platform.service.storefront.StorefrontDtos.Product;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public, read-only storefront product and course listings for a tenant with a public slug. */
@RestController
public class PublicCatalogController {
    private static final CacheControl PUBLIC_CACHE = CacheControl.maxAge(30, TimeUnit.SECONDS)
            .cachePublic().mustRevalidate();
    private final StorefrontCatalogService catalog;

    public PublicCatalogController(StorefrontCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/api/v1/public/{tenantSlug}/products")
    public ResponseEntity<List<Product>> products(@PathVariable String tenantSlug,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "inStock", required = false) Boolean inStock) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE)
                .body(catalog.products(tenantSlug, category, query, inStock));
    }

    @GetMapping("/api/v1/public/{tenantSlug}/courses")
    public ResponseEntity<List<Course>> courses(@PathVariable String tenantSlug) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.courses(tenantSlug));
    }
}
