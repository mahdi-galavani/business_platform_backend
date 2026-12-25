CREATE TABLE crm_ticket (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    profile_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    subject VARCHAR(200) NOT NULL,
    description MEDIUMTEXT NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    closed_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    closed_at TIMESTAMP(6) NULL,
    PRIMARY KEY (tenant_id, id),
    KEY ix_crm_ticket_profile (tenant_id, profile_id, created_at),
    FOREIGN KEY (tenant_id, profile_id) REFERENCES crm_profile(tenant_id, id),
    CHECK (status IN ('OPEN', 'CLOSED'))
);
