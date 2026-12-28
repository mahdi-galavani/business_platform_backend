package com.weecan.platform.web.controller;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * MFA در حالت ساده‌شده غیرفعال است. این کنترلر فقط gate است.
 */
@RestController
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
@RequestMapping("/api/v1/auth/mfa")
public class MfaController {

    @PostMapping("/enroll")
    public ResponseEntity<Void> enroll() {
        return ResponseEntity.status(501).build();
    }

    @PostMapping("/confirm")
    public ResponseEntity<Void> confirm() {
        return ResponseEntity.status(501).build();
    }
}
