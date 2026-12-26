package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weecan.platform.service.crm.CrmService;
import com.weecan.platform.service.lms.LearningService;
import com.weecan.platform.service.lms.AssessmentService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class LearningCrmIntegrationTest {
    @Autowired LearningService learning;
    @Autowired AssessmentService assessment;
    @Autowired CrmService crm;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
    }

    @Test
    void recordsPublishedLessonProgressAndConsentHistory() {
        UUID tenant = UUID.randomUUID(), actor = UUID.randomUUID(), role = UUID.randomUUID();
        UUID student = UUID.randomUUID(), teacher = UUID.randomUUID(), course = UUID.randomUUID();
        UUID term = UUID.randomUUID(), classId = UUID.randomUUID(), enrollment = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'Learning test', 'ACTIVE')", tenant.toString());
        jdbc.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')", actor.toString(), "learning-" + actor);
        jdbc.update("INSERT INTO tenant_membership(tenant_id, user_id, active) VALUES (?, ?, TRUE)", tenant.toString(), actor.toString());
        jdbc.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'learning-test')", tenant.toString(), role.toString());
        jdbc.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), actor.toString(), role.toString());
        for (String module : new String[]{"lms", "crm"}) {
            jdbc.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, ?, TRUE)", tenant.toString(), module);
            jdbc.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, ?, 'ALL')",
                    tenant.toString(), role.toString(), module + ".manage");
        }
        jdbc.update("INSERT INTO academy_person(tenant_id, id, display_name, student, instructor) VALUES (?, ?, 'Student', TRUE, FALSE)",
                tenant.toString(), student.toString());
        jdbc.update("INSERT INTO academy_person(tenant_id, id, display_name, student, instructor) VALUES (?, ?, 'Teacher', FALSE, TRUE)",
                tenant.toString(), teacher.toString());
        jdbc.update("INSERT INTO academy_course(tenant_id, id, title, level_name, syllabus, tuition, currency) VALUES (?, ?, 'Course', 'Basic', 'Text', 10, 'IRR')",
                tenant.toString(), course.toString());
        jdbc.update("INSERT INTO academy_term(tenant_id, id, name, starts_on, ends_on) VALUES (?, ?, 'Term', CURRENT_DATE, CURRENT_DATE)",
                tenant.toString(), term.toString());
        jdbc.update("""
                INSERT INTO academy_class(tenant_id, id, course_id, term_id, instructor_id, capacity, tuition, currency)
                VALUES (?, ?, ?, ?, ?, 1, 10, 'IRR')
                """, tenant.toString(), classId.toString(), course.toString(), term.toString(), teacher.toString());
        jdbc.update("""
                INSERT INTO academy_enrollment(tenant_id, class_id, id, student_id, status, tuition, discount, currency)
                VALUES (?, ?, ?, ?, 'ENROLLED', 10, 0, 'IRR')
                """, tenant.toString(), classId.toString(), enrollment.toString(), student.toString());
        var context = new TenantContext(tenant, actor);
        UUID chapter = learning.chapter(context, course, new LearningService.ChapterInput("Chapter", 1));
        UUID lesson = learning.lesson(context, chapter, null, new LearningService.LessonInput("Lesson", "Text", 1, null));
        assertThatThrownBy(() -> learning.complete(context, classId, enrollment, lesson)).isInstanceOf(ResponseStatusException.class);
        learning.publish(context, lesson);
        learning.complete(context, classId, enrollment, lesson);
        learning.complete(context, classId, enrollment, lesson);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lms_progress WHERE tenant_id = ?", Integer.class, tenant.toString())).isEqualTo(1);
        UUID assignment = assessment.assignment(context, course, new AssessmentService.AssignmentInput("Exercise", "Answer",
                new BigDecimal("20"), new BigDecimal("12"), null));
        assessment.publish(context, assignment);
        assessment.rule(context, course, new AssessmentService.RuleInput(true, true));
        assertThatThrownBy(() -> assessment.issue(context, classId, enrollment)).isInstanceOf(ResponseStatusException.class);
        assertThat(assessment.report(context, classId, enrollment)).containsEntry("eligible", false);
        UUID submission = assessment.submit(context, classId, enrollment, assignment, "Answer");
        assessment.grade(context, submission, new AssessmentService.GradeInput(new BigDecimal("15"), "Good"));
        assertThat(assessment.report(context, classId, enrollment)).containsEntry("eligible", true);
        UUID certificate = assessment.issue(context, classId, enrollment);
        assertThat(assessment.issue(context, classId, enrollment)).isEqualTo(certificate);
        assessment.revoke(context, certificate, "Correction");
        UUID profile = crm.profile(context, null, new CrmService.ProfileInput("STUDENT", student, "Student", "CUSTOMER"));
        crm.consent(context, profile, new CrmService.ConsentInput("SMS", "course updates", true, "Recorded in person"));
        crm.consent(context, profile, new CrmService.ConsentInput("SMS", "course updates", false, "Withdrawn"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM crm_consent WHERE tenant_id = ? AND profile_id = ?",
                Integer.class, tenant.toString(), profile.toString())).isEqualTo(2);
        crm.profile(context, profile, new CrmService.ProfileInput("STUDENT", student, "Student", "LEAD"));
        crm.profile(context, profile, new CrmService.ProfileInput("STUDENT", student, "Student", "CUSTOMER"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM crm_lifecycle_history WHERE tenant_id = ? AND profile_id = ?",
                Integer.class, tenant.toString(), profile.toString())).isEqualTo(3);
        UUID ticket = crm.ticket(context, profile, new CrmService.TicketInput("Question", "Course question"));
        crm.closeTicket(context, ticket);
    }
}
