CREATE TABLE crm_lifecycle_history (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    profile_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_number INT NOT NULL,
    previous_state VARCHAR(16) NULL,
    current_state VARCHAR(16) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    recorded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, profile_id, revision_number),
    FOREIGN KEY (tenant_id, profile_id) REFERENCES crm_profile(tenant_id, id),
    CHECK (revision_number > 0 AND current_state IN ('LEAD', 'CUSTOMER', 'OTHER'))
);

INSERT INTO crm_lifecycle_history (tenant_id, profile_id, revision_number, current_state)
SELECT tenant_id, id, 1, lifecycle FROM crm_profile;
