CREATE TABLE platform_permission (
    permission_key VARCHAR(150) NOT NULL PRIMARY KEY,
    module_key VARCHAR(100) NOT NULL,
    description VARCHAR(500) NOT NULL,
    status VARCHAR(20) NOT NULL,
    CONSTRAINT chk_platform_permission_status CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    CONSTRAINT fk_platform_permission_module FOREIGN KEY (module_key) REFERENCES platform_module(module_key)
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('tenant.profile.read', 'tenant', 'Read tenant profile and branding', 'ACTIVE'),
('tenant.profile.update', 'tenant', 'Update tenant profile and branding', 'ACTIVE'),
('tenant.module.read', 'tenant', 'Read tenant module configuration', 'ACTIVE'),
('tenant.module.manage', 'tenant', 'Enable and disable tenant modules', 'ACTIVE'),
('tenant.access.manage', 'tenant', 'Create tenant roles and assign them to members', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = VALUES(permission_key);

INSERT INTO platform_permission (permission_key, module_key, description, status)
SELECT DISTINCT role_permission.permission_key, SUBSTRING_INDEX(role_permission.permission_key, '.', 1),
       'Legacy permission key requiring review', 'SUSPENDED'
FROM role_permission
LEFT JOIN platform_permission registry ON registry.permission_key = role_permission.permission_key
WHERE registry.permission_key IS NULL
  AND EXISTS (
      SELECT 1 FROM platform_module module
      WHERE module.module_key = SUBSTRING_INDEX(role_permission.permission_key, '.', 1)
  );

ALTER TABLE role_permission
    ADD CONSTRAINT fk_role_permission_registry FOREIGN KEY (permission_key)
        REFERENCES platform_permission(permission_key);
