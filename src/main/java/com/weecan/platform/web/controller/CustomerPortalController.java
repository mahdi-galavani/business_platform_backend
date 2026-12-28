package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.tenant.TenantBrandingService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tenant/portal")
@PreAuthorize("isAuthenticated()")
public class CustomerPortalController {
    private final TenantBrandingService branding;

    public CustomerPortalController(TenantBrandingService branding) { this.branding = branding; }

    @GetMapping("/site")
    public ResponseEntity<TenantBrandingService.PortalIdentity> site(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(branding.portalIdentity(context));
    }
}
