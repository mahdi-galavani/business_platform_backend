package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.tenant.TenantModuleService;


import com.weecan.platform.model.identity.TenantContext;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tenant/modules")
public class TenantModuleController {
    private final TenantModuleService modules;

    public TenantModuleController(TenantModuleService modules) {
        this.modules = modules;
    }

    @PreAuthorize("hasRole('tenant.module.read') or hasRole('tenant.module.manage')")
    @GetMapping
    public ResponseEntity<List<TenantModuleService.ModuleView>> list(
            @AuthenticationPrincipal TenantContext context,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(modules.list(context, correlation(correlationId)));
    }

    @PreAuthorize("hasRole('tenant.module.manage')")
    @PutMapping("/{moduleKey}")
    public ResponseEntity<Void> setEnabled(@AuthenticationPrincipal TenantContext context,
            @PathVariable String moduleKey, @RequestBody ModuleState state,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (state == null) {
            throw new IllegalArgumentException("Invalid module state");
        }
        modules.setEnabled(context, moduleKey, state.enabled(), correlation(correlationId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static UUID correlation(String value) {
        if (value != null) {
            try {
                return UUID.fromString(value);
            } catch (IllegalArgumentException ignored) {
                // Generate a correlation ID when the caller provides an invalid one.
            }
        }
        return UUID.randomUUID();
    }

    public record ModuleState(boolean enabled) { }
}
