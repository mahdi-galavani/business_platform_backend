-- Apply as an administrator after migrations to the dedicated business_platform database.
-- Create the platform_runtime account separately with an appropriate host and secret.
-- Adjust the account host in every statement to match the deployment.
-- Use a new account without inherited roles or existing grants; verify effective privileges.
-- These statements add privileges and do not revoke existing privileges.
GRANT SELECT (id, status), UPDATE (name) ON business_platform.tenant TO 'platform_runtime'@'%';
GRANT SELECT (id, enabled) ON business_platform.app_user TO 'platform_runtime'@'%';
GRANT SELECT (tenant_id, user_id, active) ON business_platform.tenant_membership TO 'platform_runtime'@'%';
GRANT SELECT (tenant_id, module_key, enabled) ON business_platform.tenant_module TO 'platform_runtime'@'%';
GRANT SELECT (tenant_id, user_id, role_id) ON business_platform.membership_role TO 'platform_runtime'@'%';
GRANT SELECT (tenant_id, role_id, permission_key, scope) ON business_platform.role_permission TO 'platform_runtime'@'%';
GRANT INSERT ON business_platform.audit_log TO 'platform_runtime'@'%';
GRANT INSERT ON business_platform.security_audit_log TO 'platform_runtime'@'%';
