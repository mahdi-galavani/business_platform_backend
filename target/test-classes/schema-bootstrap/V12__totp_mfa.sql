ALTER TABLE auth_session
    ADD COLUMN mfa_verified BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE identity_mfa (
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    secret_nonce VARBINARY(12) NOT NULL,
    secret_ciphertext VARBINARY(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    pending_until TIMESTAMP(6) NULL,
    confirmed_at TIMESTAMP(6) NULL,
    last_used_step BIGINT NULL,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_identity_mfa_user FOREIGN KEY (user_id) REFERENCES app_user(id)
);
