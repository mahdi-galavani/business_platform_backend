package com.weecan.platform.service.notifications;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** قالب، تنظیم ارائه‌دهنده و درخواست ارسال اعلان را ثبت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class NotificationService {
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{([a-zA-Z][a-zA-Z0-9_]*)\\}\\}");
    private final JpaQueries db;
    private final AuthorizationService authorization;

    public NotificationService(JpaQueries db, AuthorizationService authorization) {
        this.db = db;
        this.authorization = authorization;
    }

    public void configure(TenantContext context, ConfigInput input) {
        permit(context, true);
        if (input == null || input.dailyLimit() < 1 || input.maxAttempts() < 1 || input.maxAttempts() > 10) throw invalid();
        String channel = channel(input.channel()), provider = key(input.providerKey()), t = tenant(context);
        db.update("""
                INSERT INTO notification_provider_config (tenant_id, channel, provider_key, enabled, daily_limit, max_attempts)
                VALUES (?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE provider_key = VALUES(provider_key),
                enabled = VALUES(enabled), daily_limit = VALUES(daily_limit), max_attempts = VALUES(max_attempts),
                failure_count = 0, circuit_until = NULL
                """, t, channel, provider, input.enabled(), input.dailyLimit(), input.maxAttempts());
    }

    public long template(TenantContext context, TemplateInput input) {
        permit(context, true);
        if (input == null || input.audience() == null || !List.of("TRANSACTIONAL", "CONSENT_REQUIRED").contains(input.audience())) throw invalid();
        String t = tenant(context), key = key(input.key()), channel = channel(input.channel()), body = text(input.body(), 1500);
        validateTemplate(body);
        db.update("""
                INSERT INTO notification_template_key (tenant_id, template_key, channel) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE template_key = template_key
                """, t, key, channel);
        require("SELECT template_key FROM notification_template_key WHERE tenant_id = ? AND template_key = ? AND channel = ? FOR UPDATE",
                t, key, channel);
        long revision = db.count("""
                SELECT COALESCE(MAX(revision_number), 0) FROM notification_template
                WHERE tenant_id = ? AND template_key = ? AND channel = ?
                """, t, key, channel) + 1;
        db.update("""
                INSERT INTO notification_template (tenant_id, template_key, channel, revision_number, body, audience, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, t, key, channel, revision, body, input.audience(), str(context.actorId()));
        return revision;
    }

    public UUID enqueue(TenantContext context, MessageInput input) {
        permit(context, true);
        if (input == null || input.requestId() == null) throw invalid();
        String t = tenant(context), channel = channel(input.channel()), key = key(input.templateKey());
        String recipient = text(input.recipient(), 254);
        String purpose = input.consentPurpose() == null ? null : text(input.consentPurpose(), 80);
        Map<String, String> values = variables(input.variables());
        String payload = payload(key, channel, recipient, str(input.profileId()), purpose, str(input.referenceId()),
                input.sendAt() == null ? null : input.sendAt().toString(), values);
        // قفل تنظیم کانال، درخواست‌های هم‌زمان همین کانال را مرتب می‌کند.
        Object[] config = require("""
                SELECT provider_key, enabled FROM notification_provider_config WHERE tenant_id = ? AND channel = ? FOR UPDATE
                """, t, channel);
        List<Object[]> prior = db.list("SELECT id, request_payload FROM notification_message WHERE tenant_id = ? AND request_id = ?",
                row -> row, t, str(input.requestId()));
        if (!prior.isEmpty()) {
            if (!payload.equals(prior.getFirst()[1])) throw conflict("Request identifier already used");
            return UUID.fromString((String) prior.getFirst()[0]);
        }
        if (!Boolean.TRUE.equals(config[1])) throw conflict("Notification channel is disabled");
        Object[] template = require("""
                SELECT revision_number, body, audience FROM notification_template
                WHERE tenant_id = ? AND template_key = ? AND channel = ? ORDER BY revision_number DESC LIMIT 1
                """, t, key, channel);
        if (input.profileId() != null) require("SELECT id FROM crm_profile WHERE tenant_id = ? AND id = ?", t, str(input.profileId()));
        if ("CONSENT_REQUIRED".equals(template[2]) && !consented(db, t, str(input.profileId()), channel, purpose))
            throw conflict("Current consent is required");
        String body = render((String) template[1], values);
        if (body.length() > 1500) throw invalid();
        UUID result = UuidCreator.getTimeOrderedEpoch();
        db.update("""
                INSERT INTO notification_message (tenant_id, id, request_id, template_key, channel, template_revision,
                provider_key, recipient, body, request_payload, profile_id, consent_purpose, reference_id, status, next_attempt_at, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)
                """, t, str(result), str(input.requestId()), key, channel, template[0], config[0], recipient, body, payload,
                str(input.profileId()), purpose, str(input.referenceId()), Timestamp.from(input.sendAt() == null ? Instant.now() : input.sendAt()),
                str(context.actorId()));
        return result;
    }

    public List<Map<String, Object>> list(TenantContext context, String resource, UUID parent) {
        permit(context, false);
        String t = tenant(context);
        return switch (resource) {
            case "providers" -> rows("""
                    SELECT channel, provider_key, enabled, daily_limit, max_attempts, failure_count, circuit_until
                    FROM notification_provider_config WHERE tenant_id = ? ORDER BY channel
                    """, "channel providerKey enabled dailyLimit maxAttempts failureCount circuitUntil", t);
            case "templates" -> rows("""
                    SELECT template_key, channel, revision_number, body, audience, created_at FROM notification_template
                    WHERE tenant_id = ? ORDER BY template_key, channel, revision_number DESC
                    """, "key channel revision body audience createdAt", t);
            case "messages" -> rows("""
                    SELECT id, template_key, channel, provider_key, status, attempts, next_attempt_at, last_error, created_at
                    FROM notification_message WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 500
                    """, "id templateKey channel providerKey status attempts nextAttemptAt lastError createdAt", t);
            case "attempts" -> rows("""
                    SELECT attempt_number, outcome, result_code, occurred_at FROM notification_attempt
                    WHERE tenant_id = ? AND message_id = ? ORDER BY attempt_number
                    """, "attempt outcome code occurredAt", t, requiredId(parent));
            case "usage" -> rows("""
                    SELECT channel, provider_key, status, COUNT(*) AS message_count FROM notification_message
                    WHERE tenant_id = ? GROUP BY channel, provider_key, status
                    """, "channel providerKey status count", t);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    public void cancel(TenantContext context, UUID message) {
        permit(context, true);
        String t = tenant(context);
        Object[] row = require("SELECT status FROM notification_message WHERE tenant_id = ? AND id = ? FOR UPDATE", t, requiredId(message));
        if ("CANCELLED".equals(row[0])) return;
        if (!List.of("PENDING", "RETRY").contains(row[0])) throw conflict("Message cannot be cancelled");
        db.update("""
                UPDATE notification_message SET status = 'CANCELLED', last_error = 'CANCELLED_BY_OPERATOR',
                completed_at = CURRENT_TIMESTAMP(6) WHERE tenant_id = ? AND id = ?
                """, t, str(message));
    }

    static boolean consented(JpaQueries db, String t, String profile, String channel, String purpose) {
        if (profile == null || purpose == null) return false;
        List<Object[]> rows = db.list("""
                SELECT granted FROM crm_consent WHERE tenant_id = ? AND profile_id = ? AND channel = ? AND purpose = ?
                ORDER BY recorded_at DESC, id DESC LIMIT 1
                """, row -> row, t, profile, channel, purpose);
        return !rows.isEmpty() && Boolean.TRUE.equals(rows.getFirst()[0]);
    }

    private static Map<String, String> variables(Map<String, String> input) {
        if (input == null) return Map.of();
        if (input.size() > 30) throw invalid();
        Map<String, String> result = new TreeMap<>();
        input.forEach((k,v) -> {
            if (k == null || !k.matches("[a-zA-Z][a-zA-Z0-9_]{0,49}") || v == null || v.length() > 500) throw invalid();
            result.put(k, v);
        });
        return result;
    }
    static String render(String template, Map<String, String> values) {
        validateTemplate(template);
        Matcher matcher = VARIABLE.matcher(template);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value == null) throw invalid();
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }
    private static void validateTemplate(String value) {
        String remaining = VARIABLE.matcher(value).replaceAll("");
        if (remaining.contains("{{") || remaining.contains("}}")) throw invalid();
    }
    private static String payload(Object... fields) {
        StringBuilder result = new StringBuilder();
        for (Object field : fields) {
            if (field instanceof Map<?,?> map) {
                result.append("M").append(map.size()).append(':');
                map.forEach((k,v) -> { append(result, k); append(result, v); });
            } else append(result, field);
        }
        return result.toString();
    }
    private static void append(StringBuilder out, Object value) {
        if (value == null) out.append("-1:");
        else { String s = value.toString(); out.append(s.length()).append(':').append(s); }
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
    private void permit(TenantContext c, boolean write) {
        if (c == null || !authorization.hasTenantWidePermission(c.tenantId(), c.actorId(), "notifications",
                write ? "notifications.manage" : "notifications.read")) throw new AccessDeniedException("Operation denied");
    }
    private static String channel(String value) {
        if (value == null || !List.of("SMS", "EMAIL").contains(value)) throw invalid();
        return value;
    }
    private static String key(String value) {
        if (value == null || !value.matches("[a-z][a-z0-9_.-]{0,79}")) throw invalid();
        return value;
    }
    private static String text(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw invalid();
        return value.strip();
    }
    private static String tenant(TenantContext c) { return c.tenantId().toString(); }
    private static String str(UUID id) { return id == null ? null : id.toString(); }
    private static String requiredId(UUID id) { if (id == null) throw invalid(); return str(id); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid notification input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }

    public record ConfigInput(String channel, String providerKey, boolean enabled, int dailyLimit, int maxAttempts) { }
    public record TemplateInput(String key, String channel, String body, String audience) { }
    public record MessageInput(UUID requestId, String templateKey, String channel, String recipient,
            UUID profileId, String consentPurpose, Map<String, String> variables, UUID referenceId, Instant sendAt) { }
}
