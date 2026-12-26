package com.weecan.platform.service.notifications;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.dao.JpaQueries;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** پیام‌های آماده را اجاره می‌کند و نتیجه هر تلاش را در تراکنش جدا ثبت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class NotificationQueue {
    private final JpaQueries db;
    public NotificationQueue(JpaQueries db) { this.db = db; }

    public Claim claim() {
        for (int skipped = 0; skipped < 20; skipped++) {
            List<Object[]> candidates = db.list("""
                    SELECT m.tenant_id, m.id, m.channel, m.provider_key, m.recipient, m.body, m.profile_id,
                        m.consent_purpose, m.attempts, m.status, t.audience
                    FROM notification_message m JOIN notification_template t
                      ON t.tenant_id = m.tenant_id AND t.template_key = m.template_key AND t.channel = m.channel
                      AND t.revision_number = m.template_revision
                    WHERE (m.status IN ('PENDING', 'RETRY') AND m.next_attempt_at <= CURRENT_TIMESTAMP(6))
                       OR (m.status = 'PROCESSING' AND m.lease_until <= CURRENT_TIMESTAMP(6))
                    ORDER BY m.next_attempt_at, m.id LIMIT 1 FOR UPDATE SKIP LOCKED
                    """, row -> row);
            if (candidates.isEmpty()) return null;
            Object[] m = candidates.getFirst();
            String tenant = (String) m[0], id = (String) m[1], channel = (String) m[2], provider = (String) m[3];
            int attempts = ((Number) m[8]).intValue();
            if ("PROCESSING".equals(m[9])) attempt(tenant, id, attempts, "EXPIRED", "LEASE_EXPIRED");
            List<Object[]> configs = db.list("""
                    SELECT provider_key, enabled, daily_limit, max_attempts, circuit_until FROM notification_provider_config
                    WHERE tenant_id = ? AND channel = ? FOR UPDATE
                    """, row -> row, tenant, channel);
            if (configs.isEmpty() || !provider.equals(configs.getFirst()[0])) {
                cancel(tenant, id, "PROVIDER_CHANGED");
                continue;
            }
            Object[] config = configs.getFirst();
            if (!Boolean.TRUE.equals(config[1]) || db.count("""
                    SELECT COUNT(*) FROM tenant_module tm JOIN tenant t ON t.id = tm.tenant_id
                    WHERE tm.tenant_id = ? AND tm.module_key = 'notifications' AND tm.enabled = TRUE AND t.status = 'ACTIVE'
                    """, tenant) == 0) {
                defer(tenant, id, 60, "CHANNEL_PAUSED");
                continue;
            }
            if ("CONSENT_REQUIRED".equals(m[10])
                    && !NotificationService.consented(db, tenant, (String) m[6], channel, (String) m[7])) {
                cancel(tenant, id, "CONSENT_WITHDRAWN");
                continue;
            }
            if (attempts >= ((Number) config[3]).intValue()) {
                db.update("""
                        UPDATE notification_message SET status = 'DEAD', last_error = 'ATTEMPTS_EXHAUSTED',
                        lease_token = NULL, lease_until = NULL, completed_at = CURRENT_TIMESTAMP(6) WHERE tenant_id = ? AND id = ?
                        """, tenant, id);
                continue;
            }
            if (config[4] != null && db.count("""
                    SELECT COUNT(*) FROM notification_provider_config WHERE tenant_id = ? AND channel = ?
                    AND circuit_until > CURRENT_TIMESTAMP(6)
                    """, tenant, channel) > 0) {
                defer(tenant, id, 60, "CIRCUIT_OPEN");
                continue;
            }
            long sent = db.count("""
                    SELECT COUNT(*) FROM notification_message WHERE tenant_id = ? AND channel = ?
                    AND ((status IN ('SENT', 'SIMULATED') AND completed_at >= CURRENT_DATE) OR status = 'PROCESSING')
                    """, tenant, channel);
            if (sent >= ((Number) config[2]).longValue()) {
                db.update("""
                        UPDATE notification_message SET status = 'RETRY', next_attempt_at = DATE_ADD(CURRENT_DATE, INTERVAL 1 DAY),
                        lease_token = NULL, lease_until = NULL, last_error = 'DAILY_LIMIT' WHERE tenant_id = ? AND id = ?
                        """, tenant, id);
                continue;
            }
            UUID token = UuidCreator.getTimeOrderedEpoch();
            db.update("""
                    UPDATE notification_message SET status = 'PROCESSING', attempts = attempts + 1, lease_token = ?,
                    lease_until = DATE_ADD(CURRENT_TIMESTAMP(6), INTERVAL 2 MINUTE) WHERE tenant_id = ? AND id = ?
                    """, token.toString(), tenant, id);
            return new Claim(UUID.fromString(tenant), UUID.fromString(id), token, channel, provider,
                    (String) m[4], (String) m[5], attempts + 1);
        }
        return null;
    }

    public void finish(Claim claim, NotificationProvider.Delivery delivery) {
        String tenant = claim.tenantId().toString(), id = claim.messageId().toString();
        List<Object[]> rows = db.list("""
                SELECT status, lease_token, attempts FROM notification_message WHERE tenant_id = ? AND id = ? FOR UPDATE
                """, row -> row, tenant, id);
        if (rows.isEmpty() || !"PROCESSING".equals(rows.getFirst()[0])
                || !claim.token().toString().equals(rows.getFirst()[1])) return;
        Object[] config = db.list("""
                SELECT provider_key, max_attempts, failure_count FROM notification_provider_config
                WHERE tenant_id = ? AND channel = ? FOR UPDATE
                """, row -> row, tenant, claim.channel()).getFirst();
        boolean sameProvider = claim.provider().equals(config[0]);
        String code = bounded(delivery.code(), 100), reference = bounded(delivery.reference(), 200);
        if (delivery.accepted()) {
            String status = delivery.simulated() ? "SIMULATED" : "SENT";
            attempt(tenant, id, claim.attempt(), status, code);
            db.update("""
                    UPDATE notification_message SET status = ?, provider_reference = ?, last_error = NULL,
                    completed_at = CURRENT_TIMESTAMP(6), lease_token = NULL, lease_until = NULL WHERE tenant_id = ? AND id = ?
                    """, status, reference, tenant, id);
            if (sameProvider) db.update("""
                    UPDATE notification_provider_config SET failure_count = 0, circuit_until = NULL WHERE tenant_id = ? AND channel = ?
                    """, tenant, claim.channel());
            return;
        }
        int failures = ((Number) config[2]).intValue() + 1;
        if (sameProvider) db.update("""
                UPDATE notification_provider_config SET failure_count = ?,
                circuit_until = CASE WHEN ? >= 5 THEN DATE_ADD(CURRENT_TIMESTAMP(6), INTERVAL 1 MINUTE) ELSE NULL END
                WHERE tenant_id = ? AND channel = ?
                """, failures, failures, tenant, claim.channel());
        boolean retry = delivery.retryable() && claim.attempt() < ((Number) config[1]).intValue() && sameProvider;
        String status = retry ? "RETRY" : "DEAD";
        attempt(tenant, id, claim.attempt(), status, code);
        if (retry) {
            long delay = Math.min(3600, 10L << Math.min(claim.attempt() - 1, 9));
            db.update("""
                    UPDATE notification_message SET status = 'RETRY', last_error = ?, next_attempt_at = ?,
                    lease_token = NULL, lease_until = NULL WHERE tenant_id = ? AND id = ?
                    """, code, Timestamp.from(Instant.now().plusSeconds(delay)), tenant, id);
        } else db.update("""
                UPDATE notification_message SET status = 'DEAD', last_error = ?, completed_at = CURRENT_TIMESTAMP(6),
                lease_token = NULL, lease_until = NULL WHERE tenant_id = ? AND id = ?
                """, code, tenant, id);
    }

    private void attempt(String t, String id, int number, String outcome, String code) {
        db.update("""
                INSERT INTO notification_attempt (tenant_id, message_id, attempt_number, outcome, result_code)
                VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE attempt_number = attempt_number
                """, t, id, number, outcome, code);
    }
    private void cancel(String t, String id, String reason) {
        db.update("""
                UPDATE notification_message SET status = 'CANCELLED', last_error = ?, completed_at = CURRENT_TIMESTAMP(6),
                lease_token = NULL, lease_until = NULL WHERE tenant_id = ? AND id = ?
                """, reason, t, id);
    }
    private void defer(String t, String id, int seconds, String reason) {
        db.update("""
                UPDATE notification_message SET status = 'RETRY', last_error = ?, next_attempt_at = ?,
                lease_token = NULL, lease_until = NULL WHERE tenant_id = ? AND id = ?
                """, reason, Timestamp.from(Instant.now().plusSeconds(seconds)), t, id);
    }
    private static String bounded(String value, int max) {
        return value == null ? null : value.substring(0, Math.min(value.length(), max));
    }
    public record Claim(UUID tenantId, UUID messageId, UUID token, String channel, String provider,
            String recipient, String body, int attempt) { }
}
