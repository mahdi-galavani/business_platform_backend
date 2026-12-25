CREATE TABLE lms_lesson_media (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    lesson_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    media_type VARCHAR(16) NOT NULL,
    asset_reference CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(200) NOT NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_lesson_asset (tenant_id, lesson_id, asset_reference),
    FOREIGN KEY (tenant_id, lesson_id) REFERENCES lms_lesson(tenant_id, id),
    CHECK (media_type IN ('FILE', 'VIDEO'))
);
