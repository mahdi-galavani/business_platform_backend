package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;
import java.util.Collection;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

/** Authentication request carrying an opaque bearer credential. */
public final class TenantBearerAuthenticationToken extends AbstractAuthenticationToken {
    private final String token;
    private final TenantContext principal;

    private TenantBearerAuthenticationToken(String token, TenantContext principal,
            Collection<? extends GrantedAuthority> authorities, boolean authenticated) {
        super(authorities);
        this.token = token;
        this.principal = principal;
        super.setAuthenticated(authenticated);
    }

    public static TenantBearerAuthenticationToken unauthenticated(String token) {
        return new TenantBearerAuthenticationToken(token, null, java.util.List.of(), false);
    }

    public static TenantBearerAuthenticationToken authenticated(TenantContext principal,
            Collection<? extends GrantedAuthority> authorities) {
        return new TenantBearerAuthenticationToken(null, principal, authorities, true);
    }

    @Override public Object getPrincipal() { return principal; }
    @Override public Object getCredentials() { return token; }
    @Override public void setAuthenticated(boolean authenticated) {
        if (authenticated) throw new IllegalArgumentException("Use authenticated factory method");
        super.setAuthenticated(false);
    }
}
