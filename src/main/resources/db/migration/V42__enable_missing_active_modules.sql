-- Ensure every tenant has an explicit row for each active registry module.
-- Existing rows are preserved so modules intentionally disabled by an administrator stay disabled.
INSERT IGNORE INTO tenant_module (tenant_id, module_key, enabled)
SELECT tenant.id, registry.module_key, TRUE
FROM tenant
CROSS JOIN platform_module registry
WHERE registry.status = 'ACTIVE';
