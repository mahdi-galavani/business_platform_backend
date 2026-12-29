package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.storefront.StorefrontDtos.Order;
import com.weecan.platform.service.storefront.StorefrontDtos.TransitionInput;
import com.weecan.platform.service.storefront.StorefrontOrderService;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tenant staff operations on storefront orders (payment approval, fulfilment, returns). */
@RestController
@RequestMapping("/api/v1/tenant/storefront/orders")
@PreAuthorize("hasRole('commerce.manage')")
public class StorefrontAdminController {
    private static final CacheControl NO_STORE = CacheControl.noStore();
    private final StorefrontOrderService orders;

    public StorefrontAdminController(StorefrontOrderService orders) {
        this.orders = orders;
    }

    @GetMapping
    public ResponseEntity<List<Order>> list(@AuthenticationPrincipal TenantContext context,
            @RequestParam(name = "status", required = false) String status) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.adminListOrders(context, status));
    }

    @GetMapping("/{orderCode}")
    public ResponseEntity<Order> get(@AuthenticationPrincipal TenantContext context, @PathVariable String orderCode) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.adminGetOrder(context, orderCode));
    }

    @PostMapping("/{orderCode}/transition")
    public ResponseEntity<Order> transition(@AuthenticationPrincipal TenantContext context,
            @PathVariable String orderCode, @RequestBody TransitionInput input) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.adminTransition(context, orderCode, input));
    }
}
