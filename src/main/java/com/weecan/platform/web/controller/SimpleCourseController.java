package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.academy.SimpleCourses;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/tenant")
public class SimpleCourseController {
    private final SimpleCourses courses;

    public SimpleCourseController(SimpleCourses courses) { this.courses = courses; }

    @PreAuthorize("hasRole('academy.manage')")
    @PostMapping({"/academy/offerings","/academy/offerings/{id}"})
    public void save(@AuthenticationPrincipal TenantContext context, @PathVariable(required=false) UUID id,
                     @RequestPart("course") SimpleCourses.Input course,
                     @RequestPart(value="video",required=false) MultipartFile file) throws IOException {
        courses.save(context,id,course,file==null ? null : file.getBytes());
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/portal/academy/enrollments/{id}/video")
    public ResponseEntity<?> play(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        var video = courses.video(context,id);
        var response = ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if (video.youtube()!=null) return response.contentType(MediaType.TEXT_PLAIN).body(video.youtube());
        return response.contentType(MediaType.parseMediaType("video/mp4")).body(video.payload());
    }
}
