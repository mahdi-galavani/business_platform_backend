package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.access.AuthorizationService;


import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

public final class BearerTenantContextFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(BearerTenantContextFilter.class);
    private final AuthSessionService sessions;
    private final AuthorizationService authorization;

    public BearerTenantContextFilter(AuthSessionService sessions, AuthorizationService authorization) {
        this.sessions = sessions;
        this.authorization = authorization;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            TenantContext context = sessions.resolve(header.substring(7));
            if (context != null) {
                var authorities = authorization.tenantRoleAuthorities(context.tenantId(), context.actorId()).stream()
                        .map(SimpleGrantedAuthority::new).toList();
                var authentication = new UsernamePasswordAuthenticationToken(context, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } else {
                log.warn("Bearer session rejected: method={}, path={}, reason=invalid-expired-or-revoked-token",
                        request.getMethod(), request.getRequestURI());
            }
        }
        chain.doFilter(request, response);
    }
}
