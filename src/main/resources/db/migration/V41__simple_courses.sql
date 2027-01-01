ALTER TABLE academy_class
    ADD simple_course BOOLEAN NOT NULL DEFAULT FALSE,
    ADD original_price BIGINT NULL,
    ADD deposit BIGINT NULL;

ALTER TABLE academy_application
    ADD plan_code VARCHAR(16) NOT NULL DEFAULT 'FULL',
    ADD requested_amount DECIMAL(19,2) NULL,
    ADD total_amount DECIMAL(19,2) NULL,
    ADD receipt VARCHAR(120) NULL,
    ADD enrollment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL;

CREATE TABLE academy_video (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    youtube_id VARCHAR(11) CHARACTER SET ascii NULL,
    payload LONGBLOB NULL,
    PRIMARY KEY (tenant_id,class_id),
    FOREIGN KEY (tenant_id,class_id) REFERENCES academy_class(tenant_id,id) ON DELETE CASCADE,
    CHECK ((youtube_id IS NULL) <> (payload IS NULL))
);
