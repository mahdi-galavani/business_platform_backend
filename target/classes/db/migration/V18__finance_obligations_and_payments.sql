CREATE TABLE finance_obligation (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_type VARCHAR(24) NOT NULL,
    source_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    party_type VARCHAR(16) NOT NULL,
    party_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    party_label VARCHAR(200) NOT NULL,
    direction VARCHAR(3) NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    allocated_amount DECIMAL(19,2) NOT NULL DEFAULT 0,
    due_date DATE NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    posted_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    posting_reason VARCHAR(500) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    posted_at TIMESTAMP(6) NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_finance_source (tenant_id, source_type, source_id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (direction IN ('AR', 'AP') AND status IN ('DRAFT', 'POSTED', 'VOID')),
    CHECK (amount > 0 AND allocated_amount >= 0 AND allocated_amount <= amount)
);

CREATE TABLE finance_payment (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    party_type VARCHAR(16) NOT NULL,
    party_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    direction VARCHAR(3) NOT NULL,
    method VARCHAR(24) NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    allocated_amount DECIMAL(19,2) NOT NULL DEFAULT 0,
    payment_date DATE NOT NULL,
    reference_text VARCHAR(200) NULL,
    status VARCHAR(16) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_finance_payment_request (tenant_id, request_id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (direction IN ('IN', 'OUT') AND status IN ('RECORDED', 'REVERSED')),
    CHECK (amount > 0 AND allocated_amount >= 0 AND allocated_amount <= amount)
);

CREATE TABLE finance_allocation (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    obligation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reversed_at TIMESTAMP(6) NULL,
    reversed_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    reversal_reason VARCHAR(500) NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_finance_allocation_request (tenant_id, request_id),
    FOREIGN KEY (tenant_id, payment_id) REFERENCES finance_payment(tenant_id, id),
    FOREIGN KEY (tenant_id, obligation_id) REFERENCES finance_obligation(tenant_id, id),
    CHECK (amount > 0)
);

CREATE TABLE finance_event (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resource_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason VARCHAR(500) NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_finance_event (tenant_id, resource_id, occurred_at),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('finance.read', 'finance', 'Read financial records', 'ACTIVE'),
('finance.manage', 'finance', 'Manage financial records', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;
