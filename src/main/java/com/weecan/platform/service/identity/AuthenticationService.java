package com.weecan.platform.service.identity;

import com.weecan.platform.dao.identity.IdentityQueries;
import com.weecan.platform.model.identity.TenantContext;


import com.weecan.platform.service.audit.SecurityAuditWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** اعتبارنامه و عضویت را بررسی می‌کند، نشست می‌سازد یا باطل می‌کند و ورود و MFA را ممیزی می‌کند. */
public final class AuthenticationService {
    private final IdentityQueries queries;
    private final SecurityAuditWriter audit;
    private final TransactionTemplate transaction;
    private final LoginRateLimiter limiter;
    private final TotpMfaService mfa;
    private final boolean localDefaultAdminMfaBypass;
    private final AuthenticationManager credentials;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom random = new SecureRandom();

    public AuthenticationService(JdbcTemplate jdbc, SecurityAuditWriter audit, PlatformTransactionManager manager) {
        this(new IdentityQueries(jdbc), audit, manager, new TotpMfaService(jdbc, null));
    }

    public AuthenticationService(JdbcTemplate jdbc, SecurityAuditWriter audit, PlatformTransactionManager manager,
            TotpMfaService mfa) {
        this(new IdentityQueries(jdbc), audit, manager, mfa);
    }

    public AuthenticationService(IdentityQueries queries, SecurityAuditWriter audit, PlatformTransactionManager manager,
            TotpMfaService mfa) {
        this(queries, audit, manager, mfa, false);
    }

    public AuthenticationService(IdentityQueries queries, SecurityAuditWriter audit, PlatformTransactionManager manager,
            TotpMfaService mfa, boolean localDefaultAdminMfaBypass) {
        this(queries, audit, manager, mfa, localDefaultAdminMfaBypass,
                credentialsManager(queries, new BCryptPasswordEncoder(12)), new BCryptPasswordEncoder(12));
    }

    public AuthenticationService(IdentityQueries queries, SecurityAuditWriter audit, PlatformTransactionManager manager,
            TotpMfaService mfa, boolean localDefaultAdminMfaBypass, AuthenticationManager credentials,
            PasswordEncoder passwordEncoder) {
        this.queries = Objects.requireNonNull(queries);
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
        this.limiter = new LoginRateLimiter(queries, manager, 10, 3000);
        this.mfa = mfa;
        this.localDefaultAdminMfaBypass = localDefaultAdminMfaBypass;
        this.credentials = Objects.requireNonNull(credentials);
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder);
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
        UUID actorId;
        try {
            actorId = verifyCredentials(username, password);
        } catch (BadCredentialsException invalid) {
            recordAuthenticationFailure(tenantId, correlationId);
            throw invalid;
        }
        boolean accepted = isActiveMembership(tenantId, actorId);
        boolean mfaVerified = false;
        if (accepted && mfa.isEnabled(actorId)) {
            mfaVerified = mfa.verifyEnabled(actorId, mfaCode);
            accepted = mfaVerified;
        } else if (accepted && localDefaultAdminMfaBypass && "admin".equals(username)) {
            mfaVerified = true;
        }
        boolean authenticationAccepted = accepted;
        transaction.executeWithoutResult(status -> audit.appendAuthentication(tenantId,
                authenticationAccepted ? actorId : null, correlationId,
                authenticationAccepted ? SecurityAuditWriter.Outcome.SUCCESS : SecurityAuditWriter.Outcome.DENIED));
        if (!accepted) {
            throw new BadCredentialsException("Invalid credentials");
        }
        return new TenantContext(tenantId, actorId, mfaVerified);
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
        UUID actorId;
        try {
            actorId = verifyCredentials(username, password);
        } catch (BadCredentialsException invalid) {
            recordAuthenticationFailure(claimedTenantId, correlationId);
            throw invalid;
        }
        boolean accepted = true;
        if (mfa.isEnabled(actorId)) {
            accepted = mfa.verifyEnabled(actorId, mfaCode);
        }
        boolean authenticationAccepted = accepted;
        transaction.executeWithoutResult(status -> audit.appendAuthentication(claimedTenantId,
                authenticationAccepted ? actorId : null, correlationId,
                authenticationAccepted ? SecurityAuditWriter.Outcome.SUCCESS : SecurityAuditWriter.Outcome.DENIED));
        if (!accepted) {
            throw new BadCredentialsException("Invalid credentials");
        }
        return actorId;
    }

    AuthSessionService.IssuedSession createSession(TenantContext context, long durationSeconds) {
        Objects.requireNonNull(context, "context");
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expires = Instant.now().plusSeconds(durationSeconds);
        transaction.executeWithoutResult(status -> queries.update("""
                INSERT INTO auth_session (token_hash, tenant_id, user_id, expires_at, mfa_verified)
                VALUES (?, ?, ?, ?, ?)
                """, sessionHash(token), context.tenantId().toString(), context.actorId().toString(),
                expires, context.mfaVerified()));
        return new AuthSessionService.IssuedSession(token, context, expires);
    }

    TenantContext resolveSession(String token) {
        List<TenantContext> contexts = queries.rows("""
                SELECT tenant_id, user_id, mfa_verified FROM auth_session
                WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP(6)
                """, sessionHash(token)).stream().map(row -> new TenantContext(UUID.fromString((String) row[0]),
                UUID.fromString((String) row[1]), Boolean.TRUE.equals(row[2]))).toList();
        if (contexts.size() != 1 || !isActive(contexts.getFirst())) {
            return null;
        }
        return contexts.getFirst();
    }

    void revokeSession(String token) {
        transaction.executeWithoutResult(status -> queries.update(
                "UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6) WHERE token_hash = ? AND revoked_at IS NULL",
                sessionHash(token)));
    }

    public void revokeSession(String token, TenantContext context, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        transaction.executeWithoutResult(status -> {
            int rows = queries.update("""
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
            int rows = queries.update("""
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
            queries.update("""
                    DELETE FROM auth_session
                    WHERE expires_at < CURRENT_TIMESTAMP(6) - INTERVAL 1 DAY
                       OR revoked_at < CURRENT_TIMESTAMP(6) - INTERVAL 1 DAY
                    """);
            queries.update("DELETE FROM login_rate_limit WHERE window_started_at < CURRENT_TIMESTAMP(6) - INTERVAL 1 DAY");
        });
    }

    public void checkDatabase() {
        queries.scalar("SELECT 1");
    }

    public String beginMfaEnrollment(TenantContext context, String currentPassword, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        if (!mfa.isAvailable()) {
            throw new IllegalStateException("MFA encryption key is not configured");
        }
        var accounts = queries.rows("""
                SELECT username, password_hash, enabled FROM app_user WHERE id = ?
                """, context.actorId().toString()).stream().map(row -> new Account(context.actorId(),
                (String) row[1], Boolean.TRUE.equals(row[2]), (String) row[0])).toList();
        Account account = accounts.isEmpty() ? null : accounts.getFirst();
        if (account != null && mfa.isEnabled(account.id())) {
            throw new IllegalArgumentException("MFA is already enabled");
        }
        if (account != null && !limiter.acquire(account.username())) {
            throw new BadCredentialsException("Invalid credentials");
        }
        boolean matches = account != null && account.passwordHash() != null
                && currentPassword != null && currentPassword.getBytes(StandardCharsets.UTF_8).length <= 72
                && passwordEncoder.matches(currentPassword, account.passwordHash());
        if (account == null || !account.enabled() || !matches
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
        String username = queries.rows("SELECT username FROM app_user WHERE id = ? AND enabled = TRUE",
                context.actorId().toString()).stream().findFirst().map(row -> (String) row[0]).orElse(null);
        if (username == null || !limiter.acquire(username)) {
            return false;
        }
        if (!mfa.confirm(context.actorId(), code)) {
            return false;
        }
        transaction.executeWithoutResult(status -> {
            var tenantIds = queries.rows("SELECT DISTINCT tenant_id FROM auth_session WHERE user_id = ? AND revoked_at IS NULL",
                    context.actorId().toString()).stream().map(row -> UUID.fromString((String) row[0])).toList();
            queries.update("UPDATE auth_session SET revoked_at = CURRENT_TIMESTAMP(6) WHERE user_id = ? AND revoked_at IS NULL",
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
        Number count = (Number) queries.scalar("""
                SELECT COUNT(*) FROM tenant_membership membership
                JOIN tenant ON tenant.id = membership.tenant_id AND tenant.status = 'ACTIVE'
                JOIN app_user ON app_user.id = membership.user_id AND app_user.enabled = TRUE
                WHERE membership.tenant_id = ? AND membership.user_id = ? AND membership.active = TRUE
                """, tenantId.toString(), actorId.toString());
        return count.longValue() == 1;
    }

    private UUID verifyCredentials(String username, String password) {
        boolean validUsername = username != null && !username.isBlank() && username.length() <= 200
                && username.matches("[a-zA-Z0-9._@+\\-]{1,200}");
        boolean validPassword = password != null && password.getBytes(StandardCharsets.UTF_8).length <= 72;
        if (!validUsername || !validPassword) {
            // Keep malformed and unknown credentials on the same failure path without passing oversized values to BCrypt.
            try {
                credentials.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                        validUsername ? username : "invalid-input", validPassword ? password : "invalid-input"));
            } catch (AuthenticationException ignored) {
                // The public response is intentionally identical for all invalid credentials.
            }
            throw new BadCredentialsException("Invalid credentials");
        }
        try {
            Object principal = credentials.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(username, password)).getPrincipal();
            if (principal instanceof IdentityUserPrincipal user) return user.userId();
            throw new BadCredentialsException("Invalid credentials");
        } catch (AuthenticationException invalid) {
            throw new BadCredentialsException("Invalid credentials");
        }
    }

    private void recordAuthenticationFailure(UUID tenantId, UUID correlationId) {
        transaction.executeWithoutResult(status -> audit.appendAuthentication(tenantId, null, correlationId,
                SecurityAuditWriter.Outcome.DENIED));
    }

    private static AuthenticationManager credentialsManager(IdentityQueries queries, PasswordEncoder passwordEncoder) {
        UserDetailsService userDetails = new IdentityUserDetailsService(queries);
        var provider = new DaoAuthenticationProvider(userDetails);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    private record Account(UUID id, String passwordHash, boolean enabled, String username) {
        private Account(UUID id, String passwordHash, boolean enabled) {
            this(id, passwordHash, enabled, null);
        }
    }
}
