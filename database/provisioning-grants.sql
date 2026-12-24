-- Apply only to a short-lived, dedicated provisioning account after schema-bootstrap SQL is applied.
-- Use for a controlled internal provisioning operation, then revoke/drop the account.
-- Adjust the account host and database name to the deployment.
GRANT INSERT ON business_platform.tenant TO 'platform_provisioner'@'%';
GRANT INSERT ON business_platform.tenant_branding_profile TO 'platform_provisioner'@'%';
GRANT INSERT ON business_platform.app_user TO 'platform_provisioner'@'%';
GRANT INSERT ON business_platform.tenant_membership TO 'platform_provisioner'@'%';
GRANT INSERT ON business_platform.tenant_role TO 'platform_provisioner'@'%';
GRANT INSERT ON business_platform.membership_role TO 'platform_provisioner'@'%';
GRANT INSERT ON business_platform.role_permission TO 'platform_provisioner'@'%';
GRANT INSERT ON business_platform.tenant_module TO 'platform_provisioner'@'%';
GRANT INSERT ON business_platform.audit_log TO 'platform_provisioner'@'%';
