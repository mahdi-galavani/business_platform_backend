CREATE TABLE lms_chapter (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(200) NOT NULL,
    position_number INT NOT NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_lms_chapter_position (tenant_id, course_id, position_number),
    UNIQUE KEY uq_lms_chapter_course (tenant_id, course_id, id),
    FOREIGN KEY (tenant_id, course_id) REFERENCES academy_course(tenant_id, id),
    CHECK (position_number > 0)
);

CREATE TABLE lms_lesson (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    chapter_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(200) NOT NULL,
    body MEDIUMTEXT NOT NULL,
    position_number INT NOT NULL,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    available_at TIMESTAMP(6) NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_lms_lesson_position (tenant_id, chapter_id, position_number),
    UNIQUE KEY uq_lms_lesson_course (tenant_id, course_id, id),
    FOREIGN KEY (tenant_id, course_id, chapter_id) REFERENCES lms_chapter(tenant_id, course_id, id),
    CHECK (position_number > 0)
);

CREATE TABLE lms_progress (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    enrollment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    lesson_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    completed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    recorded_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (tenant_id, class_id, enrollment_id, lesson_id),
    FOREIGN KEY (tenant_id, class_id, enrollment_id) REFERENCES academy_enrollment(tenant_id, class_id, id),
    FOREIGN KEY (tenant_id, course_id, lesson_id) REFERENCES lms_lesson(tenant_id, course_id, id)
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('lms.read', 'lms', 'Read learning records', 'ACTIVE'),
('lms.manage', 'lms', 'Manage learning records', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;
