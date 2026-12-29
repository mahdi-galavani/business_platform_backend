package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * layers:
 *  1. POST /api/v1/auth/login  ->  verify username/password + active membership  ->  issue opaque bearer token (stored hashed in auth_session)
 *  2. BearerAuthFilter reads Authorization: Bearer <token>, validates against DB on every request, sets Spring Security context.
 *
 * پس از لاگین، کلاینت توکن را در هدر Authorization می‌فرستد و در هر سرویس بعدی توکن بررسی می‌شود.
 */
@Service
public final class AuthService {
    private static final long SESSION_SECONDS = 1800; // 30 minute
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final SecureRandom random = new SecureRandom();

    public AuthService(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.transaction = new TransactionTemplate(Objects.requireNonNull(manager));
    }

    /**
     * Validate credentials and issue a bearer token.
     */
    public String login(String username, String password, UUID tenantId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Account account = authenticate(username, password);
        requireActiveMembership(account.id(), tenantId);
        return issueSession(account.id(), tenantId);
    }

    /** Resolves the organization automatically when an account belongs to exactly one active tenant. */
    public LoginResult login(String username, String password) {
        Account account = authenticate(username, password);
        List<String> memberships = jdbc.query("""
                SELECT m.tenant_id FROM tenant_membership m JOIN tenant t ON t.id = m.tenant_id
                WHERE m.user_id = ? AND m.active = TRUE AND t.status = 'ACTIVE' ORDER BY m.tenant_id
                """, (rs, rowNum) -> rs.getString(1), account.id());
        if (memberships.size() != 1) throw new BadCredentialsException("Invalid credentials");
        UUID tenantId = UUID.fromString(memberships.getFirst());
        return new LoginResult(issueSession(account.id(), tenantId), tenantId);
    }

    private Account authenticate(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isBlank())
            throw new BadCredentialsException("Invalid credentials");
        List<Account> accounts = jdbc.query(
                "SELECT id, password_hash, enabled FROM app_user WHERE username = ?",
                (rs, rowNum) -> new Account(rs.getString("id"), rs.getString("password_hash"), rs.getBoolean("enabled")),
                username.strip());
        if (accounts.size() != 1 || !accounts.getFirst().enabled()
                || !encoder.matches(password, accounts.getFirst().passwordHash())) {
            throw new BadCredentialsException("Invalid credentials");
        }
        return accounts.getFirst();
    }

    private void requireActiveMembership(String userId, UUID tenantId) {
        Number memberCount = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM tenant_membership m
                JOIN tenant t ON t.id = m.tenant_id AND t.status = 'ACTIVE'
                WHERE m.tenant_id = ? AND m.user_id = ? AND m.active = TRUE
                """,
                Integer.class, tenantId.toString(), userId);
        if (memberCount == null || memberCount.intValue() != 1) {
            throw new BadCredentialsException("Invalid credentials");
        }
    }

    private String issueSession(String userId, UUID tenantId) {
        String token = randomToken();
        String tokenHash = sha256(token);
        Instant expires = Instant.now().plusSeconds(SESSION_SECONDS);

        transaction.executeWithoutResult(status -> jdbc.update(
                "INSERT INTO auth_session (token_hash, tenant_id, user_id, expires_at, mfa_verified) VALUES (?, ?, ?, ?, FALSE)",
                tokenHash, tenantId.toString(), userId, Timestamp.from(expires)));
        return token;
    }

    /**
     * Resolve bearer token to TenantContext. Returns null if invalid/expired/revoked.
     */
    public TenantContext resolve(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String tokenHash = sha256(token);

        List<Object[]> rows = jdbc.query(
                """
                SELECT tenant_id, user_id, mfa_verified FROM auth_session
                WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP(6)
                """,
                (rs, rowNum) -> new Object[] { rs.getString("tenant_id"), rs.getString("user_id"), rs.getBoolean("mfa_verified") },
                tokenHash);

        if (rows.size() != 1) {
            return null;
        }

        Object[] row = rows.get(0);
        UUID tenantId = UUID.fromString((String) row[0]);
        UUID userId = UUID.fromString((String) row[1]);
        boolean mfaVerified = (boolean) row[2];

        // Recheck tenant and membership on every request so suspended tenants or revoked members lose access immediately.
        Number memberCount = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM tenant_membership m
                JOIN tenant t ON t.id = m.tenant_id AND t.status = 'ACTIVE'
                WHERE m.tenant_id = ? AND m.user_id = ? AND m.active = TRUE
                """,
                Integer.class, tenantId.toString(), userId.toString());

        if (memberCount == null || memberCount.intValue() != 1) {
            return null;
        }

        return new TenantContext(tenantId, userId, mfaVerified);
    }

    /** Returns the login name of an account, or null when it does not exist. */
    public String username(UUID userId) {
        List<String> rows = jdbc.query("SELECT username FROM app_user WHERE id = ?",
                (rs, rowNum) -> rs.getString(1), userId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** Revoke a single bearer token. */
    public void revoke(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        jdbc.update("UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6) WHERE token_hash = ? AND revoked_at IS NULL",
                sha256(token));
    }

    /** Revoke all sessions for a user in a tenant. */
    public void revokeAll(UUID tenantId, UUID userId) {
        jdbc.update("UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6) WHERE tenant_id = ? AND user_id = ? AND revoked_at IS NULL",
                tenantId.toString(), userId.toString());
    }

    /** Used by health endpoint. */
    public void checkDatabase() throws DataAccessException {
        jdbc.queryForObject("SELECT 1", Integer.class);
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private record Account(String id, String passwordHash, boolean enabled) { }
    public record LoginResult(String accessToken, UUID tenantId) { }
}
