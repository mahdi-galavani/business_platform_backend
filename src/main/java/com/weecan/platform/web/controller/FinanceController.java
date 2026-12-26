package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.finance.FinanceService;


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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** مسیرهای ثبت تعهد، دریافت و پرداخت دستی و تخصیص مبلغ را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/finance")
public class FinanceController {
    private final FinanceService finance;
    public FinanceController(FinanceService finance) { this.finance = finance; }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.read')")
    @GetMapping("/{resource}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(finance.list(context, resource, null));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.read')")
    @GetMapping("/{resource}/{parent}")
    public ResponseEntity<List<Map<String, Object>>> children(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource, @PathVariable UUID parent) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(finance.list(context, resource, parent));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.manage')")
    @PostMapping("/obligations")
    public Map<String, UUID> draft(@AuthenticationPrincipal TenantContext context, @RequestBody FinanceService.DraftInput input) {
        return Map.of("id", finance.draft(context, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.manage')")
    @PostMapping("/obligations/{id}/post")
    public ResponseEntity<Void> post(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody Reason input) {
        finance.post(context, id, input.reason());
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.manage')")
    @PostMapping("/obligations/{id}/void")
    public ResponseEntity<Void> voidDraft(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody Reason input) {
        finance.voidDraft(context, id, input.reason());
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.manage')")
    @org.springframework.web.bind.annotation.PutMapping("/obligations/{id}/installments")
    public ResponseEntity<Void> installments(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody List<FinanceService.InstallmentInput> input) {
        finance.installments(context, id, input);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.manage')")
    @PostMapping("/payments")
    public Map<String, UUID> payment(@AuthenticationPrincipal TenantContext context, @RequestBody FinanceService.PaymentInput input) {
        return Map.of("id", finance.payment(context, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.manage')")
    @PostMapping("/allocations")
    public Map<String, UUID> allocate(@AuthenticationPrincipal TenantContext context, @RequestBody FinanceService.AllocationInput input) {
        return Map.of("id", finance.allocate(context, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.manage')")
    @PostMapping("/allocations/{id}/reverse")
    public ResponseEntity<Void> reverseAllocation(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody Reason input) {
        finance.reverseAllocation(context, id, input.reason());
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'finance.manage')")
    @PostMapping("/payments/{id}/reverse")
    public ResponseEntity<Void> reversePayment(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody Reason input) {
        finance.reversePayment(context, id, input.reason());
        return ResponseEntity.noContent().build();
    }

    public record Reason(String reason) { }
}
