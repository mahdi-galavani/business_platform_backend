CREATE TABLE academy_customer_person (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    person_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, user_id),
    UNIQUE KEY uq_academy_customer_person (tenant_id, person_id),
    FOREIGN KEY (tenant_id, user_id) REFERENCES tenant_membership(tenant_id, user_id),
    FOREIGN KEY (tenant_id, person_id) REFERENCES academy_person(tenant_id, id)
);
