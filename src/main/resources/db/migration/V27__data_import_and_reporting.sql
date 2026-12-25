INSERT INTO platform_module (module_key, contract_version, status, description) VALUES
('data-import', '1', 'ACTIVE', 'Staged business data imports'),
('reporting', '1', 'ACTIVE', 'Business reporting summaries')
ON DUPLICATE KEY UPDATE module_key = module_key;

INSERT INTO module_dependency (module_key, dependency_key, dependency_type) VALUES
('data-import', 'tenant', 'HARD'), ('reporting', 'tenant', 'HARD')
ON DUPLICATE KEY UPDATE dependency_type = dependency_type;

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('data-import.read', 'data-import', 'Read import previews and results', 'ACTIVE'),
('data-import.manage', 'data-import', 'Stage and commit imports', 'ACTIVE'),
('reporting.read', 'reporting', 'Read business reports', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;

CREATE TABLE IF NOT EXISTS import_batch (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    data_type VARCHAR(16) NOT NULL,
    source_format VARCHAR(8) NOT NULL,
    status VARCHAR(16) NOT NULL,
    row_count INT NOT NULL,
    error_count INT NOT NULL,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    committed_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    committed_at TIMESTAMP(6) NULL,
    PRIMARY KEY (tenant_id, id),
    KEY ix_import_batch_created (tenant_id, created_at),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (data_type IN ('PRODUCTS', 'SUPPLIERS', 'COURSES')),
    CHECK (source_format IN ('CSV', 'XLS', 'XLSX') AND status IN ('PREVIEW', 'INVALID', 'COMMITTED')),
    CHECK (row_count > 0 AND error_count >= 0 AND error_count <= row_count)
);

CREATE TABLE import_batch_row (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    batch_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    import_row_index INT NOT NULL,
    field_1 MEDIUMTEXT NOT NULL,
    field_2 MEDIUMTEXT NOT NULL,
    field_3 MEDIUMTEXT NOT NULL,
    field_4 MEDIUMTEXT NOT NULL,
    field_5 MEDIUMTEXT NOT NULL,
    field_6 MEDIUMTEXT NOT NULL,
    error_text VARCHAR(1000) NULL,
    created_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    PRIMARY KEY (tenant_id, batch_id, import_row_index),
    FOREIGN KEY (tenant_id, batch_id) REFERENCES import_batch(tenant_id, id),
    CHECK (import_row_index > 1)
);
