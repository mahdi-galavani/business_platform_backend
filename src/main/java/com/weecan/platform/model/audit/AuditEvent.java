package com.weecan.platform.model.audit;

import java.util.Objects;
import java.util.UUID;

public record AuditEvent(
        UUID tenantId,
        UUID actorId,
        Action action,
        Outcome outcome,
        ResourceType resourceType,
        UUID resourceId,
        UUID correlationId) {

    public AuditEvent {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(resourceType, "resourceType");
        Objects.requireNonNull(correlationId, "correlationId");
    }

    public enum Action {
        MODULE_ENABLED, MODULE_DISABLED, ROLE_GRANTED, ROLE_REVOKED,
        PERMISSION_CHANGED, LOGIN_SUCCEEDED, LOGIN_FAILED, ACCESS_DENIED, TENANT_RENAMED,
        TENANT_BRANDING_UPDATED, TENANT_CREATED, INVITATION_CREATED, INVITATION_ACCEPTED,
        INVITATION_REVOKED, MEMBERSHIP_ENABLED, MEMBERSHIP_DISABLED,
        USER_CREATED, USER_UPDATED, USER_DELETED,
        CMS_PAGE_CREATED, CMS_PAGE_UPDATED, CMS_PAGE_PUBLISHED, CMS_PAGE_UNPUBLISHED, CMS_PAGE_DELETED,
        ACADEMY_CHANGED
    }

    public enum Outcome { SUCCESS, DENIED, FAILURE }

    public enum ResourceType { TENANT, MODULE, USER, ROLE, SESSION, PAGE, ACADEMY }
}
