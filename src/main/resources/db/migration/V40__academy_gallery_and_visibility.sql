ALTER TABLE academy_course ADD gallery_json JSON NULL;

CREATE TABLE academy_photo (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    content_type VARCHAR(16) NOT NULL,
    payload MEDIUMBLOB NOT NULL,
    FOREIGN KEY (tenant_id,course_id) REFERENCES academy_course(tenant_id,id) ON DELETE CASCADE
);

CREATE VIEW academy_visible_class AS
SELECT c.tenant_id, c.id, c.course_id
FROM academy_class c
JOIN academy_term t ON t.tenant_id=c.tenant_id AND t.id=c.term_id
JOIN tenant org ON org.id=c.tenant_id AND org.status='ACTIVE'
JOIN tenant_module m ON m.tenant_id=c.tenant_id AND m.module_key='academy' AND m.enabled=TRUE
WHERE c.published=TRUE AND c.status='OPEN' AND t.ends_on>=CURRENT_DATE;
