package com.weecan.platform.service.reporting;

import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** خلاصه‌های عملیاتی حوزه‌های قابل مشاهده را برای داشبورد آماده می‌کند. */
@Service
@Transactional(readOnly = true)
public class OperationsReportService {
    private final JpaQueries db;
    private final AuthorizationService authorization;
    public OperationsReportService(JpaQueries db, AuthorizationService authorization) {
        this.db = db; this.authorization = authorization;
    }

    public Map<String, Object> operations(TenantContext context, LocalDate from, LocalDate to) {
        if (context == null || !allowed(context, "reporting", "reporting.read")) throw new AccessDeniedException("Operation denied");
        ReportPeriod period = ReportPeriod.resolve(from, to, LocalDate.now(ZoneOffset.UTC));
        from = period.from();
        to = period.to();
        String t = context.tenantId().toString();
        Timestamp start = period.start(), end = period.endExclusive();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", from); result.put("to", to); result.put("timeZone", "UTC");
        if (allowed(context, "commerce", "commerce.read")) result.put("sales", rows("""
                SELECT status, currency, COUNT(*) AS total_count, SUM(total) AS total_amount
                FROM commerce_order WHERE tenant_id = ? AND created_at >= ? AND created_at < ?
                GROUP BY status, currency
                """, "status currency count amount", t, start, end));
        if (allowed(context, "purchasing", "purchasing.read")) result.put("purchases", rows("""
                SELECT status, COUNT(*) AS total_count FROM purchase_order
                WHERE tenant_id = ? AND created_at >= ? AND created_at < ? GROUP BY status
                """, "status count", t, start, end));
        if (allowed(context, "academy", "academy.read")) result.put("enrollments", rows("""
                SELECT status, COUNT(*) AS total_count FROM academy_enrollment
                WHERE tenant_id = ? AND created_at >= ? AND created_at < ? GROUP BY status
                """, "status count", t, start, end));
        if (allowed(context, "inventory", "inventory.read")) result.put("lowStockSnapshot", rows("""
                SELECT warehouse_id, location_id, COUNT(*) AS product_count FROM inventory_balance
                WHERE tenant_id = ? AND on_hand - reserved <= minimum_quantity GROUP BY warehouse_id, location_id
                """, "warehouseId locationId count", t));
        if (allowed(context, "finance", "finance.read")) result.put("outstandingSnapshot", rows("""
                SELECT direction, currency, SUM(amount - allocated_amount) AS outstanding FROM finance_obligation
                WHERE tenant_id = ? AND status = 'POSTED' AND allocated_amount < amount GROUP BY direction, currency
                """, "direction currency outstanding", t));
        if (allowed(context, "crm", "crm.read")) result.put("profiles", rows("""
                SELECT lifecycle, COUNT(*) AS total_count FROM crm_profile
                WHERE tenant_id = ? AND created_at >= ? AND created_at < ? GROUP BY lifecycle
                """, "lifecycle count", t, start, end));
        if (allowed(context, "notifications", "notifications.read")) result.put("notifications", rows("""
                SELECT channel, status, COUNT(*) AS total_count FROM notification_message
                WHERE tenant_id = ? AND created_at >= ? AND created_at < ? GROUP BY channel, status
                """, "channel status count", t, start, end));
        return result;
    }
    private boolean allowed(TenantContext context, String module, String permission) {
        return authorization.hasTenantWidePermission(context.tenantId(), context.actorId(), module, permission);
    }
    private List<Map<String, Object>> rows(String sql, String names, Object... args) {
        String[] keys = names.split(" ");
        return db.list(sql, row -> {
            Map<String, Object> result = new LinkedHashMap<>();
            for (int i = 0; i < keys.length; i++) result.put(keys[i], row[i]);
            return result;
        }, args);
    }
}
