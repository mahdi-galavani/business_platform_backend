package com.weecan.platform.identity;

import com.weecan.platform.audit.SecurityAuditWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** اعتبارنامه و عضویت را بررسی می‌کند، نشست می‌سازد یا باطل می‌کند و ورود و MFA را ممیزی می‌کند. */
public final class AuthenticationService {
    private final JdbcTemplate jdbc;
    private final SecurityAuditWriter audit;
    private final TransactionTemplate transaction;
    private final LoginRateLimiter limiter;
    private final TotpMfaService mfa;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    public AuthenticationService(JdbcTemplate jdbc, SecurityAuditWriter audit, PlatformTransactionManager manager) {
        this(jdbc, audit, manager, new TotpMfaService(jdbc, null));
    }

    public AuthenticationService(JdbcTemplate jdbc, SecurityAuditWriter audit, PlatformTransactionManager manager,
            TotpMfaService mfa) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
        this.limiter = new LoginRateLimiter(jdbc, manager, 10, 3000);
        this.mfa = mfa;
    }

    public TenantContext authenticate(String username, String password, UUID tenantId, UUID correlationId) {
        return authenticate(username, password, tenantId, correlationId, null);
    }

    public TenantContext authenticate(String username, String password, UUID tenantId, UUID correlationId, String mfaCode) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(correlationId, "correlationId");
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Authentication must own its transaction");
        }
        if (!limiter.acquire(username)) {
            transaction.executeWithoutResult(status -> audit.appendAuthentication(tenantId, null, correlationId,
                    SecurityAuditWriter.Outcome.DENIED));
            throw new BadCredentialsException("Invalid credentials");
        }
        boolean validInput = username != null && !username.isBlank() && username.length() <= 200
                && username.matches("[a-zA-Z0-9._@+\\-]{1,200}")
                && password != null && password.getBytes(StandardCharsets.UTF_8).length <= 72;
        var accounts = validInput ? jdbc.query("""
                SELECT id, password_hash, enabled FROM app_user WHERE username = ?
                """, (result, row) -> new Account(UUID.fromString(result.getString("id")),
                    result.getString("password_hash"), result.getBoolean("enabled")), username) : java.util.List.<Account>of();
        Account account = accounts.isEmpty() ? null : accounts.getFirst();
        boolean validHash = account != null && account.passwordHash() != null
                && account.passwordHash().matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}");
        String hash = validHash ? account.passwordHash() : dummyHash;
        boolean matches = encoder.matches(validInput ? password : "invalid", hash);
        boolean accepted = validInput && account != null && account.enabled() && validHash && matches
                && isActiveMembership(tenantId, account.id());
        boolean mfaVerified = false;
        if (accepted && mfa.isEnabled(account.id())) {
            mfaVerified = mfa.verifyEnabled(account.id(), mfaCode);
            accepted = mfaVerified;
        }
        boolean authenticationAccepted = accepted;
        transaction.executeWithoutResult(status -> audit.appendAuthentication(tenantId,
                authenticationAccepted ? account.id() : null, correlationId,
                authenticationAccepted ? SecurityAuditWriter.Outcome.SUCCESS : SecurityAuditWriter.Outcome.DENIED));
        if (!accepted) {
            throw new BadCredentialsException("Invalid credentials");
        }
        return new TenantContext(tenantId, account.id(), mfaVerified);
    }

    public boolean isActive(TenantContext context) {
        Objects.requireNonNull(context, "context");
        return isActiveMembership(context.tenantId(), context.actorId());
    }

    public UUID authenticateExistingAccountForInvitation(String username, String password,
            UUID claimedTenantId, UUID correlationId) {
        return authenticateExistingAccountForInvitation(username, password, claimedTenantId, correlationId, null);
    }

    public UUID authenticateExistingAccountForInvitation(String username, String password,
            UUID claimedTenantId, UUID correlationId, String mfaCode) {
        Objects.requireNonNull(claimedTenantId, "claimedTenantId");
        Objects.requireNonNull(correlationId, "correlationId");
        if (!limiter.acquire(username)) {
            transaction.executeWithoutResult(status -> audit.appendAuthentication(claimedTenantId, null,
                    correlationId, SecurityAuditWriter.Outcome.DENIED));
            throw new BadCredentialsException("Invalid credentials");
        }
        boolean validInput = username != null && !username.isBlank() && username.length() <= 200
                && username.matches("[a-zA-Z0-9._@+\\-]{1,200}")
                && password != null && password.getBytes(StandardCharsets.UTF_8).length <= 72;
        var accounts = validInput ? jdbc.query("""
                SELECT id, password_hash, enabled FROM app_user WHERE username = ?
                """, (result, row) -> new Account(UUID.fromString(result.getString("id")),
                result.getString("password_hash"), result.getBoolean("enabled")), username) : java.util.List.<Account>of();
        Account account = accounts.isEmpty() ? null : accounts.getFirst();
        boolean validHash = account != null && account.passwordHash() != null
                && account.passwordHash().matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}");
        boolean matches = encoder.matches(validInput ? password : "invalid", validHash ? account.passwordHash() : dummyHash);
        boolean accepted = validInput && account != null && account.enabled() && validHash && matches;
        if (accepted && mfa.isEnabled(account.id())) {
            accepted = mfa.verifyEnabled(account.id(), mfaCode);
        }
        boolean authenticationAccepted = accepted;
        transaction.executeWithoutResult(status -> audit.appendAuthentication(claimedTenantId,
                authenticationAccepted ? account.id() : null, correlationId,
                authenticationAccepted ? SecurityAuditWriter.Outcome.SUCCESS : SecurityAuditWriter.Outcome.DENIED));
        if (!accepted) {
            throw new BadCredentialsException("Invalid credentials");
        }
        return account.id();
    }

    AuthSessionService.IssuedSession createSession(TenantContext context, long durationSeconds) {
        Objects.requireNonNull(context, "context");
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expires = Instant.now().plusSeconds(durationSeconds);
        jdbc.update("""
                INSERT INTO auth_session (token_hash, tenant_id, user_id, expires_at, mfa_verified)
                VALUES (?, ?, ?, ?, ?)
                """, sessionHash(token), context.tenantId().toString(), context.actorId().toString(),
                Timestamp.from(expires), context.mfaVerified());
        return new AuthSessionService.IssuedSession(token, context, expires);
    }

    TenantContext resolveSession(String token) {
        var rows = jdbc.query("""
                SELECT tenant_id, user_id, mfa_verified FROM auth_session
                WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP(6)
                """, (row, index) -> new TenantContext(UUID.fromString(row.getString("tenant_id")),
                UUID.fromString(row.getString("user_id")), row.getBoolean("mfa_verified")), sessionHash(token));
        if (rows.size() != 1 || !isActive(rows.getFirst())) {
            return null;
        }
        return rows.getFirst();
    }

    void revokeSession(String token) {
        jdbc.update("UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6) WHERE token_hash = ? AND revoked_at IS NULL",
                sessionHash(token));
    }

    public void revokeSession(String token, TenantContext context, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        transaction.executeWithoutResult(status -> {
            int rows = jdbc.update("""
                    UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6)
                    WHERE token_hash = ? AND tenant_id = ? AND user_id = ? AND revoked_at IS NULL
                    """, sessionHash(token), context.tenantId().toString(), context.actorId().toString());
            if (rows > 0) {
                audit.appendSessionRevoked(context.tenantId(), context.actorId(), correlationId);
            }
        });
    }

    public void revokeAllSessions(UUID tenantId, UUID userId, UUID actorId, UUID correlationId) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(correlationId);
        transaction.executeWithoutResult(status -> {
            int rows = jdbc.update("""
                    UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6)
                    WHERE tenant_id = ? AND user_id = ? AND revoked_at IS NULL
                    """, tenantId.toString(), userId.toString());
            if (rows > 0) {
                audit.appendSessionRevoked(tenantId, actorId, correlationId);
            }
        });
    }

    public void cleanupExpiredState() {
        transaction.executeWithoutResult(status -> {
            jdbc.update("""
                    DELETE FROM auth_session
                    WHERE expires_at < CURRENT_TIMESTAMP(6) - INTERVAL 1 DAY
                       OR revoked_at < CURRENT_TIMESTAMP(6) - INTERVAL 1 DAY
                    """);
            jdbc.update("DELETE FROM login_rate_limit WHERE window_started_at < CURRENT_TIMESTAMP(6) - INTERVAL 1 DAY");
        });
    }

    public void checkDatabase() {
        jdbc.queryForObject("SELECT 1", Integer.class);
    }

    public String beginMfaEnrollment(TenantContext context, String currentPassword, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        if (!mfa.isAvailable()) {
            throw new IllegalStateException("MFA encryption key is not configured");
        }
        var accounts = jdbc.query("""
                SELECT username, password_hash, enabled FROM app_user WHERE id = ?
                """, (row, index) -> new Account(context.actorId(), row.getString("password_hash"), row.getBoolean("enabled"),
                row.getString("username")), context.actorId().toString());
        Account account = accounts.isEmpty() ? null : accounts.getFirst();
        if (account != null && mfa.isEnabled(account.id())) {
            throw new IllegalArgumentException("MFA is already enabled");
        }
        if (account != null && !limiter.acquire(account.username())) {
            throw new BadCredentialsException("Invalid credentials");
        }
        boolean validHash = account != null && account.passwordHash() != null
                && account.passwordHash().matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}");
        boolean matches = encoder.matches(currentPassword != null
                && currentPassword.getBytes(StandardCharsets.UTF_8).length <= 72 ? currentPassword : "invalid",
                validHash ? account.passwordHash() : dummyHash);
        if (account == null || !account.enabled() || !validHash || !matches
                || !isActiveMembership(context.tenantId(), context.actorId())) {
            throw new BadCredentialsException("Invalid credentials");
        }
        String uri = mfa.beginEnrollment(context.actorId(), account.username());
        transaction.executeWithoutResult(status -> audit.appendMfaEvent(context.tenantId(), context.actorId(),
                correlationId, SecurityAuditWriter.Outcome.SUCCESS));
        return uri;
    }

    public boolean confirmMfaEnrollment(TenantContext context, String code, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        String username = jdbc.query("SELECT username FROM app_user WHERE id = ? AND enabled = TRUE",
                (row, index) -> row.getString(1), context.actorId().toString()).stream().findFirst().orElse(null);
        if (username == null || !limiter.acquire(username)) {
            return false;
        }
        if (!mfa.confirm(context.actorId(), code)) {
            return false;
        }
        transaction.executeWithoutResult(status -> {
            var tenantIds = jdbc.query("SELECT DISTINCT tenant_id FROM auth_session WHERE user_id = ? AND revoked_at IS NULL",
                    (row, index) -> UUID.fromString(row.getString(1)), context.actorId().toString());
            jdbc.update("UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6) WHERE user_id = ? AND revoked_at IS NULL",
                    context.actorId().toString());
            for (UUID tenantId : tenantIds) {
                audit.appendSessionRevoked(tenantId, context.actorId(), correlationId);
            }
            audit.appendMfaEvent(context.tenantId(), context.actorId(), correlationId, SecurityAuditWriter.Outcome.SUCCESS);
        });
        return true;
    }

    private static String sessionHash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private boolean isActiveMembership(UUID tenantId, UUID actorId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM tenant_membership membership
                JOIN tenant ON tenant.id = membership.tenant_id AND tenant.status = 'ACTIVE'
                JOIN app_user ON app_user.id = membership.user_id AND app_user.enabled = TRUE
                WHERE membership.tenant_id = ? AND membership.user_id = ? AND membership.active = TRUE
                """, Integer.class, tenantId.toString(), actorId.toString());
        return count != null && count == 1;
    }

    private record Account(UUID id, String passwordHash, boolean enabled, String username) {
        private Account(UUID id, String passwordHash, boolean enabled) {
            this(id, passwordHash, enabled, null);
        }
    }
}
