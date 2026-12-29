package com.weecan.platform.service.storefront;

import java.util.Map;
import org.springframework.http.HttpStatus;

/** Contract-shaped error (`{code, message, details, timestamp}`) for storefront endpoints. */
public class StorefrontException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final transient Map<String, Object> details;

    public StorefrontException(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    public StorefrontException(HttpStatus status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null ? Map.of() : details;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public Map<String, Object> details() { return details; }

    public static StorefrontException badRequest(String code, String message) {
        return new StorefrontException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static StorefrontException badRequest(String code, String message, Map<String, Object> details) {
        return new StorefrontException(HttpStatus.BAD_REQUEST, code, message, details);
    }

    public static StorefrontException notFound(String code, String message) {
        return new StorefrontException(HttpStatus.NOT_FOUND, code, message);
    }

    public static StorefrontException conflict(String code, String message) {
        return new StorefrontException(HttpStatus.CONFLICT, code, message);
    }

    public static StorefrontException conflict(String code, String message, Map<String, Object> details) {
        return new StorefrontException(HttpStatus.CONFLICT, code, message, details);
    }
}
