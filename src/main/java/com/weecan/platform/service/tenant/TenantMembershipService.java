package com.weecan.platform.service.tenant;

import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.audit.SecurityAuditWriter;
import com.weecan.platform.service.identity.AuthService;
import com.weecan.platform.model.identity.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** فعال/غیرفعال‌سازی العضوية در tenants. */
@Service
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
public class TenantMembershipService {
    @PersistenceContext
    private EntityManager entityManager;
    private final AuthorizationService authorization;
    private final AuthService authService;
    private final AuditWriter audit;
    private final SecurityAuditWriter securityAudit;
    private final TransactionTemplate transaction;

    public TenantMembershipService(AuthorizationService authorization, AuthService authService,
            AuditWriter audit, SecurityAuditWriter securityAudit, PlatformTransactionManager manager) {
        this.authorization = authorization;
        this.authService = authService;
        this.audit = audit;
        this.securityAudit = securityAudit;
        this.transaction = new TransactionTemplate(manager);
    }

    public void setActive(TenantContext context, UUID userId, boolean active, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(correlationId);
        if (context.actorId().equals(userId)) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
        if (!hasManagerPermission(context)) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
        // Revoke all sessions first so the user is logged out immediately.
        authService.revokeAll(context.tenantId(), userId);
        Boolean changed = transaction.execute(status -> {
            if (!hasManagerPermission(context)) {
                return false;
            }
            entityManager.createNativeQuery("SELECT id FROM tenant WHERE id = ? FOR UPDATE")
                    .setParameter(1, context.tenantId().toString()).getSingleResult();
            Number member = (Number) entityManager.createNativeQuery("""
                    SELECT COUNT(*) FROM tenant_membership membership
                    JOIN app_user actor ON actor.id = membership.user_id AND actor.enabled = TRUE
                    WHERE membership.tenant_id = ? AND membership.user_id = ?
                    """).setParameter(1, context.tenantId().toString()).setParameter(2, userId.toString())
                    .getSingleResult();
            if (member.intValue() != 1) {
                throw new IllegalArgumentException("Member not found");
            }
            if (!active && isTenantAdministrator(context.tenantId(), userId) && activeAdminCount(context.tenantId(), userId) == 0) {
                throw new IllegalArgumentException("The last tenant administrator cannot be disabled");
            }
            int rows = entityManager.createNativeQuery("UPDATE tenant_membership SET active = ? WHERE tenant_id = ? AND user_id = ? AND active <> ?")
                    .setParameter(1, active).setParameter(2, context.tenantId().toString())
                    .setParameter(3, userId.toString()).setParameter(4, active).executeUpdate();
            if (rows > 0) {
                audit.append(new AuditEvent(context.tenantId(), context.actorId(),
                        active ? AuditEvent.Action.MEMBERSHIP_ENABLED : AuditEvent.Action.MEMBERSHIP_DISABLED,
                        AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.USER, userId, correlationId));
            }
            return true;
        });
        if (!Boolean.TRUE.equals(changed)) {
            recordDenied(context, correlationId);
            throw new AccessDeniedException("Operation denied");
        }
    }

    private boolean isTenantAdministrator(UUID tenantId, UUID userId) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM membership_role assignment
                JOIN tenant_role role ON role.tenant_id = assignment.tenant_id AND role.id = assignment.role_id
                WHERE assignment.tenant_id = ? AND assignment.user_id = ? AND role.role_key = 'tenant_admin'
                """).setParameter(1, tenantId.toString()).setParameter(2, userId.toString()).getSingleResult();
        return count.longValue() > 0;
    }

    private int activeAdminCount(UUID tenantId, UUID excludedUserId) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(DISTINCT membership.user_id) FROM tenant_membership membership
                JOIN app_user ON app_user.id = membership.user_id AND app_user.enabled = TRUE
                JOIN membership_role assignment ON assignment.tenant_id = membership.tenant_id
                  AND assignment.user_id = membership.user_id
                JOIN tenant_role role ON role.tenant_id = assignment.tenant_id AND role.id = assignment.role_id
                  AND role.role_key = 'tenant_admin'
                WHERE membership.tenant_id = ? AND membership.active = TRUE AND membership.user_id <> ?
                """).setParameter(1, tenantId.toString()).setParameter(2, excludedUserId.toString()).getSingleResult();
        return count.intValue();
    }

    private boolean hasManagerPermission(TenantContext context) {
        return authorization.hasTenantWidePermission(context.tenantId(), context.actorId(),
                "tenant", "tenant.access.manage");
    }

    private void recordDenied(TenantContext context, UUID correlationId) {
        transaction.executeWithoutResult(status -> securityAudit.appendAccessManagementDenied(
                context.tenantId(), context.actorId(), correlationId));
    }
}
