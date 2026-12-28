package com.weecan.platform.web.controller;

import com.weecan.platform.service.identity.AuthService;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/health")
public class HealthController {
    private final JdbcTemplate runtimeJdbc;
    private final ObjectProvider<AuthService> identity;

    public HealthController(JdbcTemplate runtimeJdbc, ObjectProvider<AuthService> identity) {
        this.runtimeJdbc = runtimeJdbc;
        this.identity = identity;
    }

    @GetMapping("/live")
    public ResponseEntity<Map<String, String>> live() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("status", "UP"));
    }

    @GetMapping("/ready")
    public ResponseEntity<Map<String, String>> ready() {
        try {
            runtimeJdbc.queryForObject("SELECT 1", Integer.class);
            AuthService authentication = identity.getIfAvailable();
            if (authentication != null) {
                authentication.checkDatabase();
            }
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("status", "UP"));
        } catch (RuntimeException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                    .body(Map.of("status", "DOWN"));
        }
    }
}
