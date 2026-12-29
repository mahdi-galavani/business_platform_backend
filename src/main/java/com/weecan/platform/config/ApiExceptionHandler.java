package com.weecan.platform.config;

import com.weecan.platform.service.storefront.StorefrontException;
import com.weecan.platform.service.tenant.UserManagementException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail authentication(AuthenticationException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Authentication failed");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail denied(AccessDeniedException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Operation denied");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalid(IllegalArgumentException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ProblemDetail conflict(DuplicateKeyException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "A conflicting value already exists");
    }

    /** Tenant user management errors carry a machine-readable code and a user-facing message. */
    @ExceptionHandler(UserManagementException.class)
    ProblemDetail userManagement(UserManagementException exception) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        body.setProperty("code", exception.code());
        return body;
    }

    /** Storefront error contract: {@code {code, message, details, timestamp}} (see BACKEND_API_SPEC.md). */
    @ExceptionHandler(StorefrontException.class)
    ResponseEntity<Map<String, Object>> storefront(StorefrontException exception) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", exception.code());
        body.put("message", exception.getMessage());
        body.put("details", exception.details());
        body.put("timestamp", Instant.now());
        return ResponseEntity.status(exception.status()).body(body);
    }
}
