CREATE TABLE crm_profile (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    party_type VARCHAR(16) NOT NULL,
    party_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    display_name VARCHAR(200) NOT NULL,
    lifecycle VARCHAR(16) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_crm_party (tenant_id, party_type, party_id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (party_type IN ('USER', 'STUDENT', 'SUPPLIER') AND lifecycle IN ('LEAD', 'CUSTOMER', 'OTHER'))
);

CREATE TABLE crm_activity (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    profile_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    activity_type VARCHAR(16) NOT NULL,
    note VARCHAR(2000) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_crm_activity_profile (tenant_id, profile_id, occurred_at),
    FOREIGN KEY (tenant_id, profile_id) REFERENCES crm_profile(tenant_id, id),
    CHECK (activity_type IN ('CALL', 'MEETING', 'MESSAGE', 'NOTE'))
);

CREATE TABLE crm_followup (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    profile_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(200) NOT NULL,
    due_at TIMESTAMP(6) NOT NULL,
    assignee_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    status VARCHAR(16) NOT NULL,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    closed_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    closed_at TIMESTAMP(6) NULL,
    PRIMARY KEY (tenant_id, id),
    KEY ix_crm_followup_due (tenant_id, status, due_at),
    FOREIGN KEY (tenant_id, profile_id) REFERENCES crm_profile(tenant_id, id),
    CHECK (status IN ('OPEN', 'DONE', 'CANCELLED'))
);

CREATE TABLE crm_segment (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(100) NOT NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_crm_segment_name (tenant_id, name),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE crm_profile_segment (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    profile_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    segment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (tenant_id, profile_id, segment_id),
    FOREIGN KEY (tenant_id, profile_id) REFERENCES crm_profile(tenant_id, id),
    FOREIGN KEY (tenant_id, segment_id) REFERENCES crm_segment(tenant_id, id)
);

CREATE TABLE crm_consent (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    profile_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    channel VARCHAR(16) NOT NULL,
    purpose VARCHAR(80) NOT NULL,
    granted BOOLEAN NOT NULL,
    evidence VARCHAR(500) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    recorded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_crm_consent_profile (tenant_id, profile_id, channel, purpose, recorded_at),
    FOREIGN KEY (tenant_id, profile_id) REFERENCES crm_profile(tenant_id, id),
    CHECK (channel IN ('SMS', 'EMAIL', 'PHONE'))
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('crm.read', 'crm', 'Read CRM records', 'ACTIVE'),
('crm.manage', 'crm', 'Manage CRM records', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;
