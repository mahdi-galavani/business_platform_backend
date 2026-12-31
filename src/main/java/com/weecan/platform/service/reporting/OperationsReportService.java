package com.weecan.platform.service.reporting;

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
    public OperationsReportService(JpaQueries db) {
        this.db = db;
    }

    public Map<String, Object> operations(TenantContext context, LocalDate from, LocalDate to) {
        ReportPeriod period = ReportPeriod.resolve(from, to, LocalDate.now(ZoneOffset.UTC));
        from = period.from();
        to = period.to();
        String t = context.tenantId().toString();
        Timestamp start = period.start(), end = period.endExclusive();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", from); result.put("to", to); result.put("timeZone", "UTC");
        result.put("sales", rows("""
                SELECT status, currency, COUNT(*) AS total_count, SUM(total) AS total_amount
                FROM (
                    SELECT CONVERT(status USING utf8mb4) COLLATE utf8mb4_bin AS status,
                           CONVERT(currency USING utf8mb4) COLLATE utf8mb4_bin AS currency,total
                    FROM commerce_order WHERE tenant_id = ? AND created_at >= ? AND created_at < ?
                    UNION ALL
                    SELECT CONVERT(status USING utf8mb4) COLLATE utf8mb4_bin,
                           CONVERT(currency USING utf8mb4) COLLATE utf8mb4_bin,total
                    FROM storefront_order WHERE tenant_id = ? AND created_at >= ? AND created_at < ?
                ) sales
                GROUP BY status, currency
                """, "status currency count amount", t, start, end, t, start, end));
        result.put("purchases", rows("""
                SELECT status, COUNT(*) AS total_count FROM purchase_order
                WHERE tenant_id = ? AND created_at >= ? AND created_at < ? GROUP BY status
                """, "status count", t, start, end));
        result.put("enrollments", rows("""
                SELECT status, COUNT(*) AS total_count FROM academy_enrollment
                WHERE tenant_id = ? AND created_at >= ? AND created_at < ? GROUP BY status
                """, "status count", t, start, end));
        result.put("lowStockSnapshot", rows("""
                SELECT warehouse_id, location_id, COUNT(*) AS product_count FROM inventory_balance
                WHERE tenant_id = ? AND on_hand - reserved <= minimum_quantity GROUP BY warehouse_id, location_id
                """, "warehouseId locationId count", t));
        result.put("outstandingSnapshot", rows("""
                SELECT direction, currency, SUM(amount - allocated_amount) AS outstanding FROM finance_obligation
                WHERE tenant_id = ? AND status = 'POSTED' AND allocated_amount < amount GROUP BY direction, currency
                """, "direction currency outstanding", t));
        result.put("profiles", rows("""
                SELECT lifecycle, COUNT(*) AS total_count FROM crm_profile
                WHERE tenant_id = ? AND created_at >= ? AND created_at < ? GROUP BY lifecycle
                """, "lifecycle count", t, start, end));
        result.put("notifications", rows("""
                SELECT channel, status, COUNT(*) AS total_count FROM notification_message
                WHERE tenant_id = ? AND created_at >= ? AND created_at < ? GROUP BY channel, status
                """, "channel status count", t, start, end));
        return result;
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
