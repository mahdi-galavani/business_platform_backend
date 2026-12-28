package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.commerce.OrderService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Self-service store actions are scoped to the authenticated tenant member. */
@RestController
@RequestMapping("/api/v1/tenant/portal/shop")
@PreAuthorize("isAuthenticated()")
public class CustomerShopController {
    private final OrderService orders;

    public CustomerShopController(OrderService orders) { this.orders = orders; }

    @GetMapping("/cart")
    public ResponseEntity<List<Map<String, Object>>> cart(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.customerCart(context));
    }

    @PutMapping("/cart/{product}")
    public ResponseEntity<Void> cartItem(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID product, @RequestBody Quantity input) {
        orders.customerCartItem(context, product, input == null ? null : input.quantity());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/checkout")
    public ResponseEntity<Map<String, UUID>> checkout(@AuthenticationPrincipal TenantContext context,
            @RequestBody OrderService.CustomerCheckout input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("id", orders.customerCheckout(context, input)));
    }

    @GetMapping("/orders")
    public ResponseEntity<List<Map<String, Object>>> orders(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.customerOrders(context));
    }

    @GetMapping("/orders/{id}/lines")
    public ResponseEntity<List<Map<String, Object>>> lines(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.lines(context, id));
    }

    public record Quantity(BigDecimal quantity) { }
}
