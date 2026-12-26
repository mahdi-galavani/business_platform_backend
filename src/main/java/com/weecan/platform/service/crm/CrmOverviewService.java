package com.weecan.platform.service.crm;

import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** خلاصه پرونده را از سوابق CRM و حوزه‌های مرتبط گردآوری می‌کند. */
@Service
@Transactional(readOnly = true)
public class CrmOverviewService {
    private final JpaQueries db;
    private final CrmService crm;
    private final AuthorizationService authorization;

    public CrmOverviewService(JpaQueries db, CrmService crm, AuthorizationService authorization) {
        this.db = db;
        this.crm = crm;
        this.authorization = authorization;
    }

    public Map<String, Object> overview(TenantContext context, UUID profile) {
        if (context == null || !allowed(context, "crm", "crm.read")) throw new AccessDeniedException("Operation denied");
        if (profile == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String t = context.tenantId().toString(), p = profile.toString();
        List<Object[]> matches = db.list("""
                SELECT party_type, party_id, display_name, lifecycle FROM crm_profile WHERE tenant_id = ? AND id = ?
                """, row -> row, t, p);
        if (matches.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Object[] row = matches.getFirst();
        String type = (String) row[0], party = (String) row[1];
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("profile", Map.of("id", p, "partyType", type, "partyId", party, "displayName", row[2], "lifecycle", row[3]));
        for (String section : List.of("activities", "followups", "profile-segments", "consents", "preferences", "lifecycle-history", "tickets"))
            result.put(section, crm.list(context, section, profile));
        if ("USER".equals(type) && allowed(context, "commerce", "commerce.read")) {
            result.put("salesOrders", rows("""
                    SELECT id, currency, total, status, created_at FROM commerce_order
                    WHERE tenant_id = ? AND actor_id = ? ORDER BY created_at DESC LIMIT 100
                    """, "id currency total status createdAt", t, party));
        }
        if ("STUDENT".equals(type) && allowed(context, "academy", "academy.read")) {
            result.put("enrollments", rows("""
                    SELECT e.id, e.class_id, c.course_id, co.title, e.status, e.tuition, e.discount, e.currency
                    FROM academy_enrollment e JOIN academy_class c ON c.tenant_id = e.tenant_id AND c.id = e.class_id
                    JOIN academy_course co ON co.tenant_id = c.tenant_id AND co.id = c.course_id
                    WHERE e.tenant_id = ? AND e.student_id = ? ORDER BY e.created_at DESC LIMIT 100
                    """, "id classId courseId title status tuition discount currency", t, party));
        }
        if ("SUPPLIER".equals(type) && allowed(context, "purchasing", "purchasing.read")) {
            result.put("purchaseOrders", rows("""
                    SELECT id, currency, status, created_at FROM purchase_order
                    WHERE tenant_id = ? AND supplier_id = ? ORDER BY created_at DESC LIMIT 100
                    """, "id currency status createdAt", t, party));
        }
        if (allowed(context, "finance", "finance.read")) {
            result.put("obligations", rows("""
                    SELECT id, source_type, source_id, direction, currency, amount, allocated_amount, due_date, status
                    FROM finance_obligation WHERE tenant_id = ? AND party_type = ? AND party_id = ? ORDER BY due_date DESC LIMIT 100
                    """, "id sourceType sourceId direction currency amount allocatedAmount dueDate status", t, type, party));
            result.put("payments", rows("""
                    SELECT id, direction, method, currency, amount, allocated_amount, payment_date, status
                    FROM finance_payment WHERE tenant_id = ? AND party_type = ? AND party_id = ? ORDER BY payment_date DESC LIMIT 100
                    """, "id direction method currency amount allocatedAmount date status", t, type, party));
        }
        return result;
    }

    private boolean allowed(TenantContext c, String module, String permission) {
        return authorization.hasTenantWidePermission(c.tenantId(), c.actorId(), module, permission);
    }
    private List<Map<String, Object>> rows(String sql, String names, Object... args) {
        String[] keys = names.split(" ");
        return db.list(sql, row -> {
            Map<String, Object> value = new LinkedHashMap<>();
            for (int i = 0; i < keys.length; i++) value.put(keys[i], row[i]);
            return value;
        }, args);
    }
}
