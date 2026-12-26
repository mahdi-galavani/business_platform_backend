package com.weecan.platform.model.identity;

import java.util.UUID;

public final class TenantContext {
    private final UUID tenantId;
    private final UUID actorId;
    private final boolean mfaVerified;

    public TenantContext(UUID tenantId, UUID actorId) {
        this(tenantId, actorId, false);
    }

    public TenantContext(UUID tenantId, UUID actorId, boolean mfaVerified) {
        this.tenantId = tenantId;
        this.actorId = actorId;
        this.mfaVerified = mfaVerified;
    }

    public UUID tenantId() {
        return tenantId;
    }

    public UUID actorId() {
        return actorId;
    }

    public boolean mfaVerified() {
        return mfaVerified;
    }
}
