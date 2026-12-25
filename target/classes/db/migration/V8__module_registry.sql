CREATE TABLE IF NOT EXISTS platform_module (
    module_key VARCHAR(100) NOT NULL PRIMARY KEY,
    contract_version VARCHAR(32) NOT NULL,
    status VARCHAR(20) NOT NULL,
    description VARCHAR(500) NOT NULL,
    CONSTRAINT chk_platform_module_status CHECK (status IN ('ACTIVE', 'DEPRECATED', 'SUSPENDED'))
);

CREATE TABLE IF NOT EXISTS module_dependency (
    module_key VARCHAR(100) NOT NULL,
    dependency_key VARCHAR(100) NOT NULL,
    dependency_type VARCHAR(20) NOT NULL,
    PRIMARY KEY (module_key, dependency_key),
    CONSTRAINT chk_module_dependency_type CHECK (dependency_type IN ('HARD', 'OPTIONAL')),
    CONSTRAINT fk_module_dependency_module FOREIGN KEY (module_key) REFERENCES platform_module(module_key),
    CONSTRAINT fk_module_dependency_target FOREIGN KEY (dependency_key) REFERENCES platform_module(module_key),
    CONSTRAINT chk_module_dependency_not_self CHECK (module_key <> dependency_key)
);

INSERT INTO platform_module (module_key, contract_version, status, description) VALUES
('tenant', '1', 'ACTIVE', 'Tenant lifecycle and profile'),
('identity', '1', 'ACTIVE', 'Identity and access management'),
('audit', '1', 'ACTIVE', 'Audit and security records'),
('settings', '1', 'ACTIVE', 'Tenant localization and settings'),
('partner', '1', 'ACTIVE', 'Business partner records'),
('cms', '1', 'ACTIVE', 'Public website and content management'),
('academy', '1', 'ACTIVE', 'Courses, classes and enrollments'),
('lms', '1', 'ACTIVE', 'Private learning content'),
('commerce', '1', 'ACTIVE', 'Catalog, cart and sales orders'),
('inventory', '1', 'ACTIVE', 'Stock and movement management'),
('purchasing', '1', 'ACTIVE', 'Supplier purchasing and receipts'),
('finance', '1', 'ACTIVE', 'Payment and financial operations'),
('documents', '1', 'ACTIVE', 'Invoices and business documents'),
('notifications', '1', 'ACTIVE', 'Notification delivery'),
('crm', '1', 'ACTIVE', 'Customer relationship management'),
('agent-discovery', '1', 'SUSPENDED', 'Public capability discovery; not enabled for production')
ON DUPLICATE KEY UPDATE module_key = VALUES(module_key);

INSERT INTO platform_module (module_key, contract_version, status, description)
SELECT DISTINCT tenant_module.module_key, 'legacy', 'SUSPENDED', 'Legacy module key requiring review'
FROM tenant_module
LEFT JOIN platform_module registry ON registry.module_key = tenant_module.module_key
WHERE registry.module_key IS NULL;

INSERT INTO module_dependency (module_key, dependency_key, dependency_type) VALUES
('identity', 'tenant', 'HARD'),
('audit', 'tenant', 'HARD'),
('partner', 'tenant', 'HARD'),
('cms', 'tenant', 'HARD'),
('academy', 'tenant', 'HARD'),
('academy', 'partner', 'HARD'),
('academy', 'inventory', 'OPTIONAL'),
('academy', 'finance', 'OPTIONAL'),
('lms', 'academy', 'HARD'),
('lms', 'tenant', 'HARD'),
('commerce', 'tenant', 'HARD'),
('commerce', 'partner', 'HARD'),
('commerce', 'inventory', 'OPTIONAL'),
('commerce', 'finance', 'OPTIONAL'),
('inventory', 'tenant', 'HARD'),
('purchasing', 'tenant', 'HARD'),
('purchasing', 'partner', 'HARD'),
('purchasing', 'inventory', 'HARD'),
('purchasing', 'finance', 'OPTIONAL'),
('finance', 'tenant', 'HARD'),
('finance', 'partner', 'HARD'),
('finance', 'documents', 'OPTIONAL'),
('documents', 'tenant', 'HARD'),
('notifications', 'tenant', 'HARD'),
('crm', 'tenant', 'HARD'),
('crm', 'partner', 'HARD'),
('agent-discovery', 'cms', 'HARD'),
('settings', 'tenant', 'HARD')
ON DUPLICATE KEY UPDATE dependency_type = VALUES(dependency_type);

INSERT INTO tenant_module (tenant_id, module_key, enabled)
SELECT tenant.id, core.module_key, TRUE
FROM tenant
CROSS JOIN (
    SELECT 'tenant' AS module_key UNION ALL SELECT 'identity' UNION ALL SELECT 'audit' UNION ALL SELECT 'settings'
) core
WHERE TRUE
ON DUPLICATE KEY UPDATE enabled = TRUE;
