package com.weecan.platform.config;

import com.weecan.platform.service.identity.AuthSessionService;
import com.weecan.platform.service.identity.BearerTenantContextFilter;
import com.weecan.platform.service.identity.TenantBearerAuthenticationProvider;
import com.weecan.platform.service.access.AuthorizationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.servlet.http.HttpServletResponse;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfiguration {
    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectProvider<AuthSessionService> sessions,
            AuthorizationService authorization) throws Exception {
        AuthSessionService sessionService = sessions.getIfAvailable();
        if (sessionService == null) {
            return http.authorizeHttpRequests(authorize -> authorize
                    .requestMatchers(HttpMethod.GET, "/health/live", "/health/ready").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/public/**", "/robots.txt").permitAll()
                    .anyRequest().denyAll()).build();
        }
        AuthenticationManager bearerAuthenticationManager = new ProviderManager(
                new TenantBearerAuthenticationProvider(sessionService, authorization));
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new BearerTenantContextFilter(bearerAuthenticationManager),
                        UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint((request, response, failure) -> {
                    log.warn("Unauthenticated request rejected: method={}, path={}, reason={}",
                            request.getMethod(), request.getRequestURI(), failure.getClass().getSimpleName());
                    response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
                }).accessDeniedHandler((request, response, failure) -> {
                    log.warn("Access denied: method={}, path={}, reason={}",
                            request.getMethod(), request.getRequestURI(), failure.getClass().getSimpleName());
                    response.sendError(HttpServletResponse.SC_FORBIDDEN);
                }))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.GET, "/health/live", "/health/ready").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/public/**", "/robots.txt").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/invitations/accept").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/mfa/enroll", "/api/v1/auth/mfa/confirm").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/logout").authenticated()
                        .anyRequest().authenticated())
                .build();
    }
}
