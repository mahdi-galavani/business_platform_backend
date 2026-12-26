package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.purchasing.PurchasingService;


import com.weecan.platform.model.identity.TenantContext;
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

/** مسیرهای مدیریت تأمین‌کننده و اسناد خرید را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/purchasing")
public class PurchasingController {
    private final PurchasingService purchasing;
    public PurchasingController(PurchasingService purchasing) { this.purchasing = purchasing; }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.read')")
    @GetMapping("/{resource}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(purchasing.list(context, resource, null));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.read')")
    @GetMapping("/{resource}/{parent}")
    public ResponseEntity<List<Map<String, Object>>> children(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource, @PathVariable UUID parent) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(purchasing.list(context, resource, parent));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/suppliers")
    public Map<String, UUID> supplier(@AuthenticationPrincipal TenantContext context,
            @RequestBody PurchasingService.SupplierInput input) {
        return Map.of("id", purchasing.supplier(context, null, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PutMapping("/suppliers/{id}")
    public Map<String, UUID> updateSupplier(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody PurchasingService.SupplierInput input) {
        return Map.of("id", purchasing.supplier(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/requests")
    public Map<String, UUID> request(@AuthenticationPrincipal TenantContext context, @RequestBody PurchasingService.RequestInput input) {
        return Map.of("id", purchasing.request(context, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/requests/{id}/cancel")
    public ResponseEntity<Void> cancelRequest(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        purchasing.cancelRequest(context, id);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/orders")
    public Map<String, UUID> order(@AuthenticationPrincipal TenantContext context, @RequestBody PurchasingService.OrderInput input) {
        return Map.of("id", purchasing.order(context, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/orders/{id}/approve")
    public ResponseEntity<Void> approve(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        purchasing.transition(context, id, true);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/orders/{id}/cancel")
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        purchasing.transition(context, id, false);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/orders/{id}/receipts")
    public Map<String, UUID> receive(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody PurchasingService.ReceiptInput input) {
        return Map.of("id", purchasing.receive(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/receipts/{id}/returns")
    public Map<String, UUID> returnGoods(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody PurchasingService.ReturnInput input) {
        return Map.of("id", purchasing.returnGoods(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'purchasing.manage')")
    @PostMapping("/orders/{id}/invoices")
    public Map<String, UUID> invoice(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody PurchasingService.InvoiceInput input) {
        return Map.of("id", purchasing.invoice(context, id, input));
    }
}
