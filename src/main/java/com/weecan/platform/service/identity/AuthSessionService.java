package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** ورود و مدیریت نشست Bearer کوتاه‌عمر را از طریق سرویس احراز هویت هماهنگ می‌کند. */
@Service
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
public final class AuthSessionService {
    private static final long SESSION_SECONDS = 1800;
    private final AuthenticationService authentication;

    public AuthSessionService(AuthenticationService authentication) {
        this.authentication = authentication;
    }

    public IssuedSession create(String username, String password, UUID tenantId, UUID correlationId) {
        return create(username, password, tenantId, correlationId, null);
    }

    public IssuedSession create(String username, String password, UUID tenantId, UUID correlationId, String mfaCode) {
        TenantContext context = authentication.authenticate(username, password, tenantId, correlationId, mfaCode);
        return authentication.createSession(context, SESSION_SECONDS);
    }

    public TenantContext resolve(String token) {
        if (token == null || token.length() > 128 || !token.matches("[A-Za-z0-9_-]{40,64}")) {
            return null;
        }
        return authentication.resolveSession(token);
    }

    public void revoke(String token) {
        if (token == null || token.length() > 128 || !token.matches("[A-Za-z0-9_-]{40,64}")) {
            return;
        }
        authentication.revokeSession(token);
    }

    public void revoke(String token, TenantContext context, UUID correlationId) {
        if (token == null || token.length() > 128 || !token.matches("[A-Za-z0-9_-]{40,64}")) {
            return;
        }
        authentication.revokeSession(token, context, correlationId);
    }

    public void revokeAll(UUID tenantId, UUID userId, UUID actorId, UUID correlationId) {
        authentication.revokeAllSessions(tenantId, userId, actorId, correlationId);
    }

    public record IssuedSession(String token, TenantContext context, Instant expiresAt) {
        public IssuedSession {
            Objects.requireNonNull(token);
            Objects.requireNonNull(context);
            Objects.requireNonNull(expiresAt);
        }
    }
}
