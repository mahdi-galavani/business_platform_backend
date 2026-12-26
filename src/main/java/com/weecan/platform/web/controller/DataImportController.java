package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.dao.importing.ImportTableReader;
import com.weecan.platform.service.importing.DataImportService;


import com.weecan.platform.model.identity.TenantContext;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** پیش‌نمایش فایل و ثبت دسته ورود داده را ارائه می‌کند. */
@RestController
@RequestMapping("/api/v1/tenant/data-import")
public class DataImportController {
    private final DataImportService imports;
    public DataImportController(DataImportService imports) { this.imports = imports; }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'data-import.manage')")
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DataImportService.BatchSummary preview(@AuthenticationPrincipal TenantContext context,
            @RequestParam String type, @RequestParam("file") MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || !name.contains(".") || file.getSize() > ImportTableReader.MAX_BYTES)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid file");
        String format = name.substring(name.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT);
        try { return imports.preview(context, type, format, file.getBytes()); }
        catch (IOException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unable to read file"); }
    }
    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'data-import.manage')")
    @PostMapping("/{id}/commit")
    public DataImportService.BatchSummary commit(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        return imports.commit(context, id);
    }
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> batches(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(imports.batches(context));
    }
    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'data-import.read')")
    @GetMapping("/{id}/rows")
    public ResponseEntity<List<Map<String, Object>>> rows(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(imports.details(context, id));
    }
    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'data-import.read')")
    @GetMapping(value = "/templates/{type}", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> template(@AuthenticationPrincipal TenantContext context, @PathVariable String type) {
        byte[] bytes = ("\uFEFF" + imports.template(context, type)).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("Content-Disposition", "attachment; filename=import-template.csv").body(bytes);
    }
}
