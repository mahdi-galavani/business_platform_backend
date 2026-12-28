package com.weecan.platform.service.identity;

import com.weecan.platform.service.access.AuthorizationService;
import java.util.Objects;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Resolves revocable opaque tenant sessions into Spring Security authentications. */
public final class TenantBearerAuthenticationProvider implements AuthenticationProvider {
    private final AuthSessionService sessions;
    private final AuthorizationService authorization;

    public TenantBearerAuthenticationProvider(AuthSessionService sessions, AuthorizationService authorization) {
        this.sessions = Objects.requireNonNull(sessions);
        this.authorization = Objects.requireNonNull(authorization);
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        String token = (String) authentication.getCredentials();
        var context = sessions.resolve(token);
        if (context == null) throw new BadCredentialsException("Invalid bearer token");
        var authorities = authorization.tenantRoleAuthorities(context.tenantId(), context.actorId()).stream()
                .map(SimpleGrantedAuthority::new).toList();
        return TenantBearerAuthenticationToken.authenticated(context, authorities);
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return TenantBearerAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
