CREATE TABLE finance_installment (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    obligation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sequence_number INT NOT NULL,
    due_date DATE NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    allocated_amount DECIMAL(19,2) NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_installment_sequence (tenant_id, obligation_id, sequence_number),
    UNIQUE KEY uq_installment_obligation (tenant_id, obligation_id, id),
    FOREIGN KEY (tenant_id, obligation_id) REFERENCES finance_obligation(tenant_id, id),
    CHECK (sequence_number > 0 AND amount > 0 AND allocated_amount >= 0 AND allocated_amount <= amount)
);

ALTER TABLE finance_allocation
    ADD COLUMN installment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD FOREIGN KEY (tenant_id, obligation_id, installment_id)
        REFERENCES finance_installment(tenant_id, obligation_id, id);

CREATE TABLE finance_installment_history (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    obligation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_number INT NOT NULL,
    sequence_number INT NOT NULL,
    due_date DATE NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, obligation_id, revision_number, sequence_number),
    FOREIGN KEY (tenant_id, obligation_id) REFERENCES finance_obligation(tenant_id, id),
    CHECK (revision_number > 0 AND sequence_number > 0 AND amount > 0)
);
