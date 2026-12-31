-- Customer self-registration: every tenant gets a `customer` role with only self-service profile permissions.
-- Portal order / academy endpoints are authenticated-only and enforce ownership in their services,
-- so customers do not receive admin module permissions (commerce.read, academy.read, reporting.read, ...).

INSERT INTO tenant_role (tenant_id, id, role_key)
SELECT tenant.id, UUID(), 'customer'
FROM tenant
WHERE NOT EXISTS (
    SELECT 1 FROM tenant_role role_row
    WHERE role_row.tenant_id = tenant.id AND role_row.role_key = 'customer'
);

INSERT IGNORE INTO role_permission (tenant_id, role_id, permission_key, scope)
SELECT role_row.tenant_id, role_row.id, permission.permission_key, 'ALL'
FROM tenant_role role_row
JOIN platform_permission permission
  ON permission.permission_key IN ('identity.profile.read', 'identity.profile.update')
 AND permission.status = 'ACTIVE'
WHERE role_row.role_key = 'customer';
