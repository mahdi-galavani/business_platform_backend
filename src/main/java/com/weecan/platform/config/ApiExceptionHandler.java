package com.weecan.platform.config;

import com.weecan.platform.service.storefront.StorefrontException;
import com.weecan.platform.service.tenant.ModuleOperationException;
import com.weecan.platform.service.tenant.UserManagementException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail authentication(AuthenticationException exception, HttpServletRequest request) {
        log.warn("API {} {} -> {}: {}", request.getMethod(), request.getRequestURI(),
                HttpStatus.UNAUTHORIZED.value(), exception.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Authentication failed");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail denied(AccessDeniedException exception, HttpServletRequest request) {
        log.warn("API {} {} -> {}: {}", request.getMethod(), request.getRequestURI(),
                HttpStatus.FORBIDDEN.value(), exception.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Operation denied");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalid(IllegalArgumentException exception, HttpServletRequest request) {
        log.warn("API {} {} -> {}: {}", request.getMethod(), request.getRequestURI(),
                HttpStatus.BAD_REQUEST.value(), exception.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ProblemDetail conflict(DuplicateKeyException exception, HttpServletRequest request) {
        log.warn("API {} {} -> {}: {}", request.getMethod(), request.getRequestURI(),
                HttpStatus.CONFLICT.value(), exception.getMostSpecificCause().getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "A conflicting value already exists");
    }

    /** Module changes carry a machine-readable code and related module keys for actionable UI feedback. */
    @ExceptionHandler(ModuleOperationException.class)
    ProblemDetail moduleOperation(ModuleOperationException exception, HttpServletRequest request) {
        log.warn("API {} {} -> {} [{}]: {}", request.getMethod(), request.getRequestURI(),
                exception.status().value(), exception.code(), exception.getMessage());
        ProblemDetail body = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        body.setProperty("code", exception.code());
        if (!exception.relatedModules().isEmpty()) {
            body.setProperty("modules", exception.relatedModules());
        }
        return body;
    }

    /** Tenant user management errors carry a machine-readable code and a user-facing message. */
    @ExceptionHandler(UserManagementException.class)
    ProblemDetail userManagement(UserManagementException exception, HttpServletRequest request) {
        log.warn("API {} {} -> {} [{}]: {}", request.getMethod(), request.getRequestURI(),
                exception.status().value(), exception.code(), exception.getMessage());
        ProblemDetail body = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        body.setProperty("code", exception.code());
        return body;
    }

    /** Storefront error contract: {@code {code, message, details, timestamp}} (see BACKEND_API_SPEC.md). */
    @ExceptionHandler(StorefrontException.class)
    ResponseEntity<Map<String, Object>> storefront(StorefrontException exception, HttpServletRequest request) {
        if (exception.status().is5xxServerError()) {
            log.error("API {} {} -> {}: {}", request.getMethod(), request.getRequestURI(),
                    exception.status().value(), exception.getMessage(), exception);
        } else {
            log.warn("API {} {} -> {}: {}", request.getMethod(), request.getRequestURI(),
                    exception.status().value(), exception.getMessage());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", exception.code());
        body.put("message", exception.getMessage());
        body.put("details", exception.details());
        body.put("timestamp", Instant.now());
        return ResponseEntity.status(exception.status()).body(body);
    }
}
