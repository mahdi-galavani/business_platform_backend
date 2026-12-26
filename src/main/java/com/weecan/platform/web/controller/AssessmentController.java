package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.lms.AssessmentService;


import com.weecan.platform.model.identity.TenantContext;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** مسیرهای تکلیف، نمره و گواهی آموزشی را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/lms/assessment")
public class AssessmentController {
    private final AssessmentService assessment;
    public AssessmentController(AssessmentService assessment) { this.assessment = assessment; }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.read')")
    @GetMapping("/{resource}/{parent}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource, @PathVariable UUID parent) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(assessment.list(context, resource, parent));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.read')")
    @GetMapping("/classes/{classId}/enrollments/{enrollment}/report")
    public ResponseEntity<Map<String, Object>> report(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID classId, @PathVariable UUID enrollment) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(assessment.report(context, classId, enrollment));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/courses/{course}/assignments")
    public Map<String, UUID> assignment(@AuthenticationPrincipal TenantContext context, @PathVariable UUID course,
            @RequestBody AssessmentService.AssignmentInput input) {
        return Map.of("id", assessment.assignment(context, course, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/assignments/{assignment}/publish")
    public ResponseEntity<Void> publish(@AuthenticationPrincipal TenantContext context, @PathVariable UUID assignment) {
        assessment.publish(context, assignment);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/classes/{classId}/enrollments/{enrollment}/assignments/{assignment}/submissions")
    public Map<String, UUID> submit(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID enrollment, @PathVariable UUID assignment, @RequestBody Submission input) {
        return Map.of("id", assessment.submit(context, classId, enrollment, assignment, input.body()));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/submissions/{submission}/grades")
    public Map<String, UUID> grade(@AuthenticationPrincipal TenantContext context, @PathVariable UUID submission,
            @RequestBody AssessmentService.GradeInput input) {
        return Map.of("id", assessment.grade(context, submission, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/courses/{course}/rules")
    public Map<String, Long> rule(@AuthenticationPrincipal TenantContext context, @PathVariable UUID course,
            @RequestBody AssessmentService.RuleInput input) {
        return Map.of("revision", assessment.rule(context, course, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/classes/{classId}/enrollments/{enrollment}/certificates")
    public Map<String, UUID> issue(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID enrollment) {
        return Map.of("id", assessment.issue(context, classId, enrollment));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/certificates/{certificate}/revoke")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal TenantContext context, @PathVariable UUID certificate,
            @RequestBody Reason input) {
        assessment.revoke(context, certificate, input.reason());
        return ResponseEntity.noContent().build();
    }

    public record Submission(String body) { }
    public record Reason(String reason) { }
}
