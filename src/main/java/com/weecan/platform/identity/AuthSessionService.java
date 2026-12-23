package com.weecan.platform.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public final class AuthSessionService {
    private static final long SESSION_SECONDS = 1800;
    private final JdbcTemplate jdbc;
    private final AuthenticationService authentication;
    private final TransactionTemplate transaction;
    private final SecureRandom random = new SecureRandom();

    public AuthSessionService(JdbcTemplate jdbc, AuthenticationService authentication,
            PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.authentication = authentication;
        this.transaction = new TransactionTemplate(manager);
    }

    public IssuedSession create(String username, String password, UUID tenantId, UUID correlationId) {
        TenantContext context = authentication.authenticate(username, password, tenantId, correlationId);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String hash = hash(token);
        Instant expires = Instant.now().plusSeconds(SESSION_SECONDS);
        jdbc.update("INSERT INTO auth_session (token_hash, tenant_id, user_id, expires_at) VALUES (?, ?, ?, ?)",
                hash, context.tenantId().toString(), context.actorId().toString(), expires);
        return new IssuedSession(token, context, expires);
    }

    public TenantContext resolve(String token) {
        if (token == null || token.length() > 128 || !token.matches("[A-Za-z0-9_-]{40,64}")) {
            return null;
        }
        var rows = jdbc.query("""
                SELECT tenant_id, user_id FROM auth_session
                WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP(6)
                """, (row, index) -> new TenantContext(UUID.fromString(row.getString("tenant_id")),
                UUID.fromString(row.getString("user_id"))), hash(token));
        if (rows.size() != 1 || !authentication.isActive(rows.getFirst())) {
            return null;
        }
        return rows.getFirst();
    }

    public void revoke(String token) {
        if (token == null || token.length() > 128 || !token.matches("[A-Za-z0-9_-]{40,64}")) {
            return;
        }
        jdbc.update("UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6) WHERE token_hash = ? AND revoked_at IS NULL", hash(token));
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public record IssuedSession(String token, TenantContext context, Instant expiresAt) {
        public IssuedSession {
            Objects.requireNonNull(token);
            Objects.requireNonNull(context);
            Objects.requireNonNull(expiresAt);
        }
    }
}
