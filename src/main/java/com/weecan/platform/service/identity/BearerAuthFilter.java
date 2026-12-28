package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.access.AuthorizationService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * فیلتر احراز هویت بر پایه توکن بر承بر.
 * هدر Authorization: Bearer <token> را می‌خواند، توکن را در دیتابیس تأیید می‌کند
 * و سياق Spring Security را با authorities کاربر تنظیم می‌کند (بنابراین @AuthenticationPrincipal و @PreAuthorize کار می‌کنند).
 */
public final class BearerAuthFilter extends OncePerRequestFilter {
    private final AuthService authService;
    private final AuthorizationService authorization;

    public BearerAuthFilter(AuthService authService, AuthorizationService authorization) {
        this.authService = Objects.requireNonNull(authService);
        this.authorization = Objects.requireNonNull(authorization);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        TenantContextHolder.clear();
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            TenantContext context = authService.resolve(token);
            if (context != null) {
                TenantContextHolder.set(context);
                Set<String> permissions = authorization.tenantRoleAuthorities(context.tenantId(), context.actorId());
                List<SimpleGrantedAuthority> authorities = permissions.stream()
                        .map(p -> new SimpleGrantedAuthority(p))
                        .collect(Collectors.toList());
                var authentication = new UsernamePasswordAuthenticationToken(
                        context, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }
        chain.doFilter(request, response);
    }
}
