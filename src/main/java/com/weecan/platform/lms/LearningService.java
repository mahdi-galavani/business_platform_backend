package com.weecan.platform.lms;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.access.AuthorizationService;
import com.weecan.platform.identity.TenantContext;
import com.weecan.platform.shared.JpaQueries;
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
        require("SELECT id FROM lms_lesson WHERE tenant_id = ? AND id = ? FOR UPDATE", t, parent(lesson));
        db.update("UPDATE lms_lesson SET published = TRUE WHERE tenant_id = ? AND id = ?", t, str(lesson));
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
}
