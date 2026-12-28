package com.weecan.platform.service.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

public final class BearerTenantContextFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(BearerTenantContextFilter.class);
    private final AuthenticationManager bearerAuthenticationManager;

    public BearerTenantContextFilter(AuthenticationManager bearerAuthenticationManager) {
        this.bearerAuthenticationManager = bearerAuthenticationManager;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            SecurityContextHolder.clearContext();
            try {
                var authentication = bearerAuthenticationManager.authenticate(
                        TenantBearerAuthenticationToken.unauthenticated(header.substring(7)));
                var securityContext = SecurityContextHolder.createEmptyContext();
                securityContext.setAuthentication(authentication);
                SecurityContextHolder.setContext(securityContext);
            } catch (AuthenticationException invalid) {
                log.warn("Bearer session rejected: method={}, path={}, reason=invalid-expired-or-revoked-token",
                        request.getMethod(), request.getRequestURI());
            }
        }
        chain.doFilter(request, response);
    }
}
