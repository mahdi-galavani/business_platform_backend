CREATE TABLE lms_assignment (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(200) NOT NULL,
    instructions MEDIUMTEXT NOT NULL,
    max_score DECIMAL(10,2) NOT NULL,
    pass_score DECIMAL(10,2) NOT NULL,
    due_at TIMESTAMP(6) NULL,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_assignment_course (tenant_id, course_id, id),
    FOREIGN KEY (tenant_id, course_id) REFERENCES academy_course(tenant_id, id),
    CHECK (max_score > 0 AND pass_score >= 0 AND pass_score <= max_score)
);

CREATE TABLE lms_submission (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    enrollment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    assignment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    attempt_number INT NOT NULL,
    body MEDIUMTEXT NOT NULL,
    recorded_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    submitted_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_submission_attempt (tenant_id, class_id, enrollment_id, assignment_id, attempt_number),
    FOREIGN KEY (tenant_id, class_id, enrollment_id) REFERENCES academy_enrollment(tenant_id, class_id, id),
    FOREIGN KEY (tenant_id, course_id, assignment_id) REFERENCES lms_assignment(tenant_id, course_id, id),
    CHECK (attempt_number > 0)
);

CREATE TABLE lms_grade (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    submission_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_number INT NOT NULL,
    score DECIMAL(10,2) NOT NULL,
    feedback VARCHAR(2000) NULL,
    graded_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    graded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_grade_revision (tenant_id, submission_id, revision_number),
    FOREIGN KEY (tenant_id, submission_id) REFERENCES lms_submission(tenant_id, id),
    CHECK (revision_number > 0 AND score >= 0)
);

CREATE TABLE lms_certificate_rule (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_number INT NOT NULL,
    require_lessons BOOLEAN NOT NULL,
    require_assignments BOOLEAN NOT NULL,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, course_id, revision_number),
    FOREIGN KEY (tenant_id, course_id) REFERENCES academy_course(tenant_id, id),
    CHECK (revision_number > 0 AND (require_lessons = TRUE OR require_assignments = TRUE))
);

CREATE TABLE lms_certificate (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    class_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    enrollment_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    course_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    rule_revision INT NOT NULL,
    student_name VARCHAR(200) NOT NULL,
    course_title VARCHAR(200) NOT NULL,
    status VARCHAR(16) NOT NULL,
    active_marker INT GENERATED ALWAYS AS (CASE WHEN status = 'ISSUED' THEN 1 ELSE NULL END) STORED,
    issued_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    issued_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    revoked_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    revoked_at TIMESTAMP(6) NULL,
    revocation_reason VARCHAR(500) NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_active_certificate (tenant_id, class_id, enrollment_id, active_marker),
    FOREIGN KEY (tenant_id, class_id, enrollment_id) REFERENCES academy_enrollment(tenant_id, class_id, id),
    FOREIGN KEY (tenant_id, course_id, rule_revision) REFERENCES lms_certificate_rule(tenant_id, course_id, revision_number),
    CHECK (status IN ('ISSUED', 'REVOKED'))
);
