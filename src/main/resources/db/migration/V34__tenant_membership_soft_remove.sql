-- Soft-removal marker for tenant memberships so deleting a user keeps audit/security history intact.
ALTER TABLE tenant_membership
    ADD COLUMN removed_at TIMESTAMP(6) NULL AFTER active;
