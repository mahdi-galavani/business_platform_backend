ALTER TABLE security_audit_log MODIFY actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL;
ALTER TABLE security_audit_log DROP CHECK security_audit_outcome_check;
ALTER TABLE security_audit_log ADD CONSTRAINT security_audit_outcome_check CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILURE'));
