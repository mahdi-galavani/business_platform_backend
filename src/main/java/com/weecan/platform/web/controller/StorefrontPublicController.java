package com.weecan.platform.web.controller;

import com.weecan.platform.service.storefront.StorefrontCatalogService;
import com.weecan.platform.service.storefront.StorefrontDtos.Article;
import com.weecan.platform.service.storefront.StorefrontDtos.Course;
import com.weecan.platform.service.storefront.StorefrontDtos.PaymentMethod;
import com.weecan.platform.service.storefront.StorefrontDtos.Product;
import com.weecan.platform.service.storefront.StorefrontDtos.ProductReview;
import com.weecan.platform.service.storefront.StorefrontDtos.PublicTrack;
import com.weecan.platform.service.storefront.StorefrontDtos.ReviewInput;
import com.weecan.platform.service.storefront.StorefrontDtos.ShippingMethod;
import com.weecan.platform.service.storefront.StorefrontDtos.Testimonial;
import com.weecan.platform.service.storefront.StorefrontOrderService;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Anonymous storefront endpoints: product detail, reviews, editorial content, methods and public tracking. */
@RestController
public class StorefrontPublicController {
    private static final CacheControl PUBLIC_CACHE = CacheControl.maxAge(30, TimeUnit.SECONDS)
            .cachePublic().mustRevalidate();
    private static final CacheControl NO_STORE = CacheControl.noStore();

    private final StorefrontCatalogService catalog;
    private final StorefrontOrderService orders;

    public StorefrontPublicController(StorefrontCatalogService catalog, StorefrontOrderService orders) {
        this.catalog = catalog;
        this.orders = orders;
    }

    @GetMapping("/api/v1/public/{tenantSlug}/products/{productId}")
    public ResponseEntity<Product> product(@PathVariable String tenantSlug, @PathVariable String productId) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.product(tenantSlug, productId));
    }

    @GetMapping("/api/v1/public/{tenantSlug}/products/{productId}/reviews")
    public ResponseEntity<List<ProductReview>> reviews(@PathVariable String tenantSlug, @PathVariable String productId) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(catalog.reviews(tenantSlug, productId));
    }

    @PostMapping("/api/v1/public/{tenantSlug}/products/{productId}/reviews")
    public ResponseEntity<ProductReview> addReview(@PathVariable String tenantSlug, @PathVariable String productId,
            @RequestBody ReviewInput input) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(NO_STORE)
                .body(catalog.addReview(tenantSlug, productId, input));
    }

    @GetMapping("/api/v1/public/{tenantSlug}/courses/{courseId}")
    public ResponseEntity<Course> course(@PathVariable String tenantSlug, @PathVariable String courseId) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.course(tenantSlug, courseId));
    }

    @GetMapping("/api/v1/public/{tenantSlug}/articles")
    public ResponseEntity<List<Article>> articles(@PathVariable String tenantSlug) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.articles(tenantSlug));
    }

    @GetMapping("/api/v1/public/{tenantSlug}/testimonials")
    public ResponseEntity<List<Testimonial>> testimonials(@PathVariable String tenantSlug) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.testimonials(tenantSlug));
    }

    @GetMapping("/api/v1/public/shipping/methods")
    public ResponseEntity<List<ShippingMethod>> shippingMethods(
            @RequestParam(name = "slug", required = false) String slug,
            @RequestHeader(name = "X-Site-Slug", required = false) String headerSlug) {
        String tenantId = catalog.defaultTenantId(slugHint(slug, headerSlug));
        catalog.requireModule(tenantId, StorefrontCatalogService.MODULE_COMMERCE);
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.shippingMethods(tenantId));
    }

    @GetMapping("/api/v1/public/payments/methods")
    public ResponseEntity<List<PaymentMethod>> paymentMethods(
            @RequestParam(name = "slug", required = false) String slug,
            @RequestHeader(name = "X-Site-Slug", required = false) String headerSlug) {
        String tenantId = catalog.defaultTenantId(slugHint(slug, headerSlug));
        catalog.requireModule(tenantId, StorefrontCatalogService.MODULE_COMMERCE);
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(catalog.paymentMethods(tenantId));
    }

    @GetMapping("/api/v1/public/orders/track/{orderCode}")
    public ResponseEntity<PublicTrack> track(@PathVariable String orderCode,
            @RequestParam(name = "slug", required = false) String slug,
            @RequestHeader(name = "X-Site-Slug", required = false) String headerSlug) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.trackOrder(slugHint(slug, headerSlug), orderCode));
    }

    private static String slugHint(String slug, String headerSlug) {
        return slug != null && !slug.isBlank() ? slug : headerSlug;
    }
}
