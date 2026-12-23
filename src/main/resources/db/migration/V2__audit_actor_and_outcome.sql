ALTER TABLE audit_log
    ADD COLUMN outcome VARCHAR(16) NOT NULL DEFAULT 'SUCCESS',
    ADD CONSTRAINT audit_outcome_check CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILURE')),
    ADD CONSTRAINT audit_actor_membership_fk FOREIGN KEY (tenant_id, actor_id)
        REFERENCES tenant_membership (tenant_id, user_id);

CREATE INDEX audit_tenant_time_idx ON audit_log (tenant_id, occurred_at, id);
