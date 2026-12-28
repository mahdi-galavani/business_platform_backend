package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.identity.AuthService;
import com.weecan.platform.service.identity.TenantContextHolder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/auth")
public class AuthenticationController {
    private final AuthService authService;

    public AuthenticationController(AuthService authService) {
        this.authService = authService;
    }

    /**
     * کاربر لاگین می‌کند و یک توکن ب sürه دریافت می‌کند.
     * بعداً کلاینت این توکن را در هدر Authorization: Bearer <token> می‌فرستد.
     */
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@RequestBody LoginRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null || request.username() == null || request.password() == null) {
            throw new org.springframework.security.authentication.BadCredentialsException("Invalid credentials");
        }
        if (request.tenantId() == null || request.tenantId().isBlank()) {
            AuthService.LoginResult result = authService.login(request.username(), request.password());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .body(new LoginResponse(result.accessToken(), result.tenantId()));
        }
        UUID tenantId;
        try {
            tenantId = UUID.fromString(request.tenantId());
        } catch (IllegalArgumentException invalid) {
            throw new org.springframework.security.authentication.BadCredentialsException("Invalid credentials");
        }
        String token = authService.login(request.username(), request.password(), tenantId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new LoginResponse(token, tenantId));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader(name = "Authorization", required = false) String header) {
        if (header != null && header.startsWith("Bearer ")) {
            authService.revoke(header.substring(7));
        }
        TenantContextHolder.clear();
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    public record LoginRequest(String username, String password, String tenantId) { }
    public record LoginResponse(String accessToken, UUID tenantId) { }
}
