-- Apply only to a new, dedicated identity account after schema-bootstrap SQL is applied.
-- Adjust schema and account host; existing privileges and roles are not revoked.
GRANT SELECT (id, username, password_hash, enabled) ON business_platform.app_user TO 'platform_identity'@'%';
GRANT SELECT (id, status) ON business_platform.tenant TO 'platform_identity'@'%';
GRANT SELECT (tenant_id, user_id, active) ON business_platform.tenant_membership TO 'platform_identity'@'%';
GRANT INSERT ON business_platform.security_audit_log TO 'platform_identity'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON business_platform.login_rate_limit TO 'platform_identity'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON business_platform.auth_session TO 'platform_identity'@'%';
GRANT SELECT, INSERT, UPDATE ON business_platform.identity_mfa TO 'platform_identity'@'%';
