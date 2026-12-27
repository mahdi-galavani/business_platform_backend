package com.weecan.platform.service.tenant;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.audit.SecurityAuditWriter;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.identity.AuthenticationService;
import com.weecan.platform.dao.JpaQueries;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** دعوت‌های یک‌بارمصرف tenant را می‌سازد، لغو می‌کند و پذیرش دعوت را به عضویت و نقش تبدیل می‌کند. */
@Service
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
public class TenantInvitationService {
    private static final long INVITATION_SECONDS = 86400;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder(12);
    private final JpaQueries queries;
    private final AuthorizationService authorization;
    private final AuditWriter audit;
    private final SecurityAuditWriter securityAudit;
    private final AuthenticationService authentication;
    private final TransactionTemplate transaction;

    public TenantInvitationService(JpaQueries queries, AuthorizationService authorization, AuditWriter audit,
            SecurityAuditWriter securityAudit, AuthenticationService authentication,
            PlatformTransactionManager manager) {
        this.queries = queries;
        this.authorization = authorization;
        this.audit = audit;
        this.securityAudit = securityAudit;
        this.authentication = authentication;
        this.transaction = new TransactionTemplate(manager);
    }

    public IssuedInvitation create(TenantContext context, String username, UUID roleId, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(roleId);
        Objects.requireNonNull(correlationId);
        if (username == null || !username.matches("[a-zA-Z0-9._@+\\-]{1,200}")) {
            throw new IllegalArgumentException("Invalid username");
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        UUID invitationId = UuidCreator.getTimeOrderedEpoch();
        Instant expires = Instant.now().plusSeconds(INVITATION_SECONDS);
        Boolean created = transaction.execute(status -> {
            if (!authorization.hasTenantWidePermission(context.tenantId(), context.actorId(),
                    "tenant", "tenant.access.manage") || !context.mfaVerified()) {
                return false;
            }
            queries.scalar("SELECT id FROM tenant WHERE id = ? FOR UPDATE", context.tenantId().toString());
            long memberCount = queries.count("""
                    SELECT COUNT(*) FROM app_user actor
                    JOIN tenant_membership membership ON membership.user_id = actor.id
                    WHERE actor.username = ? AND membership.tenant_id = ?
                    """, username, context.tenantId().toString());
            if (memberCount > 0) {
                throw new IllegalArgumentException("User is already a tenant member");
            }
            long role = queries.count("SELECT COUNT(*) FROM tenant_role WHERE tenant_id = ? AND id = ?",
                    context.tenantId().toString(), roleId.toString());
            if (role != 1) {
                throw new IllegalArgumentException("Role not found");
            }
            queries.update("""
                    INSERT INTO tenant_invitation
                        (id, tenant_id, username, role_id, token_hash, created_by, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, invitationId.toString(), context.tenantId().toString(), username,
                    roleId.toString(), tokenHash(token), context.actorId().toString(), expires);
            audit.append(new AuditEvent(context.tenantId(), context.actorId(),
                    AuditEvent.Action.INVITATION_CREATED, AuditEvent.Outcome.SUCCESS,
                    AuditEvent.ResourceType.USER, null, correlationId));
            return true;
        });
        if (!Boolean.TRUE.equals(created)) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
        return new IssuedInvitation(invitationId, token, expires);
    }

    public void accept(String token, String password, UUID correlationId) {
        accept(token, password, null, correlationId);
    }

    public void accept(String token, String password, String mfaCode, UUID correlationId) {
        Objects.requireNonNull(correlationId);
        if (token == null || !token.matches("[A-Za-z0-9_-]{40,64}")) {
            throw new IllegalArgumentException("Invalid or expired invitation");
        }
        if (password == null || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Invalid password");
        }
        String newPasswordHash = PASSWORD_ENCODER.encode(password);
        transaction.executeWithoutResult(status -> {
            Invitation invitation = queries.list("""
                    SELECT id, tenant_id, username, role_id, created_by FROM tenant_invitation
                    WHERE token_hash = ? AND consumed_at IS NULL AND revoked_at IS NULL
                      AND expires_at > CURRENT_TIMESTAMP(6)
                    FOR UPDATE
                    """, row -> new Invitation(UUID.fromString((String) row[0]),
                    UUID.fromString((String) row[1]), (String) row[2], UUID.fromString((String) row[3]),
                    UUID.fromString((String) row[4])), tokenHash(token)).stream().findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Invalid or expired invitation"));
            long activeTenant = queries.count("SELECT COUNT(*) FROM tenant WHERE id = ? AND status = 'ACTIVE'",
                    invitation.tenantId().toString());
            if (activeTenant != 1) {
                throw new IllegalArgumentException("Invalid or expired invitation");
            }
            var existing = queries.list("SELECT id FROM app_user WHERE username = ?",
                    row -> UUID.fromString((String) row[0]), invitation.username());
            long alreadyMember = existing.isEmpty() ? 0 : queries.count("""
                    SELECT COUNT(*) FROM tenant_membership WHERE tenant_id = ? AND user_id = ?
                    """, invitation.tenantId().toString(), existing.getFirst().toString());
            if (alreadyMember > 0) {
                throw new IllegalArgumentException("Invalid or expired invitation");
            }
            UUID userId;
            if (existing.isEmpty()) {
                userId = UuidCreator.getTimeOrderedEpoch();
                queries.update("INSERT INTO app_user (id, username, password_hash, created_by, updated_by) VALUES (?, ?, ?, ?, ?)",
                        userId.toString(), invitation.username(), newPasswordHash,
                        invitation.createdBy().toString(), invitation.createdBy().toString());
            } else {
                userId = authentication.authenticateExistingAccountForInvitation(invitation.username(), password,
                        invitation.tenantId(), correlationId, mfaCode);
            }
            queries.update("INSERT INTO tenant_membership (tenant_id, user_id, active) VALUES (?, ?, TRUE)",
                    invitation.tenantId().toString(), userId.toString());
            queries.update("INSERT INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)",
                    invitation.tenantId().toString(), userId.toString(), invitation.roleId().toString());
            queries.update("UPDATE tenant_invitation SET consumed_at = CURRENT_TIMESTAMP(6), accepted_user_id = ? WHERE id = ?",
                    userId.toString(), invitation.id().toString());
            audit.append(new AuditEvent(invitation.tenantId(), userId, AuditEvent.Action.INVITATION_ACCEPTED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.USER, userId, correlationId));
        });
    }

    public void revoke(TenantContext context, UUID invitationId, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(invitationId);
        Objects.requireNonNull(correlationId);
        Boolean revoked = transaction.execute(status -> {
            if (!authorization.hasTenantWidePermission(context.tenantId(), context.actorId(),
                    "tenant", "tenant.access.manage") || !context.mfaVerified()) {
                return false;
            }
            int rows = queries.update("""
                    UPDATE tenant_invitation SET revoked_at = CURRENT_TIMESTAMP(6), revoked_by = ?
                    WHERE id = ? AND tenant_id = ? AND consumed_at IS NULL AND revoked_at IS NULL
                      AND expires_at > CURRENT_TIMESTAMP(6)
                    """, context.actorId().toString(), invitationId.toString(), context.tenantId().toString());
            if (rows != 1) {
                throw new IllegalArgumentException("Invitation not found or no longer active");
            }
            audit.append(new AuditEvent(context.tenantId(), context.actorId(), AuditEvent.Action.INVITATION_REVOKED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.USER, invitationId, correlationId));
            return true;
        });
        if (!Boolean.TRUE.equals(revoked)) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
    }

    private void recordDenied(TenantContext context, UUID correlationId) {
        transaction.executeWithoutResult(status -> securityAudit.appendAccessManagementDenied(
                context.tenantId(), context.actorId(), correlationId));
    }

    private static String tokenHash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private record Invitation(UUID id, UUID tenantId, String username, UUID roleId, UUID createdBy) { }
    public record IssuedInvitation(UUID id, String token, Instant expiresAt) { }
}
