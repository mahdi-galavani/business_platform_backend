CREATE TABLE security_audit_log (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    claimed_tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    action VARCHAR(150) NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    correlation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT security_audit_outcome_check CHECK (outcome IN ('DENIED', 'FAILURE')),
    INDEX security_audit_tenant_time_idx (claimed_tenant_id, occurred_at, id)
);
