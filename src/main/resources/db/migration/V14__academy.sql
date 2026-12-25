CREATE TABLE academy_person (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    display_name VARCHAR(200) NOT NULL,
    student BOOLEAN NOT NULL,
    instructor BOOLEAN NOT NULL,
    partner_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    PRIMARY KEY (tenant_id, id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (student = TRUE OR instructor = TRUE)
);

CREATE TABLE academy_term (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(200) NOT NULL,
    starts_on DATE NOT NULL,
    ends_on DATE NOT NULL,
    PRIMARY KEY (tenant_id, id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (ends_on >= starts_on)
);

CREATE TABLE academy_course (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(200) NOT NULL,
    level_name VARCHAR(80) NOT NULL,
    syllabus MEDIUMTEXT NOT NULL,
    tuition DECIMAL(19,2) NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    PRIMARY KEY (tenant_id, id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (tuition >= 0)
);

CREATE TABLE academy_prerequisite (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    required_course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (tenant_id, course_id, required_course_id),
    FOREIGN KEY (tenant_id, course_id) REFERENCES academy_course(tenant_id, id),
    FOREIGN KEY (tenant_id, required_course_id) REFERENCES academy_course(tenant_id, id),
    CHECK (course_id <> required_course_id)
);

CREATE TABLE academy_kit_item (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity DECIMAL(12,3) NOT NULL,
    PRIMARY KEY (tenant_id, course_id, product_id),
    FOREIGN KEY (tenant_id, course_id) REFERENCES academy_course(tenant_id, id),
    CHECK (quantity > 0)
);

CREATE TABLE academy_class (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    term_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    instructor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    capacity INT NOT NULL,
    tuition DECIMAL(19,2) NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    PRIMARY KEY (tenant_id, id),
    FOREIGN KEY (tenant_id, course_id) REFERENCES academy_course(tenant_id, id),
    FOREIGN KEY (tenant_id, term_id) REFERENCES academy_term(tenant_id, id),
    FOREIGN KEY (tenant_id, instructor_id) REFERENCES academy_person(tenant_id, id),
    CHECK (capacity > 0),
    CHECK (tuition >= 0),
    CHECK (status IN ('OPEN', 'CANCELLED', 'COMPLETED'))
);

CREATE TABLE academy_session (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    starts_at TIMESTAMP(6) NOT NULL,
    ends_at TIMESTAMP(6) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SCHEDULED',
    replaces_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    PRIMARY KEY (tenant_id, class_id, id),
    FOREIGN KEY (tenant_id, class_id) REFERENCES academy_class(tenant_id, id),
    FOREIGN KEY (tenant_id, class_id, replaces_id) REFERENCES academy_session(tenant_id, class_id, id),
    CHECK (ends_at > starts_at),
    CHECK (status IN ('SCHEDULED', 'CANCELLED'))
);

CREATE TABLE academy_enrollment (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    student_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) NOT NULL,
    tuition DECIMAL(19,2) NOT NULL,
    discount DECIMAL(19,2) NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    active_student_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin
        GENERATED ALWAYS AS (CASE WHEN status IN ('ENROLLED', 'COMPLETED') THEN student_id ELSE NULL END) STORED,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, class_id, id),
    UNIQUE KEY uq_academy_active_enrollment (tenant_id, class_id, active_student_id),
    FOREIGN KEY (tenant_id, class_id) REFERENCES academy_class(tenant_id, id),
    FOREIGN KEY (tenant_id, student_id) REFERENCES academy_person(tenant_id, id),
    CHECK (discount >= 0 AND discount <= tuition),
    CHECK (status IN ('ENROLLED', 'CANCELLED', 'TRANSFERRED', 'COMPLETED'))
);

CREATE TABLE academy_waitlist (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    student_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) NOT NULL,
    active_student_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin
        GENERATED ALWAYS AS (CASE WHEN status = 'WAITING' THEN student_id ELSE NULL END) STORED,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, class_id, id),
    UNIQUE KEY uq_academy_active_waitlist (tenant_id, class_id, active_student_id),
    FOREIGN KEY (tenant_id, class_id) REFERENCES academy_class(tenant_id, id),
    FOREIGN KEY (tenant_id, student_id) REFERENCES academy_person(tenant_id, id),
    CHECK (status IN ('WAITING', 'PROMOTED', 'CANCELLED'))
);

CREATE TABLE academy_attendance (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    session_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    enrollment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) NOT NULL,
    PRIMARY KEY (tenant_id, class_id, session_id, enrollment_id),
    FOREIGN KEY (tenant_id, class_id, session_id) REFERENCES academy_session(tenant_id, class_id, id),
    FOREIGN KEY (tenant_id, class_id, enrollment_id) REFERENCES academy_enrollment(tenant_id, class_id, id),
    CHECK (status IN ('PRESENT', 'ABSENT', 'EXCUSED'))
);

CREATE TABLE academy_event (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resource_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    reason VARCHAR(500) NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_academy_event_resource (tenant_id, resource_id, occurred_at),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('academy.read', 'academy', 'Read academy records', 'ACTIVE'),
('academy.manage', 'academy', 'Manage academy records', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;
