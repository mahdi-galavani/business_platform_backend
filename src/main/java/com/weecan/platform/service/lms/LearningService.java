package com.weecan.platform.service.lms;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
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

/** فصل، درس متنی و پیشرفت ثبت‌نام آموزشی را مدیریت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class LearningService {
    private final JpaQueries db;
    private final AuthorizationService authorization;

    public LearningService(JpaQueries db, AuthorizationService authorization) {
        this.db = db;
        this.authorization = authorization;
    }

    public UUID chapter(TenantContext context, UUID course, ChapterInput input) {
        permit(context, true);
        if (input == null || input.position() <= 0) throw invalid();
        String t = tenant(context);
        require("SELECT id FROM academy_course WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(course));
        if (db.count("SELECT COUNT(*) FROM lms_chapter WHERE tenant_id = ? AND course_id = ? AND position_number = ?",
                t, parent(course), input.position()) > 0) throw conflict("Chapter position already used");
        UUID result = id();
        db.update("INSERT INTO lms_chapter (tenant_id, id, course_id, title, position_number) VALUES (?, ?, ?, ?, ?)",
                t, str(result), str(course), text(input.title(), 200), input.position());
        return result;
    }

    public void updateChapter(TenantContext context, UUID course, UUID chapter, ChapterInput input) {
        permit(context, true);
        if (input == null || input.position() <= 0) throw invalid();
        String t = tenant(context);
        require("SELECT id FROM academy_course WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(course));
        require("SELECT id FROM lms_chapter WHERE tenant_id = ? AND course_id = ? AND id = ?", t, str(course), parent(chapter));
        if (db.count("""
                SELECT COUNT(*) FROM lms_chapter WHERE tenant_id = ? AND course_id = ? AND position_number = ? AND id <> ?
                """, t, str(course), input.position(), str(chapter)) > 0) throw conflict("Chapter position already used");
        db.update("UPDATE lms_chapter SET title = ?, position_number = ? WHERE tenant_id = ? AND id = ?",
                text(input.title(), 200), input.position(), t, str(chapter));
    }

    public UUID lesson(TenantContext context, UUID chapter, UUID lesson, LessonInput input) {
        permit(context, true);
        if (input == null || input.position() <= 0) throw invalid();
        String t = tenant(context), title = text(input.title(), 200), body = text(input.body(), 1000000);
        Object[] c = require("SELECT course_id FROM lms_chapter WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(chapter));
        if (db.count("""
                SELECT COUNT(*) FROM lms_lesson WHERE tenant_id = ? AND chapter_id = ? AND position_number = ? AND id <> ?
                """, t, str(chapter), input.position(), lesson == null ? "" : str(lesson)) > 0) throw conflict("Lesson position already used");
        Timestamp available = input.availableAt() == null ? null : Timestamp.from(input.availableAt());
        if (lesson == null) {
            lesson = id();
            db.update("""
                    INSERT INTO lms_lesson (tenant_id, id, course_id, chapter_id, title, body, position_number, available_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, t, str(lesson), c[0], str(chapter), title, body, input.position(), available);
        } else {
            Object[] existing = require("SELECT published FROM lms_lesson WHERE tenant_id = ? AND chapter_id = ? AND id = ? FOR UPDATE",
                    t, str(chapter), str(lesson));
            if (Boolean.TRUE.equals(existing[0])) throw conflict("Published lesson cannot be edited");
            db.update("""
                    UPDATE lms_lesson SET title = ?, body = ?, position_number = ?, available_at = ?
                    WHERE tenant_id = ? AND id = ?
                    """, title, body, input.position(), available, t, str(lesson));
        }
        return lesson;
    }

    public void publish(TenantContext context, UUID lesson) {
        permit(context, true);
        String t = tenant(context);
        Object[] row = require("SELECT course_id FROM lms_lesson WHERE tenant_id = ? AND id = ?", t, parent(lesson));
        require("SELECT id FROM academy_course WHERE tenant_id = ? AND id = ? FOR UPDATE", t, row[0]);
        require("SELECT id FROM lms_lesson WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(lesson));
        db.update("UPDATE lms_lesson SET published = TRUE WHERE tenant_id = ? AND id = ?", t, str(lesson));
    }

    /** ارجاع رسانه را به پیش‌نویس درس متصل می‌کند. */
    public UUID media(TenantContext context, UUID lesson, MediaInput input) {
        permit(context, true);
        if (input == null || input.assetReference() == null || input.type() == null
                || !List.of("FILE", "VIDEO").contains(input.type())) throw invalid();
        String t = tenant(context);
        Object[] row = require("SELECT published FROM lms_lesson WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(lesson));
        if (Boolean.TRUE.equals(row[0])) throw conflict("Published lesson cannot be edited");
        UUID result = id();
        db.update("""
                INSERT INTO lms_lesson_media (tenant_id, id, lesson_id, media_type, asset_reference, title)
                VALUES (?, ?, ?, ?, ?, ?)
                """, t, str(result), str(lesson), input.type(), str(input.assetReference()), text(input.title(), 200));
        return result;
    }

    public void removeMedia(TenantContext context, UUID lesson, UUID media) {
        permit(context, true);
        String t = tenant(context);
        Object[] row = require("SELECT published FROM lms_lesson WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(lesson));
        if (Boolean.TRUE.equals(row[0])) throw conflict("Published lesson cannot be edited");
        require("SELECT id FROM lms_lesson_media WHERE tenant_id = ? AND lesson_id = ? AND id = ?", t, str(lesson), parent(media));
        db.update("DELETE FROM lms_lesson_media WHERE tenant_id = ? AND lesson_id = ? AND id = ?", t, str(lesson), str(media));
    }

    /** نمای مدیریتی کلاس و نمای آموزشی یک ثبت‌نام را آماده می‌کند. */
    public Map<String, Object> classroom(TenantContext context, UUID classId) {
        permit(context, false);
        String t = tenant(context);
        Object[] c = require("""
                SELECT c.course_id, co.title, c.instructor_id, c.status FROM academy_class c
                JOIN academy_course co ON co.tenant_id = c.tenant_id AND co.id = c.course_id
                WHERE c.tenant_id = ? AND c.id = ?
                """, t, parent(classId));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("courseId", c[0]); result.put("title", c[1]); result.put("instructorId", c[2]); result.put("status", c[3]);
        result.put("roster", rows("""
                SELECT e.id, e.student_id, p.display_name, e.status,
                    (SELECT COUNT(*) FROM lms_progress lp WHERE lp.tenant_id = e.tenant_id
                     AND lp.class_id = e.class_id AND lp.enrollment_id = e.id) AS completed_lessons
                FROM academy_enrollment e JOIN academy_person p ON p.tenant_id = e.tenant_id AND p.id = e.student_id
                WHERE e.tenant_id = ? AND e.class_id = ? ORDER BY p.display_name
                """, "enrollmentId studentId studentName status completedLessons", t, str(classId)));
        return result;
    }

    public Map<String, Object> learner(TenantContext context, UUID classId, UUID enrollment) {
        permit(context, false);
        String t = tenant(context);
        Object[] e = require("""
                SELECT c.course_id, co.title, p.display_name, e.status FROM academy_enrollment e
                JOIN academy_class c ON c.tenant_id = e.tenant_id AND c.id = e.class_id
                JOIN academy_course co ON co.tenant_id = c.tenant_id AND co.id = c.course_id
                JOIN academy_person p ON p.tenant_id = e.tenant_id AND p.id = e.student_id
                WHERE e.tenant_id = ? AND e.class_id = ? AND e.id = ?
                """, t, parent(classId), parent(enrollment));
        if (!List.of("ENROLLED", "COMPLETED").contains(e[3])) throw conflict("Enrollment is not active");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("courseId", e[0]); result.put("title", e[1]); result.put("studentName", e[2]); result.put("status", e[3]);
        result.put("lessons", rows("""
                SELECT l.id, l.title, l.body, ch.title, p.completed_at FROM lms_lesson l
                JOIN lms_chapter ch ON ch.tenant_id = l.tenant_id AND ch.id = l.chapter_id
                LEFT JOIN lms_progress p ON p.tenant_id = l.tenant_id AND p.lesson_id = l.id AND p.class_id = ? AND p.enrollment_id = ?
                WHERE l.tenant_id = ? AND l.course_id = ? AND l.published = TRUE
                AND (l.available_at IS NULL OR l.available_at <= CURRENT_TIMESTAMP(6))
                ORDER BY ch.position_number, l.position_number
                """, "id title body chapter completedAt", str(classId), str(enrollment), t, e[0]));
        result.put("media", rows("""
                SELECT m.lesson_id, m.media_type, m.asset_reference, m.title FROM lms_lesson_media m JOIN lms_lesson l
                ON l.tenant_id = m.tenant_id AND l.id = m.lesson_id WHERE m.tenant_id = ? AND l.course_id = ?
                AND l.published = TRUE AND (l.available_at IS NULL OR l.available_at <= CURRENT_TIMESTAMP(6))
                """, "lessonId type assetReference title", t, e[0]));
        result.put("assignments", rows("""
                SELECT a.id, a.title, a.instructions, a.max_score, a.pass_score, a.due_at,
                    (SELECT COUNT(*) FROM lms_submission s WHERE s.tenant_id = a.tenant_id AND s.assignment_id = a.id
                     AND s.class_id = ? AND s.enrollment_id = ?) AS attempts
                FROM lms_assignment a WHERE a.tenant_id = ? AND a.course_id = ? AND a.published = TRUE ORDER BY a.title
                """, "id title instructions maxScore passScore dueAt attempts", str(classId), str(enrollment), t, e[0]));
        return result;
    }

    /** تکمیل درس را برای ثبت‌نام همان دوره ثبت می‌کند. */
    public void complete(TenantContext context, UUID classId, UUID enrollment, UUID lesson) {
        permit(context, true);
        String t = tenant(context);
        Object[] e = require("""
                SELECT c.course_id, e.status FROM academy_enrollment e JOIN academy_class c
                    ON c.tenant_id = e.tenant_id AND c.id = e.class_id
                WHERE e.tenant_id = ? AND e.class_id = ? AND e.id = ? FOR UPDATE
                """, t, parent(classId), parent(enrollment));
        if (!"ENROLLED".equals(e[1])) throw conflict("Enrollment is not active");
        require("""
                SELECT id FROM lms_lesson WHERE tenant_id = ? AND course_id = ? AND id = ? AND published = TRUE
                AND (available_at IS NULL OR available_at <= CURRENT_TIMESTAMP(6))
                """, t, e[0], parent(lesson));
        if (db.count("SELECT COUNT(*) FROM lms_progress WHERE tenant_id = ? AND class_id = ? AND enrollment_id = ? AND lesson_id = ?",
                t, str(classId), str(enrollment), str(lesson)) > 0) return;
        db.update("""
                INSERT INTO lms_progress (tenant_id, class_id, enrollment_id, course_id, lesson_id, recorded_by)
                VALUES (?, ?, ?, ?, ?, ?)
                """, t, str(classId), str(enrollment), e[0], str(lesson), str(context.actorId()));
    }

    public List<Map<String, Object>> list(TenantContext context, String resource, UUID parent) {
        permit(context, false);
        String t = tenant(context);
        return switch (resource) {
            case "chapters" -> rows("SELECT id, title, position_number FROM lms_chapter WHERE tenant_id = ? AND course_id = ? ORDER BY position_number",
                    "id title position", t, parent(parent));
            case "lessons" -> rows("""
                    SELECT id, title, body, position_number, published, available_at FROM lms_lesson
                    WHERE tenant_id = ? AND chapter_id = ? ORDER BY position_number
                    """, "id title body position published availableAt", t, parent(parent));
            case "progress" -> rows("""
                    SELECT lesson_id, completed_at, recorded_by FROM lms_progress
                    WHERE tenant_id = ? AND enrollment_id = ? ORDER BY completed_at
                    """, "lessonId completedAt recordedBy", t, parent(parent));
            case "media" -> rows("""
                    SELECT id, media_type, asset_reference, title FROM lms_lesson_media
                    WHERE tenant_id = ? AND lesson_id = ? ORDER BY title, id
                    """, "id type assetReference title", t, parent(parent));
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    private void permit(TenantContext c, boolean write) {
        if (c == null || !authorization.hasTenantWidePermission(c.tenantId(), c.actorId(), "lms", write ? "lms.manage" : "lms.read"))
            throw new AccessDeniedException("Operation denied");
    }
    private Object[] require(String sql, Object... args) {
        List<Object[]> rows = db.list(sql, row -> row, args);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }
    private List<Map<String, Object>> rows(String sql, String names, Object... args) {
        String[] keys = names.split(" ");
        return db.list(sql, row -> {
            Map<String, Object> result = new LinkedHashMap<>();
            for (int i = 0; i < keys.length; i++) result.put(keys[i], row[i]);
            return result;
        }, args);
    }
    private static String text(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw invalid();
        return value.strip();
    }
    private static String tenant(TenantContext c) { return c.tenantId().toString(); }
    private static String str(UUID id) { return id.toString(); }
    private static String parent(UUID id) { if (id == null) throw invalid(); return str(id); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid learning input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    public record ChapterInput(String title, int position) { }
    public record LessonInput(String title, String body, int position, Instant availableAt) { }
    public record MediaInput(String type, UUID assetReference, String title) { }
}
