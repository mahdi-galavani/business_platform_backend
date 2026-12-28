package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.tenant.TenantBrandingService;


import com.weecan.platform.model.identity.TenantContext;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tenant/branding")
public class TenantBrandingController {
    private final TenantBrandingService branding;

    public TenantBrandingController(TenantBrandingService branding) {
        this.branding = branding;
    }

    @GetMapping
    public ResponseEntity<TenantBrandingService.BrandingProfile> read(
            @AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(branding.read(context));
    }

    @PutMapping
    public ResponseEntity<Void> update(@AuthenticationPrincipal TenantContext context,
            @RequestBody TenantBrandingService.BrandingUpdate update,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        UUID correlation;
        try {
            correlation = correlationId == null ? UUID.randomUUID() : UUID.fromString(correlationId);
        } catch (IllegalArgumentException invalid) {
            correlation = UUID.randomUUID();
        }
        branding.update(context, update, correlation);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PutMapping("/theme")
    public ResponseEntity<Void> updateTheme(@AuthenticationPrincipal TenantContext context,
            @RequestBody TenantBrandingService.ThemeUpdate update,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        UUID correlation;
        try {
            correlation = correlationId == null ? UUID.randomUUID() : UUID.fromString(correlationId);
        } catch (IllegalArgumentException invalid) {
            correlation = UUID.randomUUID();
        }
        branding.updateTheme(context, update, correlation);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
