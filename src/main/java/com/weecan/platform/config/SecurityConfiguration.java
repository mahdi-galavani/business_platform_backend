package com.weecan.platform.config;

import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.service.identity.AuthService;
import com.weecan.platform.service.identity.BearerAuthFilter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            ObjectProvider<AuthService> authServiceProvider,
            ObjectProvider<AuthorizationService> authorizationProvider) throws Exception {

        AuthService authService = authServiceProvider.getIfAvailable();
        AuthorizationService authorization = authorizationProvider.getIfAvailable();

        // اگر identity غیرفعال باشد، فقط endpoints عمومی را مجاز می‌داریم و بقیه را مسدود می‌کنیم.
        if (authService == null || authorization == null) {
            return http
                    .csrf(csrf -> csrf.disable())
                    .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(authorize -> authorize
                            .requestMatchers("/api/v1/auth/login", "/api/v1/auth/register").permitAll()
                            .requestMatchers("/api/v1/public/**", "/robots.txt").permitAll()
                            .requestMatchers("/health/live", "/health/ready").permitAll()
                            .anyRequest().denyAll())
                    .build();
        }

        BearerAuthFilter bearerAuthFilter = new BearerAuthFilter(authService, authorization);
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(bearerAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/api/v1/auth/login", "/api/v1/auth/register").permitAll()
                        .requestMatchers("/api/v1/public/**", "/robots.txt").permitAll()
                        .requestMatchers("/health/live", "/health/ready").permitAll()
                        .anyRequest().authenticated())
                .build();
    }
}
