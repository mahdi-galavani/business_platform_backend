CREATE TABLE tenant_invitation (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    username VARCHAR(200) NOT NULL,
    role_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at TIMESTAMP(6) NOT NULL,
    consumed_at TIMESTAMP(6) NULL,
    accepted_user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    CONSTRAINT fk_tenant_invitation_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CONSTRAINT fk_tenant_invitation_role FOREIGN KEY (tenant_id, role_id) REFERENCES tenant_role(tenant_id, id),
    CONSTRAINT fk_tenant_invitation_creator FOREIGN KEY (created_by) REFERENCES app_user(id),
    CONSTRAINT fk_tenant_invitation_accepted_user FOREIGN KEY (accepted_user_id) REFERENCES app_user(id),
    INDEX ix_tenant_invitation_expiry (expires_at, consumed_at),
    INDEX ix_tenant_invitation_tenant (tenant_id, created_at)
);
