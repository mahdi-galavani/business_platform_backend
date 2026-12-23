ALTER TABLE tenant_invitation
    ADD COLUMN revoked_at TIMESTAMP(6) NULL,
    ADD COLUMN revoked_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD CONSTRAINT fk_tenant_invitation_revoker FOREIGN KEY (revoked_by) REFERENCES app_user(id);
