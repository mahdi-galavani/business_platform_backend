package com.weecan.platform.web.controller;

import com.weecan.platform.service.tenant.TenantInvitationService;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/auth/invitations")
public class InvitationAcceptanceController {
    private final TenantInvitationService invitations;

    public InvitationAcceptanceController(TenantInvitationService invitations) {
        this.invitations = invitations;
    }

    @PostMapping("/accept")
    public ResponseEntity<Void> accept(@RequestBody AcceptanceRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null) {
            throw new IllegalArgumentException("Invalid invitation request");
        }
        UUID correlation;
        try {
            correlation = correlationId == null ? UUID.randomUUID() : UUID.fromString(correlationId);
        } catch (IllegalArgumentException invalid) {
            correlation = UUID.randomUUID();
        }
        invitations.accept(request.token(), request.password(), request.mfaCode(), correlation);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    public record AcceptanceRequest(String token, String password, String mfaCode) { }
}
