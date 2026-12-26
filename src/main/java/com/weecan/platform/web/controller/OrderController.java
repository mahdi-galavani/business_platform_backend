package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.commerce.OrderService;


import com.weecan.platform.model.identity.TenantContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** مسیرهای سبد، سفارش و مرجوعی فروشگاه را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/shop")
public class OrderController {
    private final OrderService orders;
    public OrderController(OrderService orders) { this.orders = orders; }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.read')")
    @GetMapping("/cart")
    public ResponseEntity<List<Map<String, Object>>> cart(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.cart(context));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.manage')")
    @PutMapping("/cart/{product}")
    public ResponseEntity<Void> cartItem(@AuthenticationPrincipal TenantContext context, @PathVariable UUID product,
            @RequestBody Quantity input) {
        orders.cartItem(context, product, input.quantity());
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.manage')")
    @PostMapping("/checkout")
    public Map<String, UUID> checkout(@AuthenticationPrincipal TenantContext context, @RequestBody OrderService.Checkout input) {
        return Map.of("id", orders.checkout(context, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.read')")
    @GetMapping("/orders")
    public ResponseEntity<List<Map<String, Object>>> orders(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.orders(context));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.read')")
    @GetMapping("/orders/{id}/lines")
    public ResponseEntity<List<Map<String, Object>>> lines(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.lines(context, id));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.read')")
    @GetMapping("/orders/{id}/events")
    public ResponseEntity<List<Map<String, Object>>> events(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.events(context, id));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.manage')")
    @PostMapping("/orders/{id}/fulfill")
    public ResponseEntity<Void> fulfill(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        orders.transition(context, id, true);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.manage')")
    @PostMapping("/orders/{id}/cancel")
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        orders.transition(context, id, false);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'commerce.manage')")
    @PostMapping("/orders/{id}/returns")
    public ResponseEntity<Void> returnItem(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody OrderService.ReturnInput input) {
        orders.returnItem(context, id, input);
        return ResponseEntity.noContent().build();
    }

    public record Quantity(BigDecimal quantity) { }
}
