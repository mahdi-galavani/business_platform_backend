package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.academy.AcademyService;
import com.weecan.platform.service.academy.JalaliCalendar;


import com.weecan.platform.model.identity.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** مسیرهای مدیریت دوره‌ها، کلاس‌ها و ثبت‌نام هر tenant را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/academy")
public class AcademyController {
    private final AcademyService academy;
    public AcademyController(AcademyService academy) { this.academy = academy; }

    @PreAuthorize("hasRole('academy.read')")
    @GetMapping("/calendar/jalali")
    public JalaliCalendar.JalaliDate jalali(@RequestParam LocalDate date) {
        return JalaliCalendar.toJalali(date);
    }
    @PreAuthorize("hasRole('academy.read')")
    @GetMapping("/calendar/gregorian")
    public LocalDate gregorian(@RequestParam int year, @RequestParam int month, @RequestParam int day) {
        return JalaliCalendar.toGregorian(year, month, day);
    }

    @PreAuthorize("hasRole('academy.read')")
    @GetMapping("/{resource}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(academy.list(context, resource, null));
    }

    @PreAuthorize("hasRole('academy.read')")
    @GetMapping("/{resource}/{parent}")
    public ResponseEntity<List<Map<String, Object>>> children(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource, @PathVariable UUID parent) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(academy.list(context, resource, parent));
    }

    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/publication")
    public void publish(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
                        @RequestBody AcademyService.Publication input) {
        academy.publish(context, classId, input);
    }

    @PreAuthorize("hasRole('academy.manage')")
    @GetMapping("/applications")
    public List<Map<String,Object>> applications(@AuthenticationPrincipal TenantContext context) {
        return academy.applications(context, false);
    }

    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/applications/{id}/decision")
    public void decide(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
                       @RequestBody Map<String,String> input) {
        academy.decide(context, id, input.get("decision"), input.get("reference"));
    }

    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/people")
    public ResponseEntity<Map<String, UUID>> createPerson(@AuthenticationPrincipal TenantContext context,
            @RequestBody AcademyService.PersonInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.savePerson(context, null, input, correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PutMapping("/people/{id}")
    public ResponseEntity<Map<String, UUID>> updatePerson(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody AcademyService.PersonInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.savePerson(context, id, input, correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/terms")
    public ResponseEntity<Map<String, UUID>> createTerm(@AuthenticationPrincipal TenantContext context,
            @RequestBody AcademyService.TermInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.saveTerm(context, null, input, correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PutMapping("/terms/{id}")
    public ResponseEntity<Map<String, UUID>> updateTerm(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody AcademyService.TermInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.saveTerm(context, id, input, correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/courses")
    public ResponseEntity<Map<String, UUID>> createCourse(@AuthenticationPrincipal TenantContext context,
            @RequestBody AcademyService.CourseInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.saveCourse(context, null, input, correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PutMapping("/courses/{id}")
    public ResponseEntity<Map<String, UUID>> updateCourse(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
            @RequestBody AcademyService.CourseInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.saveCourse(context, id, input, correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes")
    public ResponseEntity<Map<String, UUID>> createClass(@AuthenticationPrincipal TenantContext context,
            @RequestBody AcademyService.ClassInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.createClass(context, input, correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/sessions")
    public ResponseEntity<Map<String, UUID>> schedule(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @RequestBody AcademyService.SessionInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.schedule(context, classId, input, correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/sessions/{sessionId}/reschedule")
    public ResponseEntity<Void> reschedule(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID sessionId, @RequestBody SessionChange input,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.changeSession(context, classId, sessionId, input.session(), input.reason(), false, correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/sessions/{sessionId}/cancel")
    public ResponseEntity<Void> cancelSession(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID sessionId, @RequestBody Reason input,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.changeSession(context, classId, sessionId, null, input.reason(), true, correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/enrollments")
    public ResponseEntity<Map<String, UUID>> enroll(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @RequestBody EnrollmentInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.enroll(context, classId, input.studentId(), input.discount(), correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/waitlist")
    public ResponseEntity<Map<String, UUID>> waitlist(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @RequestBody StudentInput input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.joinWaitlist(context, classId, input.studentId(), correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/waitlist/{entryId}/promote")
    public ResponseEntity<Map<String, UUID>> promote(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID entryId, @RequestBody Discount input,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.promote(context, classId, entryId, input.discount(), correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/waitlist/{entryId}/cancel")
    public ResponseEntity<Void> cancelWaitlist(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID entryId, @RequestBody Reason input,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.cancelWaitlist(context, classId, entryId, input.reason(), correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/enrollments/{enrollmentId}/cancel")
    public ResponseEntity<Void> cancelEnrollment(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID enrollmentId, @RequestBody Reason input,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.finishEnrollment(context, classId, enrollmentId, false, input.reason(), correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/enrollments/{enrollmentId}/kit/reserve")
    public ResponseEntity<Void> reserveKit(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID enrollmentId, @RequestBody KitLocation input,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.kit(context, classId, enrollmentId, input.warehouseId(), input.locationId(), false, correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/enrollments/{enrollmentId}/kit/consume")
    public ResponseEntity<Void> consumeKit(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID enrollmentId, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.kit(context, classId, enrollmentId, null, null, true, correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/enrollments/{enrollmentId}/complete")
    public ResponseEntity<Void> completeEnrollment(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID enrollmentId, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.finishEnrollment(context, classId, enrollmentId, true, null, correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/enrollments/{enrollmentId}/transfer")
    public ResponseEntity<Map<String, UUID>> transfer(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID enrollmentId, @RequestBody Transfer input,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        return result(academy.transfer(context, classId, enrollmentId, input.targetClassId(), input.discount(), input.reason(), correlation(correlation)));
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/cancel")
    public ResponseEntity<Void> cancelClass(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @RequestBody Reason input, @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.cancelClass(context, classId, input.reason(), correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping("/classes/{classId}/complete")
    public ResponseEntity<Void> completeClass(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.completeClass(context, classId, correlation(correlation));
        return done();
    }
    @PreAuthorize("hasRole('academy.manage')")
    @PutMapping("/classes/{classId}/sessions/{sessionId}/attendance/{enrollmentId}")
    public ResponseEntity<Void> attendance(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID sessionId, @PathVariable UUID enrollmentId, @RequestBody Attendance input,
            @RequestHeader(name="X-Correlation-ID", required=false) String correlation) {
        academy.attendance(context, classId, sessionId, enrollmentId, input.status(), correlation(correlation));
        return done();
    }

    private static ResponseEntity<Map<String, UUID>> result(UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("id", id));
    }
    private static ResponseEntity<Void> done() { return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build(); }
    private static UUID correlation(String value) {
        try { return value == null ? UUID.randomUUID() : UUID.fromString(value); }
        catch (IllegalArgumentException invalid) { return UUID.randomUUID(); }
    }
    public record Reason(String reason) { }
    public record SessionChange(AcademyService.SessionInput session, String reason) { }
    public record EnrollmentInput(UUID studentId, BigDecimal discount) { }
    public record StudentInput(UUID studentId) { }
    public record Discount(BigDecimal discount) { }
    public record Transfer(UUID targetClassId, BigDecimal discount, String reason) { }
    public record Attendance(String status) { }
    public record KitLocation(UUID warehouseId, UUID locationId) { }
}
