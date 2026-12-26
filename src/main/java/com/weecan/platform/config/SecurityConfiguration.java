package com.weecan.platform.config;

import com.weecan.platform.service.identity.AuthSessionService;
import com.weecan.platform.service.identity.BearerTenantContextFilter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectProvider<AuthSessionService> sessions) throws Exception {
        AuthSessionService sessionService = sessions.getIfAvailable();
        if (sessionService == null) {
            return http.authorizeHttpRequests(authorize -> authorize
                    .requestMatchers(HttpMethod.GET, "/health/live", "/health/ready").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/public/**", "/robots.txt").permitAll()
                    .anyRequest().denyAll()).build();
        }
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new BearerTenantContextFilter(sessionService), UsernamePasswordAuthenticationFilter.class)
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
