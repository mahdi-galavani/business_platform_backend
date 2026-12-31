package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.service.identity.AuthService;
import com.weecan.platform.service.identity.TenantContextHolder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/auth")
public class AuthenticationController {
    private final AuthService authService;
    private final AuthorizationService authorization;

    public AuthenticationController(AuthService authService, AuthorizationService authorization) {
        this.authService = authService;
        this.authorization = authorization;
    }

    /** هویت و مجوزهای نشست جاری برای نمایش/پنهان‌سازی بخش‌های میزکار در فرانت‌اند. */
    @GetMapping("/me")
    public ResponseEntity<CurrentUser> me(@AuthenticationPrincipal TenantContext context) {
        if (context == null) {
            throw new AccessDeniedException("Authentication required");
        }
        List<String> permissions = authorization.tenantPermissions(context.tenantId(), context.actorId())
                .stream().sorted().toList();
        List<String> modules = authorization.tenantModules(context.tenantId(), context.actorId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CurrentUser(context.actorId(), context.tenantId(),
                        authService.username(context.actorId()), permissions, modules));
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
    public record CurrentUser(UUID userId, UUID tenantId, String username, List<String> permissions,
            List<String> modules) { }
}
