package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.tenant.TenantUserService;
import com.weecan.platform.service.tenant.TenantUserService.RoleOption;
import com.weecan.platform.service.tenant.TenantUserService.UserInput;
import com.weecan.platform.service.tenant.TenantUserService.UserView;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** مدیریت کاربران سازمان (فهرست، ایجاد، ویرایش و حذف) برای دارندگان مجوز {@code tenant.access.manage}. */
@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/tenant/users")
public class TenantUserController {
    private final TenantUserService users;

    public TenantUserController(TenantUserService users) {
        this.users = users;
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @GetMapping
    public ResponseEntity<List<UserView>> list(@AuthenticationPrincipal TenantContext context,
            @RequestParam(name = "q", required = false) String query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(users.list(context, query));
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @GetMapping("/roles")
    public ResponseEntity<List<RoleOption>> roles(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(users.roles(context));
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @PostMapping
    public ResponseEntity<UserView> create(@AuthenticationPrincipal TenantContext context,
            @RequestBody UserInput request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(users.create(context, request, correlation(correlationId)));
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @PutMapping("/{userId}")
    public ResponseEntity<UserView> update(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID userId, @RequestBody UserInput request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(users.update(context, userId, request, correlation(correlationId)));
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID userId,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        users.delete(context, userId, correlation(correlationId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static UUID correlation(String value) {
        if (value != null) {
            try {
                return UUID.fromString(value);
            } catch (IllegalArgumentException ignored) {
                // Invalid caller-provided IDs do not become trusted correlation values.
            }
        }
        return UUID.randomUUID();
    }
}
