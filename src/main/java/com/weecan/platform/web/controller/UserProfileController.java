package com.weecan.platform.web.controller;

import com.weecan.platform.dto.identity.UserProfileDto;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.identity.UserProfileService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/tenant/users/me")
public class UserProfileController {
    private final UserProfileService profiles;

    public UserProfileController(UserProfileService profiles) { this.profiles = profiles; }

    @GetMapping
    @PreAuthorize("hasRole('identity.profile.read')")
    public ResponseEntity<UserProfileDto> read(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profiles.read(context.actorId()));
    }

    @PutMapping
    @PreAuthorize("hasRole('identity.profile.update')")
    public ResponseEntity<UserProfileDto> update(@AuthenticationPrincipal TenantContext context,
            @RequestBody UserProfileDto profile, HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(profiles.update(context.actorId(), profile, request.getRemoteAddr()));
    }
}
