package com.weecan.platform.lms;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.access.AuthorizationService;
import com.weecan.platform.identity.TenantContext;
import com.weecan.platform.shared.JpaQueries;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** تکلیف، نمره، قواعد صدور و تاریخچه گواهی آموزشی را مدیریت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AssessmentService {
    private final JpaQueries db;
    private final AuthorizationService authorization;

    public AssessmentService(JpaQueries db, AuthorizationService authorization) {
        this.db = db;
        this.authorization = authorization;
    }

    public UUID assignment(TenantContext context, UUID course, AssignmentInput input) {
        permit(context, true);
        if (input == null) throw invalid();
        BigDecimal max = score(input.maxScore()), pass = score(input.passScore());
        if (max.signum() <= 0 || pass.compareTo(max) > 0) throw invalid();
        String t = tenant(context);
        lockCourse(t, course);
        UUID result = id();
        db.update("""
                INSERT INTO lms_assignment (tenant_id, id, course_id, title, instructions, max_score, pass_score, due_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, t, str(result), str(course), text(input.title(), 200), text(input.instructions(), 1000000), max, pass,
                input.dueAt() == null ? null : Timestamp.from(input.dueAt()));
        return result;
    }

    public void publish(TenantContext context, UUID assignment) {
        permit(context, true);
        String t = tenant(context);
        Object[] row = require("SELECT course_id FROM lms_assignment WHERE tenant_id = ? AND id = ?", t, parent(assignment));
        lockCourse(t, UUID.fromString((String) row[0]));
        db.update("UPDATE lms_assignment SET published = TRUE WHERE tenant_id = ? AND id = ?", t, str(assignment));
    }

    public UUID submit(TenantContext context, UUID classId, UUID enrollment, UUID assignment, String body) {
        permit(context, true);
        String t = tenant(context);
        Object[] e = enrollment(t, classId, enrollment);
        if (!"ENROLLED".equals(e[1])) throw conflict("Enrollment is not active");
        require("SELECT id FROM lms_assignment WHERE tenant_id = ? AND course_id = ? AND id = ? AND published = TRUE",
                t, e[0], parent(assignment));
        long attempt = db.count("""
                SELECT COALESCE(MAX(attempt_number), 0) FROM lms_submission
                WHERE tenant_id = ? AND class_id = ? AND enrollment_id = ? AND assignment_id = ?
                """, t, str(classId), str(enrollment), str(assignment)) + 1;
        UUID result = id();
        db.update("""
                INSERT INTO lms_submission (tenant_id, id, class_id, enrollment_id, course_id, assignment_id,
                attempt_number, body, recorded_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, t, str(result), str(classId), str(enrollment), e[0], str(assignment), attempt,
                text(body, 1000000), str(context.actorId()));
        return result;
    }

    public UUID grade(TenantContext context, UUID submission, GradeInput input) {
        permit(context, true);
        if (input == null) throw invalid();
        BigDecimal score = score(input.score());
        String t = tenant(context);
        Object[] s = require("""
                SELECT s.class_id, s.enrollment_id, a.max_score FROM lms_submission s JOIN lms_assignment a
                ON a.tenant_id = s.tenant_id AND a.id = s.assignment_id WHERE s.tenant_id = ? AND s.id = ?
                """, t, parent(submission));
        enrollment(t, UUID.fromString((String) s[0]), UUID.fromString((String) s[1]));
        if (score.compareTo((BigDecimal) s[2]) > 0) throw invalid();
        long revision = db.count("SELECT COALESCE(MAX(revision_number), 0) FROM lms_grade WHERE tenant_id = ? AND submission_id = ?",
                t, str(submission)) + 1;
        UUID result = id();
        db.update("""
                INSERT INTO lms_grade (tenant_id, id, submission_id, revision_number, score, feedback, graded_by)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, t, str(result), str(submission), revision, score, input.feedback() == null ? null : text(input.feedback(), 2000),
                str(context.actorId()));
        return result;
    }

    public long rule(TenantContext context, UUID course, RuleInput input) {
        permit(context, true);
        if (input == null || (!input.requireLessons() && !input.requireAssignments())) throw invalid();
        String t = tenant(context);
        lockCourse(t, course);
        long revision = db.count("SELECT COALESCE(MAX(revision_number), 0) FROM lms_certificate_rule WHERE tenant_id = ? AND course_id = ?",
                t, str(course)) + 1;
        db.update("""
                INSERT INTO lms_certificate_rule (tenant_id, course_id, revision_number, require_lessons, require_assignments, created_by)
                VALUES (?, ?, ?, ?, ?, ?)
                """, t, str(course), revision, input.requireLessons(), input.requireAssignments(), str(context.actorId()));
        return revision;
    }

    public UUID issue(TenantContext context, UUID classId, UUID enrollment) {
        permit(context, true);
        String t = tenant(context);
        Object[] c = require("SELECT course_id FROM academy_class WHERE tenant_id = ? AND id = ?", t, parent(classId));
        UUID course = UUID.fromString((String) c[0]);
        lockCourse(t, course);
        Object[] e = enrollment(t, classId, enrollment);
        if (!List.of("ENROLLED", "COMPLETED").contains(e[1])) throw conflict("Enrollment is not eligible");
        List<Object[]> existing = db.list("""
                SELECT id FROM lms_certificate WHERE tenant_id = ? AND class_id = ? AND enrollment_id = ? AND status = 'ISSUED'
                """, row -> row, t, str(classId), str(enrollment));
        if (!existing.isEmpty()) return UUID.fromString((String) existing.getFirst()[0]);
        Object[] rule = require("""
                SELECT revision_number, require_lessons, require_assignments FROM lms_certificate_rule
                WHERE tenant_id = ? AND course_id = ? ORDER BY revision_number DESC LIMIT 1
                """, t, str(course));
        if (Boolean.TRUE.equals(rule[1])) {
            long total = db.count("SELECT COUNT(*) FROM lms_lesson WHERE tenant_id = ? AND course_id = ? AND published = TRUE", t, str(course));
            long done = db.count("""
                    SELECT COUNT(*) FROM lms_progress p JOIN lms_lesson l ON l.tenant_id = p.tenant_id AND l.id = p.lesson_id
                    WHERE p.tenant_id = ? AND p.class_id = ? AND p.enrollment_id = ? AND p.course_id = ? AND l.published = TRUE
                    """, t, str(classId), str(enrollment), str(course));
            if (total == 0 || done != total) throw conflict("Published lessons are not complete");
        }
        if (Boolean.TRUE.equals(rule[2])) {
            List<Object[]> assignments = db.list("""
                    SELECT id, pass_score FROM lms_assignment WHERE tenant_id = ? AND course_id = ? AND published = TRUE
                    """, row -> row, t, str(course));
            if (assignments.isEmpty()) throw conflict("No published assignments");
            for (Object[] a : assignments) {
                Object[] latest = requireOrEmpty("""
                        SELECT id FROM lms_submission WHERE tenant_id = ? AND class_id = ? AND enrollment_id = ? AND assignment_id = ?
                        ORDER BY attempt_number DESC LIMIT 1
                        """, t, str(classId), str(enrollment), a[0]);
                if (latest == null) throw conflict("Assignment has no submission");
                List<Object[]> latestGrade = db.list("""
                        SELECT score FROM lms_grade WHERE tenant_id = ? AND submission_id = ? ORDER BY revision_number DESC LIMIT 1
                        """, row -> row, t, latest[0]);
                if (latestGrade.isEmpty() || ((BigDecimal) latestGrade.getFirst()[0]).compareTo((BigDecimal) a[1]) < 0)
                    throw conflict("Latest assignment attempt has not passed");
            }
        }
        Object[] names = require("""
                SELECT p.display_name, c.title FROM academy_enrollment e JOIN academy_person p
                ON p.tenant_id = e.tenant_id AND p.id = e.student_id JOIN academy_course c
                ON c.tenant_id = e.tenant_id AND c.id = ? WHERE e.tenant_id = ? AND e.class_id = ? AND e.id = ?
                """, str(course), t, str(classId), str(enrollment));
        UUID result = id();
        db.update("""
                INSERT INTO lms_certificate (tenant_id, id, class_id, enrollment_id, course_id, rule_revision,
                student_name, course_title, status, issued_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ISSUED', ?)
                """, t, str(result), str(classId), str(enrollment), str(course), rule[0], names[0], names[1], str(context.actorId()));
        return result;
    }

    public void revoke(TenantContext context, UUID certificate, String reason) {
        permit(context, true);
        String t = tenant(context), explanation = text(reason, 500);
        Object[] row = require("SELECT status FROM lms_certificate WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(certificate));
        if ("REVOKED".equals(row[0])) return;
        db.update("""
                UPDATE lms_certificate SET status = 'REVOKED', revoked_by = ?, revoked_at = CURRENT_TIMESTAMP(6),
                revocation_reason = ? WHERE tenant_id = ? AND id = ?
                """, str(context.actorId()), explanation, t, str(certificate));
    }

    public List<Map<String, Object>> list(TenantContext context, String resource, UUID parent) {
        permit(context, false);
        String t = tenant(context), p = parent(parent);
        return switch (resource) {
            case "assignments" -> rows("""
                    SELECT id, title, instructions, max_score, pass_score, due_at, published
                    FROM lms_assignment WHERE tenant_id = ? AND course_id = ? ORDER BY title, id
                    """, "id title instructions maxScore passScore dueAt published", t, p);
            case "submissions" -> rows("""
                    SELECT id, assignment_id, attempt_number, body, recorded_by, submitted_at
                    FROM lms_submission WHERE tenant_id = ? AND enrollment_id = ? ORDER BY assignment_id, attempt_number
                    """, "id assignmentId attempt body recordedBy submittedAt", t, p);
            case "grades" -> rows("""
                    SELECT id, revision_number, score, feedback, graded_by, graded_at FROM lms_grade
                    WHERE tenant_id = ? AND submission_id = ? ORDER BY revision_number
                    """, "id revision score feedback gradedBy gradedAt", t, p);
            case "rules" -> rows("""
                    SELECT revision_number, require_lessons, require_assignments, created_by, created_at
                    FROM lms_certificate_rule WHERE tenant_id = ? AND course_id = ? ORDER BY revision_number
                    """, "revision requireLessons requireAssignments createdBy createdAt", t, p);
            case "certificates" -> rows("""
                    SELECT id, course_id, rule_revision, student_name, course_title, status, issued_at, revoked_at, revocation_reason
                    FROM lms_certificate WHERE tenant_id = ? AND enrollment_id = ? ORDER BY issued_at
                    """, "id courseId ruleRevision studentName courseTitle status issuedAt revokedAt reason", t, p);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    private Object[] enrollment(String t, UUID classId, UUID enrollment) {
        return require("""
                SELECT c.course_id, e.status FROM academy_enrollment e JOIN academy_class c
                ON c.tenant_id = e.tenant_id AND c.id = e.class_id
                WHERE e.tenant_id = ? AND e.class_id = ? AND e.id = ? FOR UPDATE
                """, t, parent(classId), parent(enrollment));
    }
    private void lockCourse(String t, UUID course) {
        require("SELECT id FROM academy_course WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(course));
    }
    private Object[] requireOrEmpty(String sql, Object... args) {
        List<Object[]> rows = db.list(sql, row -> row, args);
        return rows.isEmpty() ? null : rows.getFirst();
    }
    private Object[] require(String sql, Object... args) {
        Object[] row = requireOrEmpty(sql, args);
        if (row == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return row;
    }
    private List<Map<String, Object>> rows(String sql, String names, Object... args) {
        String[] keys = names.split(" ");
        return db.list(sql, row -> {
            Map<String, Object> result = new LinkedHashMap<>();
            for (int i = 0; i < keys.length; i++) result.put(keys[i], row[i]);
            return result;
        }, args);
    }
    private void permit(TenantContext c, boolean write) {
        if (c == null || !authorization.hasTenantWidePermission(c.tenantId(), c.actorId(), "lms", write ? "lms.manage" : "lms.read"))
            throw new AccessDeniedException("Operation denied");
    }
    private static BigDecimal score(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.scale() > 2 || value.precision() - value.scale() > 8) throw invalid();
        return value.setScale(2);
    }
    private static String text(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw invalid();
        return value.strip();
    }
    private static String tenant(TenantContext c) { return c.tenantId().toString(); }
    private static String str(UUID id) { return id.toString(); }
    private static String parent(UUID id) { if (id == null) throw invalid(); return str(id); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid assessment input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    public record AssignmentInput(String title, String instructions, BigDecimal maxScore, BigDecimal passScore, Instant dueAt) { }
    public record GradeInput(BigDecimal score, String feedback) { }
    public record RuleInput(boolean requireLessons, boolean requireAssignments) { }
}
