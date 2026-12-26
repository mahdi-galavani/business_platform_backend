package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.identity.AuthSessionService;


import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/auth")
public class AuthenticationController {
    private final AuthSessionService sessions;

    public AuthenticationController(AuthSessionService sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@RequestBody LoginRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null) {
            throw new org.springframework.security.authentication.BadCredentialsException("Invalid credentials");
        }
        UUID tenantId = parseUuid(request.tenantId());
        UUID correlation = correlationId == null ? UUID.randomUUID() : parseUuid(correlationId);
        var session = sessions.create(request.username(), request.password(), tenantId, correlation, request.mfaCode());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                new LoginResponse(session.token(), session.context().tenantId(), session.context().actorId(), session.expiresAt()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal TenantContext context,
            @RequestHeader(name = "Authorization", required = false) String header,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (header != null && header.startsWith("Bearer ")) {
            UUID correlation = correlationId == null ? UUID.randomUUID() : parseUuid(correlationId);
            sessions.revoke(header.substring(7), context, correlation);
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (RuntimeException invalid) {
            throw new org.springframework.security.authentication.BadCredentialsException("Invalid credentials");
        }
    }

    public record LoginRequest(String username, String password, String tenantId, String mfaCode) { }
    public record LoginResponse(String accessToken, UUID tenantId, UUID userId, java.time.Instant expiresAt) { }
}
