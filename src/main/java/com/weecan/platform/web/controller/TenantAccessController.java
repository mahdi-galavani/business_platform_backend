package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.tenant.TenantAccessService;
import com.weecan.platform.service.tenant.TenantInvitationService;
import com.weecan.platform.service.tenant.TenantMembershipService;


import com.weecan.platform.model.identity.TenantContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/tenant/access")
public class TenantAccessController {
    private final TenantAccessService access;
    private final TenantInvitationService invitations;
    private final TenantMembershipService memberships;

    public TenantAccessController(TenantAccessService access, TenantInvitationService invitations,
            TenantMembershipService memberships) {
        this.access = access;
        this.invitations = invitations;
        this.memberships = memberships;
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @GetMapping("/permissions")
    public ResponseEntity<List<TenantAccessService.PermissionView>> permissions(
            @AuthenticationPrincipal TenantContext context,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(access.permissions(context, correlation(correlationId)));
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @GetMapping("/roles")
    public ResponseEntity<List<TenantAccessService.RoleView>> roles(
            @AuthenticationPrincipal TenantContext context,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(access.roles(context, correlation(correlationId)));
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @PostMapping("/roles")
    public ResponseEntity<CreatedRole> createRole(@AuthenticationPrincipal TenantContext context,
            @RequestBody RoleRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null) {
            throw new IllegalArgumentException("Invalid role request");
        }
        UUID id = access.createRole(context, request.roleKey(), request.permissionKeys(), correlation(correlationId));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CreatedRole(id));
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @PutMapping("/roles/{roleId}/permissions")
    public ResponseEntity<Void> replaceRolePermissions(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID roleId, @RequestBody RoleRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null) {
            throw new IllegalArgumentException("Invalid role request");
        }
        access.replaceRolePermissions(context, roleId, request.permissionKeys(), correlation(correlationId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @DeleteMapping("/roles/{roleId}")
    public ResponseEntity<Void> deleteRole(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID roleId,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        access.deleteRole(context, roleId, correlation(correlationId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @PostMapping("/invitations")
    public ResponseEntity<TenantInvitationService.IssuedInvitation> invite(
            @AuthenticationPrincipal TenantContext context, @RequestBody InvitationRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null) {
            throw new IllegalArgumentException("Invalid invitation request");
        }
        var invitation = invitations.create(context, request.username(), request.roleId(), correlation(correlationId));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invitation);
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @DeleteMapping("/invitations/{invitationId}")
    public ResponseEntity<Void> revokeInvitation(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID invitationId,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        invitations.revoke(context, invitationId, correlation(correlationId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @PutMapping("/members/{userId}/active")
    public ResponseEntity<Void> setMemberActive(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID userId, @RequestBody MembershipState state,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (state == null) {
            throw new IllegalArgumentException("Invalid membership state");
        }
        memberships.setActive(context, userId, state.active(), correlation(correlationId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PreAuthorize("hasRole('tenant.access.manage')")
    @PutMapping("/roles/{roleId}/members/{userId}")
    public ResponseEntity<Void> assignRole(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID roleId, @PathVariable UUID userId, @RequestBody AssignmentRequest request,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        if (request == null) {
            throw new IllegalArgumentException("Invalid assignment request");
        }
        access.assignRole(context, userId, roleId, request.assigned(), correlation(correlationId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static UUID correlation(String value) {
        if (value != null) {
            try {
                return UUID.fromString(value);
            } catch (IllegalArgumentException ignored) {
                // Invalid caller-provided IDs do not become trusted correlation values.
            }
        }
        return UUID.randomUUID();
    }

    public record RoleRequest(String roleKey, List<String> permissionKeys) { }
    public record CreatedRole(UUID id) { }
    public record AssignmentRequest(boolean assigned) { }
    public record InvitationRequest(String username, UUID roleId) { }
    public record MembershipState(boolean active) { }
}
