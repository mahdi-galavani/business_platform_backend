package com.weecan.platform.service.finance;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** تعهدات دریافتنی و پرداختنی و ثبت دستی دریافت و پرداخت را مدیریت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class FinanceService {
    private final JpaQueries db;
    private final AuthorizationService authorization;

    public FinanceService(JpaQueries db, AuthorizationService authorization) {
        this.db = db;
        this.authorization = authorization;
    }

    public UUID draft(TenantContext context, DraftInput input) {
        permit(context, true);
        if (input == null || input.sourceId() == null || input.dueDate() == null) throw invalid();
        String t = tenant(context), label = text(input.partyLabel(), 200);
        Source source = source(t, input.sourceType(), input.sourceId());
        List<Object[]> prior = db.list("""
                SELECT id, party_label, due_date FROM finance_obligation
                WHERE tenant_id = ? AND source_type = ? AND source_id = ?
                """, row -> row, t, input.sourceType(), str(input.sourceId()));
        if (!prior.isEmpty()) throw conflict("Obligation already exists for source");
        UUID result = id();
        db.update("""
                INSERT INTO finance_obligation (tenant_id, id, source_type, source_id, party_type, party_id, party_label,
                direction, currency, amount, due_date, status, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?)
                """, t, str(result), input.sourceType(), str(input.sourceId()), source.partyType(), str(source.partyId()),
                label, source.direction(), source.currency(), source.amount(), Date.valueOf(input.dueDate()), str(context.actorId()));
        event(context, result, "OBLIGATION_DRAFTED", null);
        return result;
    }

    /** ثبت قطعی با تصمیم صریح کاربر انجام می‌شود و سیاست شناسایی خودکار اعمال نمی‌شود. */
    public void post(TenantContext context, UUID obligation, String reason) {
        permit(context, true);
        reason = text(reason, 500);
        String t = tenant(context);
        Object[] row = obligation(t, obligation);
        if ("POSTED".equals(row[6])) return;
        if (!"DRAFT".equals(row[6])) throw conflict("Obligation cannot be posted");
        Source source = source(t, (String) row[0], UUID.fromString((String) row[1]));
        if (!source.partyType().equals(row[2]) || !str(source.partyId()).equals(row[3])
                || !source.direction().equals(row[4]) || !source.currency().equals(row[5])
                || source.amount().compareTo((BigDecimal) row[7]) != 0) throw conflict("Source changed since draft");
        db.update("""
                UPDATE finance_obligation SET status = 'POSTED', posted_by = ?, posting_reason = ?, posted_at = CURRENT_TIMESTAMP(6)
                WHERE tenant_id = ? AND id = ?
                """, str(context.actorId()), reason, t, str(obligation));
        event(context, obligation, "OBLIGATION_POSTED", reason);
    }

    public void voidDraft(TenantContext context, UUID obligation, String reason) {
        permit(context, true);
        reason = text(reason, 500);
        String t = tenant(context);
        Object[] row = obligation(t, obligation);
        if ("VOID".equals(row[6])) return;
        if (!"DRAFT".equals(row[6])) throw conflict("Only a draft can be voided");
        db.update("UPDATE finance_obligation SET status = 'VOID' WHERE tenant_id = ? AND id = ?", t, str(obligation));
        event(context, obligation, "OBLIGATION_VOIDED", reason);
    }

    /** برنامه اقساط فقط پیش از ثبت قطعی و با تاریخ‌های صریح قابل تنظیم است. */
    public void installments(TenantContext context, UUID obligation, List<InstallmentInput> input) {
        permit(context, true);
        if (input == null || input.isEmpty() || input.size() > 120) throw invalid();
        String t = tenant(context);
        Object[] row = obligation(t, obligation);
        if (!"DRAFT".equals(row[6])) throw conflict("Only draft schedules can be changed");
        List<BigDecimal> amounts = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        LocalDate previous = null;
        for (InstallmentInput item : input) {
            if (item == null || item.dueDate() == null || (previous != null && !item.dueDate().isAfter(previous))) throw invalid();
            BigDecimal amount = money(item.amount());
            amounts.add(amount);
            sum = sum.add(amount);
            previous = item.dueDate();
        }
        if (sum.compareTo((BigDecimal) row[7]) != 0) throw conflict("Installment sum must equal obligation");
        long revision = db.count("""
                SELECT COALESCE(MAX(revision_number), 0) FROM finance_installment_history WHERE tenant_id = ? AND obligation_id = ?
                """, t, str(obligation)) + 1;
        db.update("DELETE FROM finance_installment WHERE tenant_id = ? AND obligation_id = ?", t, str(obligation));
        for (int i = 0; i < input.size(); i++) {
            db.update("""
                    INSERT INTO finance_installment (tenant_id, id, obligation_id, sequence_number, due_date, amount)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, t, str(id()), str(obligation), i + 1, Date.valueOf(input.get(i).dueDate()), amounts.get(i));
            db.update("""
                    INSERT INTO finance_installment_history (tenant_id, obligation_id, revision_number, sequence_number,
                    due_date, amount, actor_id) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, t, str(obligation), revision, i + 1, Date.valueOf(input.get(i).dueDate()), amounts.get(i), str(context.actorId()));
        }
        event(context, obligation, "INSTALLMENTS_SET", null);
    }

    /** فقط رخداد مالی ثبت‌شده توسط کاربر را نگه می‌دارد و انتقال وجه انجام نمی‌دهد. */
    public UUID payment(TenantContext context, PaymentInput input) {
        permit(context, true);
        if (input == null || input.requestId() == null || input.partyId() == null || input.date() == null
                || input.direction() == null || !List.of("IN", "OUT").contains(input.direction())
                || input.method() == null || !List.of("CASH", "BANK_TRANSFER", "OTHER").contains(input.method())) throw invalid();
        BigDecimal amount = money(input.amount());
        String t = tenant(context), currency = currency(input.currency()), reference = optional(input.reference(), 200);
        party(t, input.partyType(), input.partyId());
        List<Object[]> prior = db.list("""
                SELECT id, party_type, party_id, direction, method, currency, amount, payment_date, reference_text
                FROM finance_payment WHERE tenant_id = ? AND request_id = ?
                """, row -> row, t, str(input.requestId()));
        if (!prior.isEmpty()) {
            Object[] r = prior.getFirst();
            if (!input.partyType().equals(r[1]) || !str(input.partyId()).equals(r[2]) || !input.direction().equals(r[3])
                    || !input.method().equals(r[4]) || !currency.equals(r[5]) || amount.compareTo((BigDecimal) r[6]) != 0
                    || !input.date().equals(date(r[7])) || !java.util.Objects.equals(reference, r[8]))
                throw conflict("Request identifier already used");
            return UUID.fromString((String) r[0]);
        }
        UUID result = id();
        db.update("""
                INSERT INTO finance_payment (tenant_id, id, request_id, party_type, party_id, direction, method,
                currency, amount, payment_date, reference_text, status, actor_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'RECORDED', ?)
                """, t, str(result), str(input.requestId()), input.partyType(), str(input.partyId()), input.direction(),
                input.method(), currency, amount, Date.valueOf(input.date()), reference, str(context.actorId()));
        event(context, result, "PAYMENT_RECORDED", null);
        return result;
    }

    public UUID allocate(TenantContext context, AllocationInput input) {
        permit(context, true);
        if (input == null || input.requestId() == null || input.paymentId() == null || input.obligationId() == null) throw invalid();
        BigDecimal amount = money(input.amount());
        String t = tenant(context);
        Object[] payment = paymentRow(t, input.paymentId());
        Object[] obligation = obligation(t, input.obligationId());
        List<Object[]> prior = db.list("""
                SELECT id, payment_id, obligation_id, amount, installment_id FROM finance_allocation WHERE tenant_id = ? AND request_id = ?
                """, row -> row, t, str(input.requestId()));
        if (!prior.isEmpty()) {
            Object[] r = prior.getFirst();
            if (!str(input.paymentId()).equals(r[1]) || !str(input.obligationId()).equals(r[2])
                    || amount.compareTo((BigDecimal) r[3]) != 0
                    || !java.util.Objects.equals(str(input.installmentId()), r[4])) throw conflict("Request identifier already used");
            return UUID.fromString((String) r[0]);
        }
        if (!"RECORDED".equals(payment[5]) || !"POSTED".equals(obligation[6])
                || !payment[0].equals(obligation[2]) || !payment[1].equals(obligation[3])
                || !payment[3].equals(obligation[5]) || !("AR".equals(obligation[4]) ? "IN" : "OUT").equals(payment[2]))
            throw conflict("Payment and obligation do not match");
        if (amount.compareTo(((BigDecimal) payment[4]).subtract((BigDecimal) payment[6])) > 0
                || amount.compareTo(((BigDecimal) obligation[7]).subtract((BigDecimal) obligation[8])) > 0)
            throw conflict("Allocation exceeds available amount");
        long schedule = db.count("SELECT COUNT(*) FROM finance_installment WHERE tenant_id = ? AND obligation_id = ?",
                t, str(input.obligationId()));
        if (schedule == 0 && input.installmentId() != null || schedule > 0 && input.installmentId() == null)
            throw conflict("Select an installment when a schedule exists");
        if (input.installmentId() != null) {
            Object[] installment = installment(t, input.obligationId(), input.installmentId());
            if (amount.compareTo(((BigDecimal) installment[0]).subtract((BigDecimal) installment[1])) > 0)
                throw conflict("Allocation exceeds installment balance");
            db.update("""
                    UPDATE finance_installment SET allocated_amount = allocated_amount + ?
                    WHERE tenant_id = ? AND obligation_id = ? AND id = ?
                    """, amount, t, str(input.obligationId()), str(input.installmentId()));
        }
        UUID result = id();
        db.update("""
                INSERT INTO finance_allocation (tenant_id, id, request_id, payment_id, obligation_id, amount, actor_id, installment_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, t, str(result), str(input.requestId()), str(input.paymentId()), str(input.obligationId()), amount,
                str(context.actorId()), str(input.installmentId()));
        db.update("UPDATE finance_payment SET allocated_amount = allocated_amount + ? WHERE tenant_id = ? AND id = ?",
                amount, t, str(input.paymentId()));
        db.update("UPDATE finance_obligation SET allocated_amount = allocated_amount + ? WHERE tenant_id = ? AND id = ?",
                amount, t, str(input.obligationId()));
        event(context, result, "PAYMENT_ALLOCATED", null);
        return result;
    }

    public void reverseAllocation(TenantContext context, UUID allocation, String reason) {
        permit(context, true);
        reason = text(reason, 500);
        String t = tenant(context);
        Object[] initial = require("SELECT payment_id, obligation_id FROM finance_allocation WHERE tenant_id = ? AND id = ?", t, str(allocation));
        paymentRow(t, UUID.fromString((String) initial[0]));
        obligation(t, UUID.fromString((String) initial[1]));
        Object[] row = require("""
                SELECT amount, reversed_at, installment_id FROM finance_allocation WHERE tenant_id = ? AND id = ? FOR UPDATE
                """, t, str(allocation));
        if (row[1] != null) return;
        BigDecimal amount = (BigDecimal) row[0];
        db.update("UPDATE finance_payment SET allocated_amount = allocated_amount - ? WHERE tenant_id = ? AND id = ?", amount, t, initial[0]);
        db.update("UPDATE finance_obligation SET allocated_amount = allocated_amount - ? WHERE tenant_id = ? AND id = ?", amount, t, initial[1]);
        if (row[2] != null) {
            installment(t, UUID.fromString((String) initial[1]), UUID.fromString((String) row[2]));
            db.update("UPDATE finance_installment SET allocated_amount = allocated_amount - ? WHERE tenant_id = ? AND obligation_id = ? AND id = ?",
                    amount, t, initial[1], row[2]);
        }
        db.update("""
                UPDATE finance_allocation SET reversed_at = CURRENT_TIMESTAMP(6), reversed_by = ?, reversal_reason = ?
                WHERE tenant_id = ? AND id = ?
                """, str(context.actorId()), reason, t, str(allocation));
        event(context, allocation, "ALLOCATION_REVERSED", reason);
    }

    public void reversePayment(TenantContext context, UUID payment, String reason) {
        permit(context, true);
        reason = text(reason, 500);
        String t = tenant(context);
        Object[] row = paymentRow(t, payment);
        if ("REVERSED".equals(row[5])) return;
        if (((BigDecimal) row[6]).signum() != 0) throw conflict("Reverse allocations first");
        db.update("UPDATE finance_payment SET status = 'REVERSED' WHERE tenant_id = ? AND id = ?", t, str(payment));
        event(context, payment, "PAYMENT_REVERSED", reason);
    }

    public List<Map<String, Object>> list(TenantContext context, String resource, UUID parent) {
        permit(context, false);
        String t = tenant(context);
        return switch (resource) {
            case "obligations" -> rows("""
                    SELECT id, source_type, source_id, party_type, party_id, party_label, direction, currency,
                    amount, allocated_amount, due_date, status, posting_reason
                    FROM finance_obligation WHERE tenant_id = ? ORDER BY due_date, id LIMIT 500
                    """, "id sourceType sourceId partyType partyId partyLabel direction currency amount allocatedAmount dueDate status postingReason", t);
            case "payments" -> rows("""
                    SELECT id, party_type, party_id, direction, method, currency, amount, allocated_amount,
                    payment_date, reference_text, status FROM finance_payment WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 500
                    """, "id partyType partyId direction method currency amount allocatedAmount date reference status", t);
            case "allocations" -> rows("""
                    SELECT id, payment_id, obligation_id, amount, actor_id, created_at, reversed_at, reversal_reason, installment_id
                    FROM finance_allocation WHERE tenant_id = ? AND obligation_id = ? ORDER BY created_at, id
                    """, "id paymentId obligationId amount actorId createdAt reversedAt reversalReason installmentId", t, parent(parent));
            case "installments" -> rows("""
                    SELECT id, sequence_number, due_date, amount, allocated_amount FROM finance_installment
                    WHERE tenant_id = ? AND obligation_id = ? ORDER BY sequence_number
                    """, "id sequence dueDate amount allocatedAmount", t, parent(parent));
            case "installment-history" -> rows("""
                    SELECT revision_number, sequence_number, due_date, amount, actor_id, created_at
                    FROM finance_installment_history WHERE tenant_id = ? AND obligation_id = ?
                    ORDER BY revision_number, sequence_number
                    """, "revision sequence dueDate amount actorId createdAt", t, parent(parent));
            case "events" -> rows("""
                    SELECT event_type, actor_id, reason, occurred_at FROM finance_event
                    WHERE tenant_id = ? AND resource_id = ? ORDER BY occurred_at, id
                    """, "type actorId reason occurredAt", t, parent(parent));
            case "aging" -> rows("""
                    SELECT party_type, party_id, direction, currency,
                    CASE WHEN due_date >= CURRENT_DATE THEN 'CURRENT'
                         WHEN DATEDIFF(CURRENT_DATE, due_date) <= 30 THEN '1-30'
                         WHEN DATEDIFF(CURRENT_DATE, due_date) <= 60 THEN '31-60'
                         WHEN DATEDIFF(CURRENT_DATE, due_date) <= 90 THEN '61-90' ELSE '90+' END AS bucket,
                    SUM(outstanding) AS outstanding
                    FROM (
                        SELECT o.party_type, o.party_id, o.direction, o.currency, i.due_date, i.amount - i.allocated_amount AS outstanding
                        FROM finance_obligation o JOIN finance_installment i ON i.tenant_id = o.tenant_id AND i.obligation_id = o.id
                        WHERE o.tenant_id = ? AND o.status = 'POSTED' AND i.allocated_amount < i.amount
                        UNION ALL
                        SELECT o.party_type, o.party_id, o.direction, o.currency, o.due_date, o.amount - o.allocated_amount AS outstanding
                        FROM finance_obligation o WHERE o.tenant_id = ? AND o.status = 'POSTED' AND o.allocated_amount < o.amount
                        AND NOT EXISTS (SELECT 1 FROM finance_installment i WHERE i.tenant_id = o.tenant_id AND i.obligation_id = o.id)
                    ) balances
                    GROUP BY party_type, party_id, direction, currency, bucket
                    """, "partyType partyId direction currency bucket outstanding", t, t);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    private Source source(String t, String type, UUID id) {
        if (type == null) throw invalid();
        Object[] row;
        switch (type) {
            case "SALE_ORDER" -> {
                row = require("SELECT actor_id, currency, total, status FROM commerce_order WHERE tenant_id = ? AND id = ? FOR UPDATE",
                        t, str(id));
                if (!"FULFILLED".equals(row[3])) throw conflict("Sale order must be fulfilled without returns");
                return new Source("USER", UUID.fromString((String) row[0]), "AR", (String) row[1], money((BigDecimal) row[2]));
            }
            case "ACADEMY_ENROLLMENT" -> {
                row = require("""
                        SELECT student_id, currency, tuition, discount, status FROM academy_enrollment
                        WHERE tenant_id = ? AND id = ? FOR UPDATE
                        """, t, str(id));
                if (!List.of("ENROLLED", "COMPLETED").contains(row[4])) throw conflict("Enrollment is not active or completed");
                return new Source("STUDENT", UUID.fromString((String) row[0]), "AR", (String) row[1],
                        money(((BigDecimal) row[2]).subtract((BigDecimal) row[3])));
            }
            case "PURCHASE_INVOICE" -> {
                row = require("SELECT supplier_id, currency, total FROM purchase_invoice WHERE tenant_id = ? AND id = ? FOR UPDATE",
                        t, str(id));
                return new Source("SUPPLIER", UUID.fromString((String) row[0]), "AP", (String) row[1], money((BigDecimal) row[2]));
            }
            default -> throw invalid();
        }
    }

    private void party(String t, String type, UUID id) {
        if (type == null) throw invalid();
        String sql = switch (type) {
            case "USER" -> "SELECT user_id FROM tenant_membership WHERE tenant_id = ? AND user_id = ?";
            case "STUDENT" -> "SELECT id FROM academy_person WHERE tenant_id = ? AND id = ? AND student = TRUE";
            case "SUPPLIER" -> "SELECT id FROM purchase_supplier WHERE tenant_id = ? AND id = ?";
            default -> throw invalid();
        };
        require(sql, t, str(id));
    }
    private Object[] obligation(String t, UUID id) {
        return require("""
                SELECT source_type, source_id, party_type, party_id, direction, currency, status, amount, allocated_amount
                FROM finance_obligation WHERE tenant_id = ? AND id = ? FOR UPDATE
                """, t, parent(id));
    }
    private Object[] paymentRow(String t, UUID id) {
        return require("""
                SELECT party_type, party_id, direction, currency, amount, status, allocated_amount
                FROM finance_payment WHERE tenant_id = ? AND id = ? FOR UPDATE
                """, t, parent(id));
    }
    private Object[] installment(String t, UUID obligation, UUID id) {
        return require("""
                SELECT amount, allocated_amount FROM finance_installment
                WHERE tenant_id = ? AND obligation_id = ? AND id = ? FOR UPDATE
                """, t, parent(obligation), parent(id));
    }
    private void event(TenantContext context, UUID resource, String type, String reason) {
        db.update("INSERT INTO finance_event (tenant_id, id, resource_id, event_type, actor_id, reason) VALUES (?, ?, ?, ?, ?, ?)",
                tenant(context), str(id()), str(resource), type, str(context.actorId()), reason);
    }
    private void permit(TenantContext context, boolean write) {
        if (context == null || !authorization.hasTenantWidePermission(context.tenantId(), context.actorId(),
                "finance", write ? "finance.manage" : "finance.read")) throw new AccessDeniedException("Operation denied");
    }
    private Object[] require(String sql, Object... args) {
        List<Object[]> rows = db.list(sql, row -> row, args);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }
    private List<Map<String, Object>> rows(String sql, String names, Object... args) {
        String[] keys = names.split(" ");
        return db.list(sql, row -> {
            Map<String, Object> result = new LinkedHashMap<>();
            for (int i = 0; i < keys.length; i++) result.put(keys[i], row[i]);
            return result;
        }, args);
    }
    private static BigDecimal money(BigDecimal value) {
        if (value == null || value.signum() <= 0 || value.scale() > 2 || value.precision() - value.scale() > 17) throw invalid();
        return value.setScale(2);
    }
    private static String currency(String value) {
        String c = text(value, 3).toUpperCase(Locale.ROOT);
        if (!c.matches("[A-Z]{3}")) throw invalid();
        return c;
    }
    private static LocalDate date(Object value) {
        if (value instanceof LocalDate d) return d;
        if (value instanceof Date d) return d.toLocalDate();
        throw new IllegalStateException("Unexpected date type");
    }
    private static String text(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw invalid();
        return value.strip();
    }
    private static String optional(String value, int max) { return value == null ? null : text(value, max); }
    private static String tenant(TenantContext context) { return context.tenantId().toString(); }
    private static String str(UUID id) { return id == null ? null : id.toString(); }
    private static String parent(UUID id) { if (id == null) throw invalid(); return id.toString(); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid finance input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }

    private record Source(String partyType, UUID partyId, String direction, String currency, BigDecimal amount) { }
    public record DraftInput(String sourceType, UUID sourceId, String partyLabel, LocalDate dueDate) { }
    public record PaymentInput(UUID requestId, String partyType, UUID partyId, String direction, String method,
            String currency, BigDecimal amount, LocalDate date, String reference) { }
    public record AllocationInput(UUID requestId, UUID paymentId, UUID obligationId, BigDecimal amount, UUID installmentId) { }
    public record InstallmentInput(LocalDate dueDate, BigDecimal amount) { }
}
