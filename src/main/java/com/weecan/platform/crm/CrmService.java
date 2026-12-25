package com.weecan.platform.crm;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.access.AuthorizationService;
import com.weecan.platform.identity.TenantContext;
import com.weecan.platform.shared.JpaQueries;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** پرونده، تعامل، پیگیری و رضایت ارتباطی را برای هر سازمان ثبت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class CrmService {
    private final JpaQueries db;
    private final AuthorizationService authorization;

    public CrmService(JpaQueries db, AuthorizationService authorization) {
        this.db = db;
        this.authorization = authorization;
    }

    public UUID profile(TenantContext context, UUID id, ProfileInput input) {
        permit(context, true);
        if (input == null || input.partyId() == null || input.partyType() == null
                || input.lifecycle() == null || !List.of("LEAD", "CUSTOMER", "OTHER").contains(input.lifecycle())) throw invalid();
        String t = tenant(context), name = text(input.displayName(), 200);
        String partySql = switch (input.partyType()) {
            case "USER" -> "SELECT user_id FROM tenant_membership WHERE tenant_id = ? AND user_id = ?";
            case "STUDENT" -> "SELECT id FROM academy_person WHERE tenant_id = ? AND id = ? AND student = TRUE";
            case "SUPPLIER" -> "SELECT id FROM purchase_supplier WHERE tenant_id = ? AND id = ?";
            default -> throw invalid();
        };
        require(partySql, t, str(input.partyId()));
        if (id == null) {
            if (db.count("SELECT COUNT(*) FROM crm_profile WHERE tenant_id = ? AND party_type = ? AND party_id = ?",
                    t, input.partyType(), str(input.partyId())) > 0) throw conflict("Profile already exists");
            id = id();
            db.update("INSERT INTO crm_profile (tenant_id, id, party_type, party_id, display_name, lifecycle) VALUES (?, ?, ?, ?, ?, ?)",
                    t, str(id), input.partyType(), str(input.partyId()), name, input.lifecycle());
        } else {
            Object[] existing = lockProfile(t, id);
            if (!input.partyType().equals(existing[0]) || !str(input.partyId()).equals(existing[1]))
                throw conflict("Profile reference cannot be changed");
            db.update("UPDATE crm_profile SET display_name = ?, lifecycle = ? WHERE tenant_id = ? AND id = ?",
                    name, input.lifecycle(), t, str(id));
        }
        return id;
    }

    public UUID activity(TenantContext context, UUID profile, ActivityInput input) {
        permit(context, true);
        if (input == null || input.type() == null || !List.of("CALL", "MEETING", "MESSAGE", "NOTE").contains(input.type()))
            throw invalid();
        String t = tenant(context);
        lockProfile(t, profile);
        UUID result = id();
        db.update("INSERT INTO crm_activity (tenant_id, id, profile_id, activity_type, note, actor_id) VALUES (?, ?, ?, ?, ?, ?)",
                t, str(result), str(profile), input.type(), text(input.note(), 2000), str(context.actorId()));
        return result;
    }

    public UUID followup(TenantContext context, UUID profile, FollowupInput input) {
        permit(context, true);
        if (input == null || input.dueAt() == null) throw invalid();
        String t = tenant(context);
        lockProfile(t, profile);
        if (input.assigneeId() != null) require("SELECT user_id FROM tenant_membership WHERE tenant_id = ? AND user_id = ? AND active = TRUE",
                t, str(input.assigneeId()));
        UUID result = id();
        db.update("""
                INSERT INTO crm_followup (tenant_id, id, profile_id, title, due_at, assignee_id, status, created_by)
                VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?)
                """, t, str(result), str(profile), text(input.title(), 200), Timestamp.from(input.dueAt()),
                input.assigneeId() == null ? null : str(input.assigneeId()), str(context.actorId()));
        return result;
    }

    public void close(TenantContext context, UUID followup, boolean cancel) {
        permit(context, true);
        String t = tenant(context), target = cancel ? "CANCELLED" : "DONE";
        Object[] row = require("SELECT status FROM crm_followup WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(followup));
        if (target.equals(row[0])) return;
        if (!"OPEN".equals(row[0])) throw conflict("Follow-up is already closed");
        db.update("UPDATE crm_followup SET status = ?, closed_by = ?, closed_at = CURRENT_TIMESTAMP(6) WHERE tenant_id = ? AND id = ?",
                target, str(context.actorId()), t, str(followup));
    }

    public UUID segment(TenantContext context, String name) {
        permit(context, true);
        String t = tenant(context), n = text(name, 100);
        if (db.count("SELECT COUNT(*) FROM crm_segment WHERE tenant_id = ? AND name = ?", t, n) > 0)
            throw conflict("Segment already exists");
        UUID result = id();
        db.update("INSERT INTO crm_segment (tenant_id, id, name) VALUES (?, ?, ?)", t, str(result), n);
        return result;
    }

    public void segmentMembership(TenantContext context, UUID profile, UUID segment, boolean add) {
        permit(context, true);
        String t = tenant(context);
        lockProfile(t, profile);
        require("SELECT id FROM crm_segment WHERE tenant_id = ? AND id = ?", t, parent(segment));
        if (add) db.update("""
                INSERT INTO crm_profile_segment (tenant_id, profile_id, segment_id) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE segment_id = segment_id
                """, t, str(profile), str(segment));
        else db.update("DELETE FROM crm_profile_segment WHERE tenant_id = ? AND profile_id = ? AND segment_id = ?",
                t, str(profile), str(segment));
    }

    public UUID consent(TenantContext context, UUID profile, ConsentInput input) {
        permit(context, true);
        if (input == null || input.channel() == null || !List.of("SMS", "EMAIL", "PHONE").contains(input.channel())) throw invalid();
        String t = tenant(context);
        lockProfile(t, profile);
        UUID result = id();
        db.update("""
                INSERT INTO crm_consent (tenant_id, id, profile_id, channel, purpose, granted, evidence, actor_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, t, str(result), str(profile), input.channel(), text(input.purpose(), 80), input.granted(),
                text(input.evidence(), 500), str(context.actorId()));
        return result;
    }

    public UUID ticket(TenantContext context, UUID profile, TicketInput input) {
        permit(context, true);
        if (input == null) throw invalid();
        String t = tenant(context);
        lockProfile(t, profile);
        UUID result = id();
        db.update("""
                INSERT INTO crm_ticket (tenant_id, id, profile_id, subject, description, status, created_by)
                VALUES (?, ?, ?, ?, ?, 'OPEN', ?)
                """, t, str(result), str(profile), text(input.subject(), 200), text(input.description(), 1000000), str(context.actorId()));
        return result;
    }

    public void closeTicket(TenantContext context, UUID ticket) {
        permit(context, true);
        String t = tenant(context);
        Object[] row = require("SELECT status FROM crm_ticket WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(ticket));
        if ("CLOSED".equals(row[0])) return;
        db.update("UPDATE crm_ticket SET status = 'CLOSED', closed_by = ?, closed_at = CURRENT_TIMESTAMP(6) WHERE tenant_id = ? AND id = ?",
                str(context.actorId()), t, str(ticket));
    }

    public List<Map<String, Object>> list(TenantContext context, String resource, UUID parent) {
        permit(context, false);
        String t = tenant(context);
        return switch (resource) {
            case "profiles" -> rows("SELECT id, party_type, party_id, display_name, lifecycle, created_at FROM crm_profile WHERE tenant_id = ? ORDER BY display_name",
                    "id partyType partyId displayName lifecycle createdAt", t);
            case "activities" -> rows("SELECT id, activity_type, note, actor_id, occurred_at FROM crm_activity WHERE tenant_id = ? AND profile_id = ? ORDER BY occurred_at DESC, id DESC",
                    "id type note actorId occurredAt", t, parent(parent));
            case "followups" -> rows("SELECT id, title, due_at, assignee_id, status, closed_by, closed_at FROM crm_followup WHERE tenant_id = ? AND profile_id = ? ORDER BY due_at",
                    "id title dueAt assigneeId status closedBy closedAt", t, parent(parent));
            case "due" -> rows("SELECT id, profile_id, title, due_at, assignee_id FROM crm_followup WHERE tenant_id = ? AND status = 'OPEN' AND due_at <= CURRENT_TIMESTAMP(6) ORDER BY due_at LIMIT 500",
                    "id profileId title dueAt assigneeId", t);
            case "segments" -> rows("SELECT id, name FROM crm_segment WHERE tenant_id = ? ORDER BY name", "id name", t);
            case "profile-segments" -> rows("""
                    SELECT s.id, s.name FROM crm_profile_segment p JOIN crm_segment s ON s.tenant_id = p.tenant_id AND s.id = p.segment_id
                    WHERE p.tenant_id = ? AND p.profile_id = ? ORDER BY s.name
                    """, "id name", t, parent(parent));
            case "consents" -> rows("""
                    SELECT id, channel, purpose, granted, evidence, actor_id, recorded_at FROM crm_consent
                    WHERE tenant_id = ? AND profile_id = ? ORDER BY recorded_at DESC, id DESC
                    """, "id channel purpose granted evidence actorId recordedAt", t, parent(parent));
            case "tickets" -> rows("""
                    SELECT id, subject, description, status, created_by, created_at, closed_by, closed_at
                    FROM crm_ticket WHERE tenant_id = ? AND profile_id = ? ORDER BY created_at DESC, id DESC
                    """, "id subject description status createdBy createdAt closedBy closedAt", t, parent(parent));
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    private Object[] lockProfile(String t, UUID id) {
        return require("SELECT party_type, party_id FROM crm_profile WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(id));
    }
    private void permit(TenantContext c, boolean write) {
        if (c == null || !authorization.hasTenantWidePermission(c.tenantId(), c.actorId(), "crm", write ? "crm.manage" : "crm.read"))
            throw new AccessDeniedException("Operation denied");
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
    private static String text(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw invalid();
        return value.strip();
    }
    private static String tenant(TenantContext c) { return c.tenantId().toString(); }
    private static String str(UUID id) { return id.toString(); }
    private static String parent(UUID id) { if (id == null) throw invalid(); return str(id); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid CRM input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    public record ProfileInput(String partyType, UUID partyId, String displayName, String lifecycle) { }
    public record ActivityInput(String type, String note) { }
    public record FollowupInput(String title, Instant dueAt, UUID assigneeId) { }
    public record ConsentInput(String channel, String purpose, boolean granted, String evidence) { }
    public record TicketInput(String subject, String description) { }
}
