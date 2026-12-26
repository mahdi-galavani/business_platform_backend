package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.crm.CrmOverviewService;
import com.weecan.platform.service.crm.CrmService;


import com.weecan.platform.model.identity.TenantContext;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** مسیرهای پرونده CRM، تعامل، پیگیری و رضایت را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/crm")
public class CrmController {
    private final CrmService crm;
    private final CrmOverviewService overview;
    public CrmController(CrmService crm, CrmOverviewService overview) { this.crm = crm; this.overview = overview; }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.read')")
    @GetMapping("/profiles/{id}/overview")
    public ResponseEntity<Map<String, Object>> overview(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(overview.overview(context, id));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.read')")
    @GetMapping("/{resource}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal TenantContext context, @PathVariable String resource) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(crm.list(context, resource, null));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.read')")
    @GetMapping("/{resource}/{parent}")
    public ResponseEntity<List<Map<String, Object>>> children(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource, @PathVariable UUID parent) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(crm.list(context, resource, parent));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/profiles")
    public Map<String, UUID> profile(@AuthenticationPrincipal TenantContext context, @RequestBody CrmService.ProfileInput input) {
        return Map.of("id", crm.profile(context, null, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PutMapping("/profiles/{id}")
    public Map<String, UUID> update(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody CrmService.ProfileInput input) {
        return Map.of("id", crm.profile(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/profiles/{id}/activities")
    public Map<String, UUID> activity(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody CrmService.ActivityInput input) {
        return Map.of("id", crm.activity(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/profiles/{id}/followups")
    public Map<String, UUID> followup(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody CrmService.FollowupInput input) {
        return Map.of("id", crm.followup(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/followups/{id}/complete")
    public ResponseEntity<Void> complete(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        crm.close(context, id, false);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/followups/{id}/cancel")
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        crm.close(context, id, true);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/segments")
    public Map<String, UUID> segment(@AuthenticationPrincipal TenantContext context, @RequestBody Name input) {
        return Map.of("id", crm.segment(context, input.name()));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PutMapping("/profiles/{id}/segments/{segment}")
    public ResponseEntity<Void> addSegment(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @PathVariable UUID segment) {
        crm.segmentMembership(context, id, segment, true);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @DeleteMapping("/profiles/{id}/segments/{segment}")
    public ResponseEntity<Void> removeSegment(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @PathVariable UUID segment) {
        crm.segmentMembership(context, id, segment, false);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/profiles/{id}/consents")
    public Map<String, UUID> consent(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody CrmService.ConsentInput input) {
        return Map.of("id", crm.consent(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/profiles/{id}/tickets")
    public Map<String, UUID> ticket(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody CrmService.TicketInput input) {
        return Map.of("id", crm.ticket(context, id, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'crm.manage')")
    @PostMapping("/tickets/{id}/close")
    public ResponseEntity<Void> closeTicket(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        crm.closeTicket(context, id);
        return ResponseEntity.noContent().build();
    }

    public record Name(String name) { }
}
