package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.commerce.InventoryService;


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

/** مسیرهای کاتالوگ و عملیات انبار سازمان را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/commerce")
public class InventoryController {
    private final InventoryService inventory;
    public InventoryController(InventoryService inventory) { this.inventory = inventory; }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.read')")
    @GetMapping("/{resource}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(inventory.list(context, resource));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.manage')")
    @PostMapping("/categories")
    public Map<String, UUID> category(@AuthenticationPrincipal TenantContext context, @RequestBody Name input) {
        return Map.of("id", inventory.category(context, input.name()));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.manage')")
    @PostMapping("/products")
    public Map<String, UUID> product(@AuthenticationPrincipal TenantContext context,
            @RequestBody InventoryService.ProductInput input) {
        return Map.of("id", inventory.product(context, null, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.manage')")
    @PutMapping("/products/{id}")
    public Map<String, UUID> updateProduct(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody InventoryService.ProductInput input) {
        return Map.of("id", inventory.product(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.manage')")
    @PostMapping("/warehouses")
    public Map<String, UUID> warehouse(@AuthenticationPrincipal TenantContext context, @RequestBody Name input) {
        return Map.of("id", inventory.warehouse(context, input.name()));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.manage')")
    @PostMapping("/warehouses/{id}/locations")
    public Map<String, UUID> location(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody Name input) {
        return Map.of("id", inventory.location(context, id, input.name()));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.manage')")
    @PutMapping("/minimum")
    public ResponseEntity<Void> minimum(@AuthenticationPrincipal TenantContext context, @RequestBody Minimum input) {
        inventory.minimum(context, input.key(), input.quantity());
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.manage')")
    @PostMapping("/movements")
    public ResponseEntity<Void> move(@AuthenticationPrincipal TenantContext context,
            @RequestBody InventoryService.MoveInput input) {
        inventory.move(context, input);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'inventory.manage')")
    @PostMapping("/transfers")
    public ResponseEntity<Void> transfer(@AuthenticationPrincipal TenantContext context,
            @RequestBody InventoryService.TransferInput input) {
        inventory.transfer(context, input);
        return ResponseEntity.noContent().build();
    }

    public record Name(String name) { }
    public record Minimum(InventoryService.StockKey key, BigDecimal quantity) { }
}
