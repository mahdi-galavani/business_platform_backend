package com.weecan.platform.service.access;

import com.weecan.platform.model.identity.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component("tenantPermissionGuard")
public class TenantPermissionGuard {
    private static final Logger log = LoggerFactory.getLogger(TenantPermissionGuard.class);
    private final AuthorizationService authorization;

    public TenantPermissionGuard(AuthorizationService authorization) {
        this.authorization = authorization;
    }

    public boolean has(Authentication authentication, String permission) {
        if (authentication == null || !authentication.isAuthenticated()) {
            log.warn("Permission check denied: no authenticated principal for permission {}", permission);
            return false;
        }
        if (!(authentication.getPrincipal() instanceof TenantContext context)) {
            log.warn("Permission check denied: unexpected principal type {} for permission {}",
                    authentication.getPrincipal() == null ? "null" : authentication.getPrincipal().getClass().getName(),
                    permission);
            return false;
        }
        if (permission == null || !permission.matches("[a-z][a-z0-9-]*\\.[a-z][a-z0-9._-]*")) {
            log.error("Permission check denied: malformed permission key {}", permission);
            return false;
        }
        String module = permission.substring(0, permission.indexOf('.'));
        boolean granted = authorization.hasTenantWidePermission(context.tenantId(), context.actorId(), module, permission);
        if (!granted) {
            log.warn("Permission check denied by tenant authorization data: permission={}, tenantId={}, actorId={}",
                    permission, context.tenantId(), context.actorId());
        }
        return granted;
    }

    public boolean any(Authentication authentication, String... permissions) {
        if (permissions == null) return false;
        for (String permission : permissions) {
            if (has(authentication, permission)) return true;
        }
        return false;
    }
}
