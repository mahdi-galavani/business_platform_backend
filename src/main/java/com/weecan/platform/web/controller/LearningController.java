package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.lms.LearningService;


import com.weecan.platform.model.identity.TenantContext;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** مسیرهای مدیریت فصل، درس و پیشرفت آموزشی را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/lms")
public class LearningController {
    private final LearningService learning;
    public LearningController(LearningService learning) { this.learning = learning; }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.read')")
    @GetMapping("/{resource}/{parent}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource, @PathVariable UUID parent) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(learning.list(context, resource, parent));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/courses/{course}/chapters")
    public Map<String, UUID> chapter(@AuthenticationPrincipal TenantContext context, @PathVariable UUID course,
            @RequestBody LearningService.ChapterInput input) {
        return Map.of("id", learning.chapter(context, course, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PutMapping("/courses/{course}/chapters/{chapter}")
    public ResponseEntity<Void> updateChapter(@AuthenticationPrincipal TenantContext context, @PathVariable UUID course,
            @PathVariable UUID chapter, @RequestBody LearningService.ChapterInput input) {
        learning.updateChapter(context, course, chapter, input);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/chapters/{chapter}/lessons")
    public Map<String, UUID> lesson(@AuthenticationPrincipal TenantContext context, @PathVariable UUID chapter,
            @RequestBody LearningService.LessonInput input) {
        return Map.of("id", learning.lesson(context, chapter, null, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PutMapping("/chapters/{chapter}/lessons/{lesson}")
    public Map<String, UUID> update(@AuthenticationPrincipal TenantContext context, @PathVariable UUID chapter,
            @PathVariable UUID lesson, @RequestBody LearningService.LessonInput input) {
        return Map.of("id", learning.lesson(context, chapter, lesson, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/lessons/{lesson}/publish")
    public ResponseEntity<Void> publish(@AuthenticationPrincipal TenantContext context, @PathVariable UUID lesson) {
        learning.publish(context, lesson);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/lessons/{lesson}/media")
    public Map<String, UUID> media(@AuthenticationPrincipal TenantContext context, @PathVariable UUID lesson,
            @RequestBody LearningService.MediaInput input) {
        return Map.of("id", learning.media(context, lesson, input));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @DeleteMapping("/lessons/{lesson}/media/{media}")
    public ResponseEntity<Void> removeMedia(@AuthenticationPrincipal TenantContext context, @PathVariable UUID lesson,
            @PathVariable UUID media) {
        learning.removeMedia(context, lesson, media);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.read')")
    @GetMapping("/workspace/classes/{classId}")
    public ResponseEntity<Map<String, Object>> classroom(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(learning.classroom(context, classId));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.read')")
    @GetMapping("/workspace/classes/{classId}/enrollments/{enrollment}")
    public ResponseEntity<Map<String, Object>> learner(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID classId, @PathVariable UUID enrollment) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(learning.learner(context, classId, enrollment));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'lms.manage')")
    @PostMapping("/classes/{classId}/enrollments/{enrollment}/lessons/{lesson}/complete")
    public ResponseEntity<Void> complete(@AuthenticationPrincipal TenantContext context, @PathVariable UUID classId,
            @PathVariable UUID enrollment, @PathVariable UUID lesson) {
        learning.complete(context, classId, enrollment, lesson);
        return ResponseEntity.noContent().build();
    }
}
