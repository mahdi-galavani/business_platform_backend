ALTER TABLE academy_class
    ADD published BOOLEAN NOT NULL DEFAULT FALSE,
    ADD public_category VARCHAR(100),
    ADD public_format VARCHAR(40),
    ADD public_image VARCHAR(500);

CREATE TABLE academy_application (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    student_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reviewer_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    status VARCHAR(16) NOT NULL,
    payment_ref VARCHAR(120),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    pending TINYINT GENERATED ALWAYS AS (IF(status='PENDING',1,NULL)) STORED,
    PRIMARY KEY (tenant_id,id),
    UNIQUE KEY uq_application_pending (tenant_id,class_id,student_id,pending),
    UNIQUE KEY uq_application_payment (tenant_id,payment_ref),
    FOREIGN KEY (tenant_id,class_id) REFERENCES academy_class(tenant_id,id),
    FOREIGN KEY (tenant_id,student_id) REFERENCES academy_person(tenant_id,id),
    CHECK (status IN ('PENDING','APPROVED','REJECTED'))
);
