package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;

/**
 * سادید holder برای دسترسی به کاربر فعلی درิม During یک درخواست.
 * فیلتر Bearsور مقدار اینجا را قرار می‌دهد و کंट्रولرها می‌توانند بدون وابستگی به Spring Security بخوانند.
 */
public final class TenantContextHolder {
    private static final ThreadLocal<TenantContext> current = new ThreadLocal<>();

    private TenantContextHolder() { }

    public static void set(TenantContext context) {
        current.set(context);
    }

    public static TenantContext get() {
        return current.get();
    }

    public static void clear() {
        current.remove();
    }
}
