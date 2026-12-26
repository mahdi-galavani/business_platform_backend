package com.weecan.platform.web.controller;

import com.weecan.platform.service.notifications.NotificationService;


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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** مسیرهای تنظیم کانال، قالب و مدیریت صف اعلان را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/notifications")
public class NotificationController {
    private final NotificationService notifications;
    public NotificationController(NotificationService notifications) { this.notifications = notifications; }

    @GetMapping("/{resource}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notifications.list(context, resource, null));
    }
    @GetMapping("/{resource}/{parent}")
    public ResponseEntity<List<Map<String, Object>>> children(@AuthenticationPrincipal TenantContext context,
            @PathVariable String resource, @PathVariable UUID parent) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notifications.list(context, resource, parent));
    }
    @PutMapping("/providers")
    public ResponseEntity<Void> configure(@AuthenticationPrincipal TenantContext context,
            @RequestBody NotificationService.ConfigInput input) {
        notifications.configure(context, input);
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/templates")
    public Map<String, Long> template(@AuthenticationPrincipal TenantContext context,
            @RequestBody NotificationService.TemplateInput input) {
        return Map.of("revision", notifications.template(context, input));
    }
    @PostMapping("/messages")
    public Map<String, UUID> enqueue(@AuthenticationPrincipal TenantContext context,
            @RequestBody NotificationService.MessageInput input) {
        return Map.of("id", notifications.enqueue(context, input));
    }
    @PostMapping("/messages/{id}/cancel")
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        notifications.cancel(context, id);
        return ResponseEntity.noContent().build();
    }
}
