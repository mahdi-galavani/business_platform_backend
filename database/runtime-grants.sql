-- Apply as an administrator after schema-bootstrap SQL is applied to the dedicated business_platform database.
-- Create the platform_runtime account separately with an appropriate host and secret.
-- Adjust the account host in every statement to match the deployment.
-- Use a new account without inherited roles or existing grants; verify effective privileges.
-- These statements add privileges and do not revoke existing privileges.
GRANT SELECT (id, status), UPDATE (name) ON business_platform.tenant TO 'platform_runtime'@'%';
GRANT SELECT (id, username, enabled) ON business_platform.app_user TO 'platform_runtime'@'%';
GRANT INSERT (id, username, password_hash) ON business_platform.app_user TO 'platform_runtime'@'%';
GRANT SELECT (tenant_id, user_id, active) ON business_platform.tenant_membership TO 'platform_runtime'@'%';
GRANT UPDATE (active) ON business_platform.tenant_membership TO 'platform_runtime'@'%';
GRANT SELECT (tenant_id, module_key, enabled) ON business_platform.tenant_module TO 'platform_runtime'@'%';
GRANT INSERT ON business_platform.tenant_module TO 'platform_runtime'@'%';
GRANT UPDATE (enabled) ON business_platform.tenant_module TO 'platform_runtime'@'%';
GRANT SELECT ON business_platform.platform_module TO 'platform_runtime'@'%';
GRANT SELECT ON business_platform.module_dependency TO 'platform_runtime'@'%';
GRANT SELECT (tenant_id, user_id, role_id) ON business_platform.membership_role TO 'platform_runtime'@'%';
GRANT INSERT, DELETE ON business_platform.membership_role TO 'platform_runtime'@'%';
GRANT SELECT, INSERT, DELETE ON business_platform.tenant_role TO 'platform_runtime'@'%';
GRANT SELECT, INSERT, DELETE ON business_platform.role_permission TO 'platform_runtime'@'%';
GRANT SELECT ON business_platform.platform_permission TO 'platform_runtime'@'%';
GRANT SELECT, INSERT ON business_platform.tenant_invitation TO 'platform_runtime'@'%';
GRANT UPDATE (consumed_at, accepted_user_id, revoked_at, revoked_by)
    ON business_platform.tenant_invitation TO 'platform_runtime'@'%';
GRANT SELECT (tenant_id, display_name, legal_name, public_slug, default_locale, time_zone,
              currency_code, logo_file_id, primary_color, accent_color),
      UPDATE (display_name, legal_name, public_slug, default_locale, time_zone,
              currency_code, primary_color, accent_color)
    ON business_platform.tenant_branding_profile TO 'platform_runtime'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON business_platform.cms_page TO 'platform_runtime'@'%';
GRANT INSERT ON business_platform.audit_log TO 'platform_runtime'@'%';
GRANT INSERT ON business_platform.security_audit_log TO 'platform_runtime'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON business_platform.shedlock TO 'platform_runtime'@'%';
