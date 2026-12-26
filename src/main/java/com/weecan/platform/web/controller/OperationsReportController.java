package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.reporting.OperationsReportService;


import com.weecan.platform.model.identity.TenantContext;

import java.time.LocalDate;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * گزارش‌های مدیریتی بازه زمانی را ارائه می‌کند.
 */
@RestController
@RequestMapping("/api/v1/tenant/reports")
public class OperationsReportController {
    private final OperationsReportService reports;

    public OperationsReportController(OperationsReportService reports) {
        this.reports = reports;
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'reporting.read')")
    @GetMapping("/operations")
    public ResponseEntity<Map<String, Object>> operations(@AuthenticationPrincipal TenantContext context,
                                                          @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.operations(context, from, to));
    }
}
