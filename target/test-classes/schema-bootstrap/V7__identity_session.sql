CREATE TABLE auth_session (
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at TIMESTAMP(6) NOT NULL,
    revoked_at TIMESTAMP(6) NULL,
    INDEX ix_auth_session_user (tenant_id, user_id),
    INDEX ix_auth_session_expiry (expires_at),
    CONSTRAINT fk_auth_session_membership FOREIGN KEY (tenant_id, user_id)
        REFERENCES tenant_membership(tenant_id, user_id)
);
