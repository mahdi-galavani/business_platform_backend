package com.weecan.platform.service.tenant;

import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpStatus;

/** خطای قابل‌نمایش تغییر وضعیت ماژول؛ کد ماشین‌خوان و ماژول‌های مرتبط را برای UI برمی‌گرداند. */
public class ModuleOperationException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final List<String> relatedModules;

    public ModuleOperationException(HttpStatus status, String code, String message,
            List<String> relatedModules) {
        super(message);
        this.status = status;
        this.code = code;
        this.relatedModules = relatedModules == null ? List.of() : List.copyOf(relatedModules);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public List<String> relatedModules() {
        return relatedModules;
    }

    public static ModuleOperationException badRequest(String code, String message, String... modules) {
        return new ModuleOperationException(HttpStatus.BAD_REQUEST, code, message,
                modules == null ? List.of() : Arrays.asList(modules));
    }
}
