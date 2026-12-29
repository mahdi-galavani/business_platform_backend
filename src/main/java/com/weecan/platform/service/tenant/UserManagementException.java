package com.weecan.platform.service.tenant;

import org.springframework.http.HttpStatus;

/** خطای قابل‌نمایش مدیریت کاربران سازمان؛ با کد ماشین‌خوان و پیام فارسی برگردانده می‌شود. */
public class UserManagementException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public UserManagementException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static UserManagementException badRequest(String code, String message) {
        return new UserManagementException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static UserManagementException notFound(String code, String message) {
        return new UserManagementException(HttpStatus.NOT_FOUND, code, message);
    }

    public static UserManagementException conflict(String code, String message) {
        return new UserManagementException(HttpStatus.CONFLICT, code, message);
    }
}
