package com.weecan.platform.service.identity;

import com.weecan.platform.model.identity.TenantContext;


import static org.assertj.core.api.Assertions.assertThat;

import com.weecan.platform.service.academy.AcademyService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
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
class AcademyEnrollmentIntegrationTest {
    @Autowired AcademyService academy;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
    }

    @Test
    void onlyOneStudentGetsTheLastSeat() throws Exception {
        UUID tenant = UUID.randomUUID(), actor = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant(id, name, status) VALUES (?, 'Academy test', 'ACTIVE')", tenant.toString());
        jdbc.update("INSERT INTO app_user(id, username, password_hash) VALUES (?, ?, 'synthetic')",
                actor.toString(), "academy-" + actor);
        jdbc.update("INSERT INTO tenant_membership(tenant_id, user_id, active) VALUES (?, ?, TRUE)", tenant.toString(), actor.toString());
        UUID role = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant_role(tenant_id, id, role_key) VALUES (?, ?, 'academy-test')", tenant.toString(), role.toString());
        jdbc.update("INSERT INTO membership_role(tenant_id, user_id, role_id) VALUES (?, ?, ?)", tenant.toString(), actor.toString(), role.toString());
        jdbc.update("INSERT INTO role_permission(tenant_id, role_id, permission_key, scope) VALUES (?, ?, 'academy.manage', 'ALL')",
                tenant.toString(), role.toString());
        jdbc.update("INSERT INTO tenant_module(tenant_id, module_key, enabled) VALUES (?, 'academy', TRUE)", tenant.toString());
        var context = new TenantContext(tenant, actor);
        UUID teacher = academy.savePerson(context, null, new AcademyService.PersonInput("Teacher", false, true, null), UUID.randomUUID());
        UUID first = academy.savePerson(context, null, new AcademyService.PersonInput("Student 1", true, false, null), UUID.randomUUID());
        UUID second = academy.savePerson(context, null, new AcademyService.PersonInput("Student 2", true, false, null), UUID.randomUUID());
        UUID term = academy.saveTerm(context, null, new AcademyService.TermInput("Term", LocalDate.now(), LocalDate.now().plusMonths(3)), UUID.randomUUID());
        UUID course = academy.saveCourse(context, null, new AcademyService.CourseInput("Course", "Basic", "Outline",
                new BigDecimal("100.00"), "IRR", null, null), UUID.randomUUID());
        UUID classId = academy.createClass(context, new AcademyService.ClassInput(course, term, teacher, 1), UUID.randomUUID());
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> enroll(start, context, classId, first));
            var two = pool.submit(() -> enroll(start, context, classId, second));
            start.countDown();
            assertThat(one.get() + two.get()).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM academy_enrollment WHERE tenant_id = ? AND class_id = ? AND status = 'ENROLLED'
                """, Integer.class, tenant.toString(), classId.toString())).isEqualTo(1);
    }

    private int enroll(CountDownLatch start, TenantContext context, UUID classId, UUID student) throws InterruptedException {
        start.await();
        try {
            academy.enroll(context, classId, student, BigDecimal.ZERO, UUID.randomUUID());
            return 1;
        } catch (ResponseStatusException full) {
            assertThat(full.getStatusCode().value()).isEqualTo(409);
            return 0;
        }
    }
}
