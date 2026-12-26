package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.identity.AuthenticationService;


import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/auth/mfa")
public class MfaController {
    private final AuthenticationService authentication;

    public MfaController(AuthenticationService authentication) {
        this.authentication = authentication;
    }

    @PostMapping("/enroll")
    public ResponseEntity<EnrollmentResponse> enroll(@AuthenticationPrincipal TenantContext context,
            @RequestBody EnrollmentRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null) {
            throw new IllegalArgumentException("Invalid MFA request");
        }
        String uri = authentication.beginMfaEnrollment(context, request.currentPassword(), correlation(correlationId));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new EnrollmentResponse(uri));
    }

    @PostMapping("/confirm")
    public ResponseEntity<Void> confirm(@AuthenticationPrincipal TenantContext context,
            @RequestBody ConfirmationRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null) {
            throw new IllegalArgumentException("Invalid MFA request");
        }
        UUID correlation = correlation(correlationId);
        if (!authentication.confirmMfaEnrollment(context, request.code(), correlation)) {
            throw new BadCredentialsException("Invalid MFA code");
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static UUID correlation(String value) {
        try {
            return value == null ? UUID.randomUUID() : UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return UUID.randomUUID();
        }
    }

    public record EnrollmentRequest(String currentPassword) { }
    public record ConfirmationRequest(String code) { }
    public record EnrollmentResponse(String provisioningUri) { }
}
