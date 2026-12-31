package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.service.identity.AuthService;
import com.weecan.platform.service.identity.TenantContextHolder;
import com.weecan.platform.service.tenant.CustomerRegistrationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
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
    private final CustomerRegistrationService customerRegistration;

    public AuthenticationController(AuthService authService, AuthorizationService authorization,
            CustomerRegistrationService customerRegistration) {
        this.authService = authService;
        this.authorization = authorization;
        this.customerRegistration = customerRegistration;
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

    /**
     * Registers a public-site customer with only the customer role and returns an authenticated session.
     */
    @PostMapping("/register")
    public ResponseEntity<LoginResponse> register(@RequestBody(required = false) RegistrationRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        CustomerRegistrationService.RegistrationInput input = request == null ? null
                : new CustomerRegistrationService.RegistrationInput(request.username(), request.password(),
                        request.firstName(), request.lastName(), request.phoneNumber(), request.address(),
                        request.nationalId(), request.slug());
        AuthService.LoginResult result = customerRegistration.register(input, parseCorrelationId(correlationId));
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(new LoginResponse(result.accessToken(), result.tenantId()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader(name = "Authorization", required = false) String header) {
        if (header != null && header.startsWith("Bearer ")) {
            authService.revoke(header.substring(7));
        }
        TenantContextHolder.clear();
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static UUID parseCorrelationId(String raw) {
        if (raw == null || raw.isBlank()) {
            return UUID.randomUUID();
        }
        try {
            return UUID.fromString(raw.strip());
        } catch (IllegalArgumentException invalid) {
            return UUID.randomUUID();
        }
    }

    public record LoginRequest(String username, String password, String tenantId) { }
    public record RegistrationRequest(String username, String password, String firstName, String lastName,
            String phoneNumber, String address, String nationalId, String slug) { }
    public record LoginResponse(String accessToken, UUID tenantId) { }
    public record CurrentUser(UUID userId, UUID tenantId, String username, List<String> permissions,
            List<String> modules) { }
}
