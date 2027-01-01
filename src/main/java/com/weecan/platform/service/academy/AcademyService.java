package com.weecan.platform.service.academy;

import com.weecan.platform.service.storefront.StorefrontPhotos;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.commerce.InventoryService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;

/** دوره، کلاس و چرخه ثبت‌نام را در محدوده tenant مدیریت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AcademyService {
    private final JpaQueries db;
    private final AuthorizationService authorization;
    private final AuditWriter audit;
    private final InventoryService inventory;

    private final StorefrontPhotos photos;

    public AcademyService(JpaQueries db, AuthorizationService authorization, AuditWriter audit, InventoryService inventory,
                          StorefrontPhotos photos) {
        this.photos = photos;
        this.db = db;
        this.authorization = authorization;
        this.audit = audit;
        this.inventory = inventory;
    }

    public UUID savePerson(TenantContext context, UUID id, PersonInput input, UUID correlation) {
        write(context);
        if (input == null || (!input.student() && !input.instructor())) throw invalid();
        String name = required(input.displayName(), 200);
        String tenant = tenant(context);
        UUID result = id == null ? id() : id;
        if (id == null) {
            db.update("INSERT INTO academy_person (tenant_id, id, display_name, student, instructor, partner_id) VALUES (?, ?, ?, ?, ?, ?)",
                    tenant, result.toString(), name, input.student(), input.instructor(), string(input.partnerId()));
        } else {
            requireRow("SELECT id FROM academy_person WHERE tenant_id = ? AND id = ? FOR UPDATE", tenant, id.toString());
            if (!input.student() && count("SELECT COUNT(*) FROM academy_enrollment WHERE tenant_id = ? AND student_id = ?", tenant, id.toString()) > 0) throw conflict("Person has enrollment history");
            if (!input.student() && count("SELECT COUNT(*) FROM academy_waitlist WHERE tenant_id = ? AND student_id = ? AND status = 'WAITING'", tenant, id.toString()) > 0) throw conflict("Person is waiting for a class");
            if (!input.instructor() && count("SELECT COUNT(*) FROM academy_class WHERE tenant_id = ? AND instructor_id = ?", tenant, id.toString()) > 0) throw conflict("Person teaches a class");
            db.update("UPDATE academy_person SET display_name = ?, student = ?, instructor = ?, partner_id = ? WHERE tenant_id = ? AND id = ?",
                    name, input.student(), input.instructor(), string(input.partnerId()), tenant, id.toString());
        }
        event(context, result, id == null ? "PERSON_CREATED" : "PERSON_UPDATED", null, correlation);
        return result;
    }

    public UUID saveTerm(TenantContext context, UUID id, TermInput input, UUID correlation) {
        write(context);
        if (input == null || input.startsOn() == null || input.endsOn() == null
                || input.endsOn().isBefore(input.startsOn())) throw invalid();
        String tenant = tenant(context);
        String name = required(input.name(), 200);
        UUID result = id == null ? id() : id;
        if (id == null) {
            db.update("INSERT INTO academy_term (tenant_id, id, name, starts_on, ends_on) VALUES (?, ?, ?, ?, ?)",
                    tenant, result.toString(), name, Date.valueOf(input.startsOn()), Date.valueOf(input.endsOn()));
        } else {
            requireRow("SELECT id FROM academy_term WHERE tenant_id = ? AND id = ? FOR UPDATE", tenant, id.toString());
            List<Object[]> sessions = db.list("""
                    SELECT s.starts_at, s.ends_at FROM academy_session s JOIN academy_class c
                      ON c.tenant_id = s.tenant_id AND c.id = s.class_id
                    WHERE c.tenant_id = ? AND c.term_id = ? AND s.status = 'SCHEDULED'
                    """, row -> row, tenant, id.toString());
            if (!sessions.isEmpty()) {
                ZoneId zone = ZoneId.of((String) requireRow(
                        "SELECT time_zone FROM tenant_branding_profile WHERE tenant_id = ?", tenant)[0]);
                for (Object[] session : sessions) {
                    if (instant(session[0]).atZone(zone).toLocalDate().isBefore(input.startsOn())
                            || instant(session[1]).minusNanos(1).atZone(zone).toLocalDate().isAfter(input.endsOn()))
                        throw conflict("Term contains sessions outside the new dates");
                }
            }
            db.update("UPDATE academy_term SET name = ?, starts_on = ?, ends_on = ? WHERE tenant_id = ? AND id = ?",
                    name, Date.valueOf(input.startsOn()), Date.valueOf(input.endsOn()), tenant, id.toString());
        }
        event(context, result, id == null ? "TERM_CREATED" : "TERM_UPDATED", null, correlation);
        return result;
    }

    public UUID saveCourse(TenantContext context, UUID id, CourseInput input, UUID correlation) {
        write(context);
        if (input == null || input.syllabus() == null || input.syllabus().length() > 60_000
                || input.currency() == null || !input.currency().matches("[A-Z]{3}")) throw invalid();
        String tenant = tenant(context);
        requireRow("SELECT id FROM tenant WHERE id = ? FOR UPDATE", tenant);
        String title = required(input.title(), 200);
        String level = required(input.level(), 80);
        BigDecimal tuition = money(input.tuition());
        UUID result = id == null ? id() : id;
        if (id == null) {
            db.update("INSERT INTO academy_course (tenant_id, id, title, level_name, syllabus, tuition, currency) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    tenant, result.toString(), title, level, input.syllabus(), tuition, input.currency());
        } else {
            requireRow("SELECT id FROM academy_course WHERE tenant_id = ? AND id = ?", tenant, id.toString());
            db.update("UPDATE academy_course SET title = ?, level_name = ?, syllabus = ?, tuition = ?, currency = ? WHERE tenant_id = ? AND id = ?",
                    title, level, input.syllabus(), tuition, input.currency(), tenant, id.toString());
        }
        photos.replaceCourse(tenant, result.toString(), input.gallery());
        Set<UUID> prerequisites = input.prerequisites() == null ? Set.of() : new HashSet<>(input.prerequisites());
        if (prerequisites.stream().anyMatch(Objects::isNull) || prerequisites.contains(result)) throw invalid();
        for (UUID required : prerequisites) {
            requireRow("SELECT id FROM academy_course WHERE tenant_id = ? AND id = ?", tenant, required.toString());
        }
        db.update("DELETE FROM academy_prerequisite WHERE tenant_id = ? AND course_id = ?", tenant, result.toString());
        Map<String, List<String>> graph = new HashMap<>();
        for (var edge : db.list("SELECT course_id, required_course_id FROM academy_prerequisite WHERE tenant_id = ?",
                row -> new String[]{(String) row[0], (String) row[1]}, tenant)) {
            graph.computeIfAbsent(edge[0], ignored -> new ArrayList<>()).add(edge[1]);
        }
        graph.put(result.toString(), prerequisites.stream().map(UUID::toString).toList());
        for (UUID required : prerequisites) {
            if (reaches(graph, required.toString(), result.toString(), new HashSet<>())) throw conflict("Prerequisite cycle");
            db.update("INSERT INTO academy_prerequisite (tenant_id, course_id, required_course_id) VALUES (?, ?, ?)",
                    tenant, result.toString(), required.toString());
        }
        db.update("DELETE FROM academy_kit_item WHERE tenant_id = ? AND course_id = ?", tenant, result.toString());
        Set<UUID> products = new HashSet<>();
        for (KitItem item : input.kit() == null ? List.<KitItem>of() : input.kit()) {
            if (item == null || item.productId() == null || !products.add(item.productId()) || item.quantity() == null
                    || item.quantity().signum() <= 0 || item.quantity().scale() > 3
                    || item.quantity().precision() - item.quantity().scale() > 9) throw invalid();
            db.update("INSERT INTO academy_kit_item (tenant_id, course_id, product_id, quantity) VALUES (?, ?, ?, ?)",
                    tenant, result.toString(), item.productId().toString(), item.quantity());
        }
        event(context, result, id == null ? "COURSE_CREATED" : "COURSE_UPDATED", null, correlation);
        return result;
    }

    public UUID createClass(TenantContext context, ClassInput input, UUID correlation) {
        write(context);
        if (input == null || input.courseId() == null || input.termId() == null || input.instructorId() == null
                || input.capacity() < 1 || input.capacity() > 100_000) throw invalid();
        String tenant = tenant(context);
        Object[] course = requireRow("SELECT tuition, currency FROM academy_course WHERE tenant_id = ? AND id = ?",
                tenant, input.courseId().toString());
        requireRow("SELECT id FROM academy_term WHERE tenant_id = ? AND id = ?", tenant, input.termId().toString());
        requireRow("SELECT id FROM academy_person WHERE tenant_id = ? AND id = ? AND instructor = TRUE FOR UPDATE",
                tenant, input.instructorId().toString());
        UUID result = id();
        db.update("INSERT INTO academy_class (tenant_id, id, course_id, term_id, instructor_id, capacity, tuition, currency) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                tenant, result.toString(), input.courseId().toString(), input.termId().toString(),
                input.instructorId().toString(), input.capacity(), course[0], course[1]);
        event(context, result, "CLASS_CREATED", null, correlation);
        return result;
    }

    public UUID schedule(TenantContext context, UUID classId, SessionInput input, UUID correlation) {
        write(context);
        String tenant = tenant(context);
        openClass(tenant, classId);
        if (input == null || input.startsAt() == null || input.endsAt() == null
                || !input.endsAt().isAfter(input.startsAt())) throw invalid();
        if (input.replacesId() != null) {
            requireRow("SELECT id FROM academy_session WHERE tenant_id = ? AND class_id = ? AND id = ? AND status = 'CANCELLED'",
                    tenant, classId.toString(), input.replacesId().toString());
        }
        ensureSessionFree(tenant, classId, input.startsAt(), input.endsAt(), null);
        UUID result = id();
        db.update("INSERT INTO academy_session (tenant_id, class_id, id, starts_at, ends_at, replaces_id) VALUES (?, ?, ?, ?, ?, ?)",
                tenant, classId.toString(), result.toString(), Timestamp.from(input.startsAt()),
                Timestamp.from(input.endsAt()), string(input.replacesId()));
        event(context, result, input.replacesId() == null ? "SESSION_SCHEDULED" : "MAKEUP_SCHEDULED", null, correlation);
        return result;
    }

    public void changeSession(TenantContext context, UUID classId, UUID sessionId, SessionInput input,
            String reason, boolean cancel, UUID correlation) {
        write(context);
        String tenant = tenant(context);
        openClass(tenant, classId);
        requireRow("SELECT id FROM academy_session WHERE tenant_id = ? AND class_id = ? AND id = ? AND status = 'SCHEDULED'",
                tenant, classId.toString(), sessionId.toString());
        String explanation = required(reason, 500);
        if (cancel) {
            db.update("UPDATE academy_session SET status = 'CANCELLED' WHERE tenant_id = ? AND class_id = ? AND id = ?",
                    tenant, classId.toString(), sessionId.toString());
        } else {
            if (input == null || input.startsAt() == null || input.endsAt() == null
                    || !input.endsAt().isAfter(input.startsAt())) throw invalid();
            ensureSessionFree(tenant, classId, input.startsAt(), input.endsAt(), sessionId);
            db.update("UPDATE academy_session SET starts_at = ?, ends_at = ? WHERE tenant_id = ? AND class_id = ? AND id = ?",
                    Timestamp.from(input.startsAt()), Timestamp.from(input.endsAt()), tenant, classId.toString(), sessionId.toString());
        }
        event(context, sessionId, cancel ? "SESSION_CANCELLED" : "SESSION_RESCHEDULED", explanation, correlation);
    }

    public UUID enroll(TenantContext context, UUID classId, UUID studentId, BigDecimal discount, UUID correlation) {
        write(context);
        ClassRow courseClass = openClass(tenant(context), classId);
        if (count("SELECT COUNT(*) FROM academy_waitlist WHERE tenant_id = ? AND class_id = ? AND status = 'WAITING'",
                tenant(context), classId.toString()) > 0) throw conflict("Promote the first waiting student");
        return enrollLocked(context, classId, studentId, discount, courseClass, correlation);
    }

    public record Publication(String category, String format, String image, boolean published) {}

    /** Publish one offering, never a draft course or a price in an unsupported currency. */
    public void publish(TenantContext context, UUID classId, Publication input) {
        write(context);
        String tenant = tenant(context);
        ClassRow offering = openClass(tenant, classId);
        if (input.category() == null || input.category().isBlank() || input.category().length() > 100
                || input.format() == null || !Set.of("آنلاین", "حضوری", "ترکیبی").contains(input.format())
                || input.category().strip().equals("همه")
                || (input.image() != null && input.image().length() > 500)) throw invalid();
        BigDecimal amount = offering.tuition();
        if ("IRR".equals(offering.currency())) amount = amount.movePointLeft(1);
        if (!Set.of("IRR","IRT").contains(offering.currency()) || amount.stripTrailingZeros().scale() > 0
                || amount.compareTo(BigDecimal.valueOf(9007199254740991L)) > 0) throw invalid();
        db.update("""
                UPDATE academy_class SET public_category=?,public_format=?,public_image=?,published=?
                WHERE tenant_id=? AND id=?
                """, input.category().strip(), input.format(), input.image(), input.published(), tenant, classId.toString());
    }

    /** A paid application grants no seat or learning access before staff verify payment. */
    public record PaymentChoice(String plan, String receipt) {}

    public UUID apply(TenantContext context, UUID classId, PaymentChoice choice) {
        String tenant = tenant(context);
        ClassRow offering = publicClass(tenant, classId);
        Object[] terms = requireRow("SELECT public_format,deposit FROM academy_class WHERE tenant_id=? AND id=?",
                tenant,classId.toString());
        String plan = choice==null ? "FULL" : required(choice.plan(),16);
        boolean onsite = "حضوری".equals(terms[0]);
        BigDecimal due = switch (plan) {
            case "PRE" -> {
                if (!onsite) throw invalid();
                yield BigDecimal.ZERO;
            }
            case "DEPOSIT" -> {
                if (!onsite || terms[1]==null) throw invalid();
                yield new BigDecimal(terms[1].toString());
            }
            case "FULL" -> {
                if (offering.tuition().signum()<=0) throw invalid();
                yield offering.tuition();
            }
            default -> throw invalid();
        };
        String receipt = choice==null || choice.receipt()==null || choice.receipt().isBlank()
                ? null : required(choice.receipt(),120);
        UUID student = customerStudent(context);
        checkEligibility(tenant, classId, student, offering);
        var previous = db.list("""
                SELECT id,plan_code FROM academy_application WHERE tenant_id=? AND class_id=?
                AND student_id=? AND status='PENDING' FOR UPDATE
                """,row -> row,tenant,classId.toString(),student.toString());
        if (!previous.isEmpty()) {
            Object[] prior = previous.getFirst();
            if (!"PRE".equals(prior[1]) || "PRE".equals(plan)) throw conflict("Already pending");
            db.update("""
                    UPDATE academy_application SET plan_code=?,requested_amount=?,total_amount=?,receipt=?
                    WHERE tenant_id=? AND id=?
                    """,plan,due,offering.tuition(),receipt,tenant,prior[0]);
            return UUID.fromString(prior[0].toString());
        }
        UUID request = id();
        db.update("""
                INSERT INTO academy_application (tenant_id,id,class_id,student_id,status,plan_code,requested_amount,total_amount,receipt)
                VALUES (?,?,?,?,'PENDING',?,?,?,?)
                """,tenant,request.toString(),classId.toString(),student.toString(),plan,due,offering.tuition(),receipt);
        return request;
    }

    /** Resolve the locked request and create the actual enrollment in the same transaction. */
    public void decide(TenantContext context, UUID request, String decision, String reference) {
        write(context);
        String tenant = tenant(context);
        Object[] row = requireRow("""
                SELECT class_id,student_id,plan_code,total_amount FROM academy_application WHERE tenant_id=? AND id=? AND status='PENDING' FOR UPDATE
                """,tenant,request.toString());
        if ("APPROVED".equals(decision)) {
            if ("PRE".equals(row[2]) || reference == null || reference.isBlank() || reference.length() > 120) throw invalid();
            UUID classId = UUID.fromString(row[0].toString());
            ClassRow current = publicClass(tenant,classId);
            ClassRow agreed = row[3]==null ? current : new ClassRow(current.courseId(),current.capacity(),
                    (BigDecimal)row[3],current.currency());
            UUID enrollment = enrollLocked(context,classId,UUID.fromString(row[1].toString()),BigDecimal.ZERO,agreed,request);
            db.update("UPDATE academy_application SET enrollment_id=? WHERE tenant_id=? AND id=?",
                    enrollment.toString(),tenant,request.toString());
        } else if (!"REJECTED".equals(decision)) throw invalid();
        db.update("""
                UPDATE academy_application SET status=?,payment_ref=?,reviewer_id=? WHERE tenant_id=? AND id=?
                """,decision,"APPROVED".equals(decision) ? reference.strip() : null,context.actorId().toString(),tenant,request.toString());
    }

    public List<Map<String,Object>> applications(TenantContext context, boolean own) {
        String sql = """
                SELECT a.id,co.title,u.username,u.phone_number,COALESCE(a.total_amount,c.tuition),c.currency,a.status,a.created_at,a.class_id,
                       CASE a.plan_code WHEN 'PRE' THEN 'پیش‌ثبت‌نام' WHEN 'DEPOSIT' THEN 'پیش‌پرداخت' WHEN 'FREE' THEN 'رایگان' ELSE 'کامل' END,
                       COALESCE(a.requested_amount,c.tuition),a.receipt
                FROM academy_application a JOIN academy_class c ON c.tenant_id=a.tenant_id AND c.id=a.class_id
                JOIN academy_course co ON co.tenant_id=c.tenant_id AND co.id=c.course_id
                JOIN academy_customer_person cp ON cp.tenant_id=a.tenant_id AND cp.person_id=a.student_id
                JOIN app_user u ON u.id=cp.user_id WHERE a.tenant_id=?
                """;
        return rows(sql + (own ? " AND cp.user_id=?" : "") + " ORDER BY a.created_at DESC",
                new String[]{"id","title","username","phone","tuition","currency","status","createdAt","classId","plan","due","receipt"},
                own ? new Object[]{tenant(context),context.actorId().toString()} : new Object[]{tenant(context)});
    }

    private ClassRow publicClass(String tenant, UUID classId) {
        ClassRow offering = openClass(tenant, classId);
        requireRow("""
                SELECT c.id FROM academy_class c JOIN academy_term t ON t.tenant_id=c.tenant_id AND t.id=c.term_id
                JOIN tenant_module m ON m.tenant_id=c.tenant_id AND m.module_key='academy' AND m.enabled=TRUE
                WHERE c.tenant_id=? AND c.id=? AND c.published=TRUE AND t.ends_on>=CURRENT_DATE
                """,tenant,classId.toString());
        if (count("SELECT COUNT(*) FROM academy_waitlist WHERE tenant_id=? AND class_id=? AND status='WAITING'",
                tenant,classId.toString()) > 0) throw conflict("This class has a waitlist");
        return offering;
    }

    /** Free registration always uses the signed-in member's own student profile. */
    public UUID customerEnroll(TenantContext context, UUID classId, UUID correlation) {
        ClassRow offering = publicClass(tenant(context), classId);
        if (offering.tuition().signum() > 0) throw conflict("Payment approval required");
        UUID student = customerStudent(context);
        UUID enrollment = enrollLocked(context,classId,student,BigDecimal.ZERO,offering,correlation);
        String tenant = tenant(context);
        int changed = db.update("""
                UPDATE academy_application SET status='APPROVED',plan_code='FREE',requested_amount=0,total_amount=0,enrollment_id=?
                WHERE tenant_id=? AND class_id=? AND student_id=? AND status='PENDING' AND plan_code='PRE'
                """,enrollment.toString(),tenant,classId.toString(),student.toString());
        if (changed==0) db.update("""
                INSERT INTO academy_application (tenant_id,id,class_id,student_id,status,plan_code,requested_amount,total_amount,enrollment_id)
                VALUES (?,?,?,?,'APPROVED','FREE',0,0,?)
                """,tenant,id().toString(),classId.toString(),student.toString(),enrollment.toString());
        return enrollment;
    }

    private UUID customerStudent(TenantContext context) {
        String tenant = tenant(context);
        Object[] account = requireRow("SELECT first_name, last_name, username FROM app_user WHERE id = ? FOR UPDATE",
                context.actorId().toString());
        List<Object[]> linked = db.list("SELECT person_id FROM academy_customer_person WHERE tenant_id = ? AND user_id = ? FOR UPDATE",
                row -> row, tenant, context.actorId().toString());
        UUID studentId;
        if (linked.isEmpty()) {
            String first = account[0] == null ? "" : ((String) account[0]).trim();
            String last = account[1] == null ? "" : ((String) account[1]).trim();
            String name = (first + " " + last).trim();
            if (name.isBlank()) name = ((String) account[2]).trim();
            if (name.isBlank() || name.length() > 200) throw conflict("Complete your account profile before enrolling");
            studentId = id();
            db.update("INSERT INTO academy_person (tenant_id, id, display_name, student, instructor) VALUES (?, ?, ?, TRUE, FALSE)",
                    tenant, studentId.toString(), name);
            db.update("INSERT INTO academy_customer_person (tenant_id, user_id, person_id) VALUES (?, ?, ?)",
                    tenant, context.actorId().toString(), studentId.toString());
        } else {
            studentId = UUID.fromString((String) linked.getFirst()[0]);
        }
        return studentId;
    }

    public List<Map<String, Object>> customerEnrollments(TenantContext context) {
        return rows("""
                SELECT e.id, e.class_id, c.course_id, co.title, e.status, e.tuition, e.discount, e.currency,
                       term.starts_on, term.ends_on,c.simple_course,
                       EXISTS(SELECT 1 FROM academy_video v WHERE v.tenant_id=c.tenant_id AND v.class_id=c.id)
                FROM academy_customer_person customer
                JOIN academy_enrollment e ON e.tenant_id = customer.tenant_id AND e.student_id = customer.person_id
                JOIN academy_class c ON c.tenant_id = e.tenant_id AND c.id = e.class_id
                JOIN academy_course co ON co.tenant_id = c.tenant_id AND co.id = c.course_id
                LEFT JOIN academy_term term ON term.tenant_id = c.tenant_id AND term.id = c.term_id
                WHERE customer.tenant_id = ? AND customer.user_id = ?
                ORDER BY term.starts_on DESC, co.title
                """, new String[]{"enrollmentId", "classId", "courseId", "title", "status", "tuition", "discount", "currency", "startsOn", "endsOn","simple","hasVideo"},
                tenant(context), context.actorId().toString());
    }

    public boolean ownsCustomerEnrollment(TenantContext context, UUID classId, UUID enrollmentId) {
        return db.count("""
                SELECT COUNT(*) FROM academy_customer_person customer
                JOIN academy_enrollment e ON e.tenant_id = customer.tenant_id AND e.student_id = customer.person_id
                WHERE customer.tenant_id = ? AND customer.user_id = ? AND e.class_id = ? AND e.id = ?
                """, tenant(context), context.actorId().toString(), classId.toString(), enrollmentId.toString()) > 0;
    }

    public UUID joinWaitlist(TenantContext context, UUID classId, UUID studentId, UUID correlation) {
        write(context);
        String tenant = tenant(context);
        ClassRow row = openClass(tenant, classId);
        student(tenant, studentId);
        ensureNotEnrolled(tenant, classId, studentId);
        if (countSeats(tenant, classId) < row.capacity()) throw conflict("Seats are available");
        if (count("SELECT COUNT(*) FROM academy_waitlist WHERE tenant_id = ? AND class_id = ? AND student_id = ? AND status = 'WAITING'",
                tenant, classId.toString(), studentId.toString()) > 0) throw conflict("Already waiting");
        UUID result = id();
        db.update("INSERT INTO academy_waitlist (tenant_id, class_id, id, student_id, status) VALUES (?, ?, ?, ?, 'WAITING')",
                tenant, classId.toString(), result.toString(), studentId.toString());
        event(context, result, "WAITLIST_JOINED", null, correlation);
        return result;
    }

    public UUID promote(TenantContext context, UUID classId, UUID entryId, BigDecimal discount, UUID correlation) {
        write(context);
        String tenant = tenant(context);
        ClassRow row = openClass(tenant, classId);
        Object[] first = requireRow("""
                SELECT id, student_id FROM academy_waitlist WHERE tenant_id = ? AND class_id = ? AND status = 'WAITING'
                ORDER BY created_at, id LIMIT 1
                """, tenant, classId.toString());
        if (!entryId.toString().equals(first[0])) throw conflict("Only the first waiting student can be promoted");
        UUID enrollment = enrollLocked(context, classId, UUID.fromString((String) first[1]), discount, row, correlation);
        db.update("UPDATE academy_waitlist SET status = 'PROMOTED' WHERE tenant_id = ? AND class_id = ? AND id = ?",
                tenant, classId.toString(), entryId.toString());
        event(context, entryId, "WAITLIST_PROMOTED", null, correlation);
        return enrollment;
    }

    public void cancelWaitlist(TenantContext context, UUID classId, UUID entryId, String reason, UUID correlation) {
        write(context);
        String tenant = tenant(context);
        openClass(tenant, classId);
        requireRow("SELECT id FROM academy_waitlist WHERE tenant_id = ? AND class_id = ? AND id = ? AND status = 'WAITING'",
                tenant, classId.toString(), entryId.toString());
        db.update("UPDATE academy_waitlist SET status = 'CANCELLED' WHERE tenant_id = ? AND class_id = ? AND id = ?",
                tenant, classId.toString(), entryId.toString());
        event(context, entryId, "WAITLIST_CANCELLED", required(reason, 500), correlation);
    }

    public void finishEnrollment(TenantContext context, UUID classId, UUID enrollmentId, boolean complete,
            String reason, UUID correlation) {
        write(context);
        String tenant = tenant(context);
        openClass(tenant, classId);
        activeEnrollment(tenant, classId, enrollmentId);
        if (complete && (count("SELECT COUNT(*) FROM academy_session WHERE tenant_id = ? AND class_id = ? AND status = 'SCHEDULED'",
                tenant, classId.toString()) == 0
                || count("SELECT COUNT(*) FROM academy_session WHERE tenant_id = ? AND class_id = ? AND status = 'SCHEDULED' AND ends_at > CURRENT_TIMESTAMP(6)",
                    tenant, classId.toString()) > 0)) throw conflict("Class sessions have not finished");
        String status = complete ? "COMPLETED" : "CANCELLED";
        String explanation = complete ? optional(reason, 500) : required(reason, 500);
        inventory.settle(context, "ACADEMY", enrollmentId, false);
        db.update("UPDATE academy_enrollment SET status = ? WHERE tenant_id = ? AND class_id = ? AND id = ?",
                status, tenant, classId.toString(), enrollmentId.toString());
        event(context, enrollmentId, "ENROLLMENT_" + status, explanation, correlation);
    }

    public UUID transfer(TenantContext context, UUID sourceClass, UUID enrollmentId, UUID targetClass,
            BigDecimal discount, String reason, UUID correlation) {
        write(context);
        if (targetClass == null || sourceClass.equals(targetClass)) throw invalid();
        String tenant = tenant(context);
        String explanation = required(reason, 460);
        String first = sourceClass.toString().compareTo(targetClass.toString()) < 0 ? sourceClass.toString() : targetClass.toString();
        String second = first.equals(sourceClass.toString()) ? targetClass.toString() : sourceClass.toString();
        openClass(tenant, UUID.fromString(first));
        openClass(tenant, UUID.fromString(second));
        ClassRow target = openClass(tenant, targetClass);
        Object[] source = activeEnrollment(tenant, sourceClass, enrollmentId);
        if (count("SELECT COUNT(*) FROM academy_waitlist WHERE tenant_id = ? AND class_id = ? AND status = 'WAITING'",
                tenant, targetClass.toString()) > 0) throw conflict("Promote the first waiting student");
        UUID result = enrollLocked(context, targetClass, UUID.fromString((String) source[0]), discount, target, correlation);
        inventory.settle(context, "ACADEMY", enrollmentId, false);
        db.update("UPDATE academy_enrollment SET status = 'TRANSFERRED' WHERE tenant_id = ? AND class_id = ? AND id = ?",
                tenant, sourceClass.toString(), enrollmentId.toString());
        event(context, enrollmentId, "ENROLLMENT_TRANSFERRED", explanation + " -> " + result, correlation);
        return result;
    }

    public void cancelClass(TenantContext context, UUID classId, String reason, UUID correlation) {
        write(context);
        String tenant = tenant(context);
        openClass(tenant, classId);
        String explanation = required(reason, 500);
        List<String> enrollments = db.list("""
                SELECT id FROM academy_enrollment WHERE tenant_id = ? AND class_id = ? AND status = 'ENROLLED' ORDER BY id
                """, row -> (String) row[0], tenant, classId.toString());
        for (String enrollment : enrollments) inventory.settle(context, "ACADEMY", UUID.fromString(enrollment), false);
        db.update("UPDATE academy_class SET status = 'CANCELLED' WHERE tenant_id = ? AND id = ?", tenant, classId.toString());
        db.update("UPDATE academy_enrollment SET status = 'CANCELLED' WHERE tenant_id = ? AND class_id = ? AND status = 'ENROLLED'",
                tenant, classId.toString());
        db.update("UPDATE academy_waitlist SET status = 'CANCELLED' WHERE tenant_id = ? AND class_id = ? AND status = 'WAITING'",
                tenant, classId.toString());
        db.update("UPDATE academy_session SET status = 'CANCELLED' WHERE tenant_id = ? AND class_id = ? AND status = 'SCHEDULED'",
                tenant, classId.toString());
        event(context, classId, "CLASS_CANCELLED", explanation, correlation);
    }

    /** کیت دوره را برای ثبت‌نام در محل مشخص رزرو یا هنگام تحویل از انبار خارج می‌کند. */
    public void kit(TenantContext context, UUID classId, UUID enrollmentId, UUID warehouse, UUID location,
            boolean consume, UUID correlation) {
        write(context);
        String t = tenant(context);
        ClassRow courseClass = openClass(t, classId);
        activeEnrollment(t, classId, enrollmentId);
        List<Object[]> existing = db.list("""
                SELECT warehouse_id, location_id, status FROM inventory_reservation
                WHERE tenant_id = ? AND source_type = 'ACADEMY' AND source_id = ?
                """, row -> row, t, enrollmentId.toString());
        if (consume) {
            if (existing.isEmpty()) throw conflict("Kit is not reserved");
            if (existing.stream().allMatch(row -> "CONSUMED".equals(row[2]))) return;
            if (existing.stream().anyMatch(row -> !"HELD".equals(row[2]))) throw conflict("Kit is not reserved");
            inventory.settle(context, "ACADEMY", enrollmentId, true);
        } else {
            if (warehouse == null || location == null) throw invalid();
            if (!existing.isEmpty()) {
                if (existing.stream().allMatch(row -> warehouse.toString().equals(row[0])
                        && location.toString().equals(row[1]) && "HELD".equals(row[2]))) return;
                throw conflict("Kit already processed");
            }
            Map<UUID, BigDecimal> items = new HashMap<>();
            db.list("SELECT product_id, quantity FROM academy_kit_item WHERE tenant_id = ? AND course_id = ?",
                    row -> {
                        items.put(UUID.fromString((String) row[0]), (BigDecimal) row[1]);
                        return true;
                    }, t, courseClass.courseId());
            if (items.isEmpty()) throw conflict("Course has no kit");
            inventory.hold(context, "ACADEMY", enrollmentId, warehouse, location, items);
        }
        event(context, enrollmentId, consume ? "KIT_CONSUMED" : "KIT_RESERVED", null, correlation);
    }

    public void completeClass(TenantContext context, UUID classId, UUID correlation) {
        write(context);
        String tenant = tenant(context);
        openClass(tenant, classId);
        if (count("SELECT COUNT(*) FROM academy_enrollment WHERE tenant_id = ? AND class_id = ? AND status = 'ENROLLED'",
                tenant, classId.toString()) > 0
                || count("SELECT COUNT(*) FROM academy_waitlist WHERE tenant_id = ? AND class_id = ? AND status = 'WAITING'",
                tenant, classId.toString()) > 0
                || count("SELECT COUNT(*) FROM academy_session WHERE tenant_id = ? AND class_id = ? AND status = 'SCHEDULED' AND ends_at > CURRENT_TIMESTAMP(6)",
                tenant, classId.toString()) > 0) throw conflict("Class has unfinished work");
        db.update("UPDATE academy_class SET status = 'COMPLETED' WHERE tenant_id = ? AND id = ?", tenant, classId.toString());
        event(context, classId, "CLASS_COMPLETED", null, correlation);
    }

    public void attendance(TenantContext context, UUID classId, UUID sessionId, UUID enrollmentId,
            String status, UUID correlation) {
        write(context);
        if (status == null || !Set.of("PRESENT", "ABSENT", "EXCUSED").contains(status)) throw invalid();
        String tenant = tenant(context);
        openClass(tenant, classId);
        activeEnrollment(tenant, classId, enrollmentId);
        requireRow("SELECT id FROM academy_session WHERE tenant_id = ? AND class_id = ? AND id = ? AND status = 'SCHEDULED'",
                tenant, classId.toString(), sessionId.toString());
        db.update("""
                INSERT INTO academy_attendance (tenant_id, class_id, session_id, enrollment_id, status) VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE status = ?
                """, tenant, classId.toString(), sessionId.toString(), enrollmentId.toString(), status, status);
        event(context, enrollmentId, "ATTENDANCE_" + status, sessionId.toString(), correlation);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(TenantContext context, String resource, UUID parent) {
        read(context);
        String tenant = tenant(context);
        return switch (resource) {
            case "offerings" -> rows("""
                    SELECT c.id,co.id,co.title,p.display_name,co.syllabus,t.starts_on,c.public_format,
                           COALESCE(c.original_price,IF(c.currency='IRR',c.tuition/10,c.tuition)),IF(c.original_price IS NULL,NULL,c.tuition),
                           c.deposit,c.published,CAST(co.gallery_json AS CHAR),
                           IF(v.class_id IS NULL,'none','keep'),c.simple_course,c.public_category,c.public_image
                    FROM academy_class c
                    JOIN academy_course co ON co.tenant_id=c.tenant_id AND co.id=c.course_id
                    JOIN academy_person p ON p.tenant_id=c.tenant_id AND p.id=c.instructor_id
                    JOIN academy_term t ON t.tenant_id=c.tenant_id AND t.id=c.term_id
                    LEFT JOIN academy_video v ON v.tenant_id=c.tenant_id AND v.class_id=c.id
                    WHERE c.tenant_id=? AND c.status='OPEN' ORDER BY t.starts_on DESC
                    """,new String[]{"id","courseId","title","teacher","description","startsOn","format","price",
                        "salePrice","deposit","active","galleryJson","videoMode","simple","category","image"},tenant);
            case "people" -> rows("SELECT id, display_name, student, instructor, partner_id FROM academy_person WHERE tenant_id = ? ORDER BY display_name",
                    new String[]{"id", "displayName", "student", "instructor", "partnerId"}, tenant);
            case "terms" -> rows("SELECT id, name, starts_on, ends_on FROM academy_term WHERE tenant_id = ? ORDER BY starts_on DESC",
                    new String[]{"id", "name", "startsOn", "endsOn"}, tenant);
            case "courses" -> rows("SELECT id, title, level_name, syllabus, tuition, currency, CAST(gallery_json AS CHAR) FROM academy_course WHERE tenant_id = ? ORDER BY title",
                    new String[]{"id", "title", "level", "syllabus", "tuition", "currency", "galleryJson"}, tenant);
            case "previews" -> rows("""
                    SELECT CONCAT('/api/v1/public/storefront/photos/', id),
                           CONCAT('data:',content_type,';base64,',REPLACE(TO_BASE64(payload),CHAR(10),''))
                    FROM academy_photo WHERE tenant_id=? AND course_id=?
                    """, new String[]{"url","preview"}, tenant, parent(parent));
            case "prerequisites" -> rows("SELECT course_id, required_course_id FROM academy_prerequisite WHERE tenant_id = ? AND course_id = ?",
                    new String[]{"courseId", "requiredCourseId"}, tenant, parent(parent));
            case "kit" -> rows("SELECT product_id, quantity FROM academy_kit_item WHERE tenant_id = ? AND course_id = ?",
                    new String[]{"productId", "quantity"}, tenant, parent(parent));
            case "classes" -> rows("""
                    SELECT c.id,c.course_id,c.term_id,c.instructor_id,c.capacity,c.tuition,c.currency,c.status,
                           c.published,c.public_category,c.public_format,c.public_image,co.title,co.level_name,
                           t.name,p.display_name,t.ends_on,
                           CASE WHEN v.id IS NOT NULL THEN 'در سایت' WHEN c.status<>'OPEN' THEN 'بسته'
                                WHEN t.ends_on<CURRENT_DATE THEN 'پایان ترم' WHEN c.published=FALSE THEN 'پیش‌نویس'
                                ELSE 'غیرفعال' END
                    FROM academy_class c
                    JOIN academy_course co ON co.tenant_id=c.tenant_id AND co.id=c.course_id
                    JOIN academy_term t ON t.tenant_id=c.tenant_id AND t.id=c.term_id
                    JOIN academy_person p ON p.tenant_id=c.tenant_id AND p.id=c.instructor_id
                    LEFT JOIN academy_visible_class v ON v.tenant_id=c.tenant_id AND v.id=c.id
                    WHERE c.tenant_id=? ORDER BY t.starts_on DESC,co.title,c.id
                    """, new String[]{"id","courseId","termId","instructorId","capacity","tuition","currency","status",
                            "published","category","format","image","title","level","term","teacher","endsOn","visibility"}, tenant);
            case "sessions" -> rows("SELECT id, starts_at, ends_at, status, replaces_id FROM academy_session WHERE tenant_id = ? AND class_id = ? ORDER BY starts_at",
                    new String[]{"id", "startsAt", "endsAt", "status", "replacesId"}, tenant, parent(parent));
            case "enrollments" -> rows("SELECT id, student_id, status, tuition, discount, currency, created_at FROM academy_enrollment WHERE tenant_id = ? AND class_id = ? ORDER BY created_at",
                    new String[]{"id", "studentId", "status", "tuition", "discount", "currency", "createdAt"}, tenant, parent(parent));
            case "waitlist" -> rows("SELECT id, student_id, status, created_at FROM academy_waitlist WHERE tenant_id = ? AND class_id = ? ORDER BY created_at, id",
                    new String[]{"id", "studentId", "status", "createdAt"}, tenant, parent(parent));
            case "attendance" -> rows("SELECT session_id, enrollment_id, status FROM academy_attendance WHERE tenant_id = ? AND class_id = ?",
                    new String[]{"sessionId", "enrollmentId", "status"}, tenant, parent(parent));
            case "events" -> rows("SELECT id, resource_id, event_type, reason, actor_id, occurred_at FROM academy_event WHERE tenant_id = ? AND resource_id = ? ORDER BY occurred_at, id",
                    new String[]{"id", "resourceId", "eventType", "reason", "actorId", "occurredAt"}, tenant, parent(parent));
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    private void checkEligibility(String tenant, UUID classId, UUID studentId, ClassRow row) {
        student(tenant, studentId);
        ensureNotEnrolled(tenant, classId, studentId);
        if (countSeats(tenant, classId) >= row.capacity()) throw conflict("Class is full");
        if (count("""
                SELECT COUNT(*) FROM academy_prerequisite p WHERE p.tenant_id = ? AND p.course_id = ?
                AND NOT EXISTS (SELECT 1 FROM academy_enrollment e JOIN academy_class c
                    ON c.tenant_id = e.tenant_id AND c.id = e.class_id
                    WHERE e.tenant_id = p.tenant_id AND e.student_id = ? AND e.status = 'COMPLETED'
                    AND c.course_id = p.required_course_id)
                """, tenant, row.courseId(), studentId.toString()) > 0) throw conflict("Prerequisites not completed");
    }

    private UUID enrollLocked(TenantContext context, UUID classId, UUID studentId, BigDecimal discount,
            ClassRow row, UUID correlation) {
        String tenant = tenant(context);
        checkEligibility(tenant, classId, studentId, row);
        BigDecimal reduction = money(discount == null ? BigDecimal.ZERO : discount);
        if (reduction.compareTo(row.tuition()) > 0) throw invalid();
        UUID result = id();
        db.update("""
                INSERT INTO academy_enrollment (tenant_id, class_id, id, student_id, status, tuition, discount, currency)
                VALUES (?, ?, ?, ?, 'ENROLLED', ?, ?, ?)
                """, tenant, classId.toString(), result.toString(), studentId.toString(), row.tuition(), reduction, row.currency());
        event(context, result, "ENROLLMENT_CREATED", null, correlation);
        return result;
    }

    private ClassRow openClass(String tenant, UUID classId) {
        Object[] row = requireRow("SELECT course_id, capacity, tuition, currency, status FROM academy_class WHERE tenant_id = ? AND id = ? FOR UPDATE",
                tenant, classId.toString());
        if (!"OPEN".equals(row[4])) throw conflict("Class is closed");
        return new ClassRow((String) row[0], ((Number) row[1]).intValue(), (BigDecimal) row[2], (String) row[3]);
    }

    private void ensureSessionFree(String tenant, UUID classId, Instant start, Instant end, UUID excluded) {
        Object[] schedule = requireRow("""
                SELECT c.instructor_id, c.term_id FROM academy_class c
                WHERE c.tenant_id = ? AND c.id = ?
                """, tenant, classId.toString());
        String instructor = (String) schedule[0];
        requireRow("SELECT id FROM academy_person WHERE tenant_id = ? AND id = ? FOR UPDATE", tenant, instructor);
        requireRow("SELECT id FROM academy_term WHERE tenant_id = ? AND id = ? FOR UPDATE", tenant, schedule[1]);
        Object[] term = requireRow("""
                SELECT t.starts_on, t.ends_on, b.time_zone FROM academy_term t
                JOIN tenant_branding_profile b ON b.tenant_id = t.tenant_id
                WHERE t.tenant_id = ? AND t.id = ?
                """, tenant, schedule[1]);
        ZoneId zone = ZoneId.of((String) term[2]);
        if (start.atZone(zone).toLocalDate().isBefore(localDate(term[0]))
                || end.minusNanos(1).atZone(zone).toLocalDate().isAfter(localDate(term[1]))) throw invalid();
        String sql = """
                SELECT COUNT(*) FROM academy_session s JOIN academy_class c
                  ON c.tenant_id = s.tenant_id AND c.id = s.class_id
                WHERE s.tenant_id = ? AND c.instructor_id = ? AND s.status = 'SCHEDULED'
                  AND s.starts_at < ? AND s.ends_at > ?
                """;
        if (excluded == null ? count(sql, tenant, instructor, Timestamp.from(end), Timestamp.from(start)) > 0
                : count(sql + " AND NOT (s.class_id = ? AND s.id = ?)", tenant, instructor,
                    Timestamp.from(end), Timestamp.from(start), classId.toString(), excluded.toString()) > 0) {
            throw conflict("Session overlaps another session");
        }
    }

    private static LocalDate localDate(Object value) {
        if (value instanceof LocalDate date) return date;
        if (value instanceof Date date) return date.toLocalDate();
        throw new IllegalStateException("Unexpected database date type");
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) return instant;
        if (value instanceof Timestamp timestamp) return timestamp.toInstant();
        throw new IllegalStateException("Unexpected database timestamp type");
    }

    private void student(String tenant, UUID id) {
        if (id == null) throw invalid();
        requireRow("SELECT id FROM academy_person WHERE tenant_id = ? AND id = ? AND student = TRUE FOR UPDATE", tenant, id.toString());
    }
    private void ensureNotEnrolled(String tenant, UUID classId, UUID studentId) {
        if (count("SELECT COUNT(*) FROM academy_enrollment WHERE tenant_id = ? AND class_id = ? AND student_id = ? AND status IN ('ENROLLED', 'COMPLETED')",
                tenant, classId.toString(), studentId.toString()) > 0) throw conflict("Already enrolled");
    }
    private long countSeats(String tenant, UUID classId) {
        return count("SELECT COUNT(*) FROM academy_enrollment WHERE tenant_id = ? AND class_id = ? AND status IN ('ENROLLED', 'COMPLETED')",
                tenant, classId.toString());
    }
    private Object[] activeEnrollment(String tenant, UUID classId, UUID id) {
        return requireRow("SELECT student_id FROM academy_enrollment WHERE tenant_id = ? AND class_id = ? AND id = ? AND status = 'ENROLLED'",
                tenant, classId.toString(), id.toString());
    }
    private void event(TenantContext context, UUID resource, String type, String reason, UUID correlation) {
        db.update("INSERT INTO academy_event (tenant_id, id, resource_id, event_type, reason, actor_id) VALUES (?, ?, ?, ?, ?, ?)",
                tenant(context), id().toString(), resource.toString(), type, optional(reason, 500), context.actorId().toString());
        audit.append(new AuditEvent(context.tenantId(), context.actorId(), AuditEvent.Action.ACADEMY_CHANGED,
                AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.ACADEMY, resource, correlation));
    }
    private void read(TenantContext context) { permission(context, "academy.read"); }
    private void write(TenantContext context) { permission(context, "academy.manage"); }
    private void permission(TenantContext context, String key) {
        Objects.requireNonNull(context);
    }
    private Object[] requireRow(String sql, Object... args) {
        List<Object[]> rows = db.list(sql, row -> row, args);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }
    private long count(String sql, Object... args) { return db.count(sql, args); }
    private List<Map<String, Object>> rows(String sql, String[] keys, Object... args) {
        return db.list(sql, row -> {
            Map<String, Object> value = new LinkedHashMap<>();
            for (int i = 0; i < keys.length; i++) value.put(keys[i], row[i]);
            return value;
        }, args);
    }
    private static boolean reaches(Map<String, List<String>> graph, String current, String target, Set<String> seen) {
        if (current.equals(target)) return true;
        if (!seen.add(current)) return false;
        for (String next : graph.getOrDefault(current, List.of())) if (reaches(graph, next, target, seen)) return true;
        return false;
    }
    private static String tenant(TenantContext context) { return context.tenantId().toString(); }
    private static String parent(UUID id) { if (id == null) throw invalid(); return id.toString(); }
    private static String string(UUID id) { return id == null ? null : id.toString(); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static String required(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw invalid();
        return value.strip();
    }
    private static String optional(String value, int max) { return value == null ? null : required(value, max); }
    private static BigDecimal money(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.scale() > 2 || value.precision() - value.scale() > 17) throw invalid();
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid academy input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    private record ClassRow(String courseId, int capacity, BigDecimal tuition, String currency) { }
    public record PersonInput(String displayName, boolean student, boolean instructor, UUID partnerId) { }
    public record TermInput(String name, LocalDate startsOn, LocalDate endsOn) { }
    public record KitItem(UUID productId, BigDecimal quantity) { }
    public record CourseInput(String title, String level, String syllabus, BigDecimal tuition, String currency,
            List<UUID> prerequisites, List<KitItem> kit, List<String> gallery) {
        public CourseInput(String title, String level, String syllabus, BigDecimal tuition, String currency,
                           List<UUID> prerequisites, List<KitItem> kit) {
            this(title, level, syllabus, tuition, currency, prerequisites, kit, null);
        }
    }
    public record ClassInput(UUID courseId, UUID termId, UUID instructorId, int capacity) { }
    public record SessionInput(Instant startsAt, Instant endsAt, UUID replacesId) { }
}
