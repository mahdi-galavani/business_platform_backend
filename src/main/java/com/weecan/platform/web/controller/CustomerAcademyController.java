package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.academy.AcademyService;
import com.weecan.platform.service.lms.LearningService;
import com.weecan.platform.service.lms.AssessmentService;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer self-service academy endpoints, restricted to the signed-in member's own enrollment.
 */
@RestController
@RequestMapping("/api/v1/tenant/portal/academy")
@PreAuthorize("isAuthenticated()")
public class CustomerAcademyController {
    private final AcademyService academy;
    private final LearningService learning;
    private final AssessmentService assessment;

    public CustomerAcademyController(AcademyService academy, LearningService learning, AssessmentService assessment) {
        this.academy = academy;
        this.learning = learning;
        this.assessment = assessment;
    }

    @PostMapping("/classes/{classId}/enrollments")
    public ResponseEntity<Map<String, UUID>> enroll(@AuthenticationPrincipal TenantContext context,
                                                    @PathVariable UUID classId, @RequestHeader(name = "X-Correlation-ID", required = false) String correlation) {
        UUID id;
        try {
            id = correlation == null ? UUID.randomUUID() : UUID.fromString(correlation);
        } catch (IllegalArgumentException invalid) {
            id = UUID.randomUUID();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("id", academy.customerEnroll(context, classId, id)));
    }

    @PostMapping("/classes/{classId}/applications")
    public Map<String,UUID> apply(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
                                 @RequestBody(required=false) AcademyService.PaymentChoice choice) {
        return Map.of("id", academy.apply(context, classId, choice));
    }

    @GetMapping("/applications")
    public List<Map<String,Object>> applications(@AuthenticationPrincipal TenantContext context) {
        return academy.applications(context, true);
    }

    @GetMapping("/enrollments")
    public ResponseEntity<List<Map<String, Object>>> enrollments(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(academy.customerEnrollments(context));
    }

    @GetMapping("/classes/{classId}/enrollments/{enrollmentId}/learning")
    public ResponseEntity<Map<String, Object>> learning(@AuthenticationPrincipal TenantContext context,
                                                        @PathVariable UUID classId, @PathVariable UUID enrollmentId) {
        requireOwner(context, classId, enrollmentId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(learning.learner(context, classId, enrollmentId));
    }

    @PostMapping("/classes/{classId}/enrollments/{enrollmentId}/lessons/{lessonId}/complete")
    public ResponseEntity<Void> complete(@AuthenticationPrincipal TenantContext context,
                                         @PathVariable UUID classId, @PathVariable UUID enrollmentId, @PathVariable UUID lessonId) {
        requireOwner(context, classId, enrollmentId);
        learning.complete(context, classId, enrollmentId, lessonId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/classes/{classId}/enrollments/{enrollmentId}/report")
    public ResponseEntity<Map<String, Object>> report(@AuthenticationPrincipal TenantContext context,
                                                      @PathVariable UUID classId, @PathVariable UUID enrollmentId) {
        requireOwner(context, classId, enrollmentId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(assessment.report(context, classId, enrollmentId));
    }

    @PostMapping("/classes/{classId}/enrollments/{enrollmentId}/assignments/{assignmentId}/submissions")
    public ResponseEntity<Map<String, UUID>> submit(@AuthenticationPrincipal TenantContext context,
                                                    @PathVariable UUID classId, @PathVariable UUID enrollmentId, @PathVariable UUID assignmentId,
            @RequestBody Map<String,String> input) {
        requireOwner(context, classId, enrollmentId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("id", assessment.submit(context, classId, enrollmentId, assignmentId,
                        input.get("body"))));
    }

    private void requireOwner(TenantContext context, UUID classId, UUID enrollmentId) {
        if (!academy.ownsCustomerEnrollment(context, classId, enrollmentId))
            throw new org.springframework.security.access.AccessDeniedException("Operation denied");
    }
}
