package com.weecan.platform.model.identity;

import java.util.UUID;

public final class TenantContext {
    private final UUID tenantId;
    private final UUID actorId;

    public TenantContext(UUID tenantId, UUID actorId) {
        this.tenantId = tenantId;
        this.actorId = actorId;
    }

    public UUID tenantId() {
        return tenantId;
    }

    public UUID actorId() {
        return actorId;
    }
}
