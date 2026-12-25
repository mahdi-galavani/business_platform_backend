CREATE TABLE notification_provider_config (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    channel VARCHAR(16) NOT NULL,
    provider_key VARCHAR(80) NOT NULL,
    enabled BOOLEAN NOT NULL,
    daily_limit INT NOT NULL,
    max_attempts INT NOT NULL,
    failure_count INT NOT NULL DEFAULT 0,
    circuit_until TIMESTAMP(6) NULL,
    PRIMARY KEY (tenant_id, channel),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (channel IN ('SMS', 'EMAIL') AND daily_limit > 0 AND max_attempts BETWEEN 1 AND 10)
);

CREATE TABLE notification_template_key (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    template_key VARCHAR(100) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    PRIMARY KEY (tenant_id, template_key, channel),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (channel IN ('SMS', 'EMAIL'))
);

CREATE TABLE notification_template (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    template_key VARCHAR(100) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    revision_number INT NOT NULL,
    body TEXT NOT NULL,
    audience VARCHAR(20) NOT NULL,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, template_key, channel, revision_number),
    FOREIGN KEY (tenant_id, template_key, channel) REFERENCES notification_template_key(tenant_id, template_key, channel),
    CHECK (revision_number > 0 AND audience IN ('TRANSACTIONAL', 'CONSENT_REQUIRED'))
);

CREATE TABLE notification_message (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    template_key VARCHAR(100) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    template_revision INT NOT NULL,
    provider_key VARCHAR(80) NOT NULL,
    recipient VARCHAR(254) NOT NULL,
    body TEXT NOT NULL,
    request_payload MEDIUMTEXT NOT NULL,
    profile_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    consent_purpose VARCHAR(80) NULL,
    reference_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    status VARCHAR(16) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP(6) NOT NULL,
    lease_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    lease_until TIMESTAMP(6) NULL,
    provider_reference VARCHAR(200) NULL,
    last_error VARCHAR(100) NULL,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    completed_at TIMESTAMP(6) NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_notification_request (tenant_id, request_id),
    KEY ix_notification_due (status, next_attempt_at, lease_until),
    FOREIGN KEY (tenant_id, template_key, channel, template_revision)
        REFERENCES notification_template(tenant_id, template_key, channel, revision_number),
    FOREIGN KEY (tenant_id, profile_id) REFERENCES crm_profile(tenant_id, id),
    CHECK (status IN ('PENDING', 'PROCESSING', 'RETRY', 'SENT', 'SIMULATED', 'DEAD', 'CANCELLED') AND attempts >= 0)
);

CREATE TABLE notification_attempt (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    message_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    attempt_number INT NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    result_code VARCHAR(100) NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, message_id, attempt_number),
    FOREIGN KEY (tenant_id, message_id) REFERENCES notification_message(tenant_id, id),
    CHECK (attempt_number > 0 AND outcome IN ('SENT', 'SIMULATED', 'RETRY', 'DEAD', 'EXPIRED'))
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('notifications.read', 'notifications', 'Read notification records', 'ACTIVE'),
('notifications.manage', 'notifications', 'Manage notification records', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;
