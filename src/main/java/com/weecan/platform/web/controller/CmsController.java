package com.weecan.platform.web.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.weecan.platform.service.cms.CmsService;


import com.weecan.platform.model.identity.TenantContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** API مدیریت محتوای tenant و انتشار فقط محتوای عمومی منتشرشده، sitemap و robots. */
@RestController
public class CmsController {
    private static final CacheControl PUBLIC_CACHE = CacheControl.maxAge(60, java.util.concurrent.TimeUnit.SECONDS)
            .cachePublic().mustRevalidate();
    private final CmsService cms;
    private final String publicBaseUrl;

    public CmsController(CmsService cms,
            @Value("${platform.public.base-url:http://localhost:8080}") String publicBaseUrl) {
        this.cms = cms;
        this.publicBaseUrl = normalizeBase(publicBaseUrl);
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'cms.page.read')")
    @GetMapping("/api/v1/tenant/cms/pages")
    public ResponseEntity<List<CmsService.ManagedPage>> list(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cms.list(context));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'cms.page.manage')")
    @PostMapping("/api/v1/tenant/cms/pages")
    public ResponseEntity<CmsService.ManagedPage> create(@AuthenticationPrincipal TenantContext context,
            @RequestBody CmsService.PageInput input,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cms.create(context, input, correlation(correlationId)));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'cms.page.manage')")
    @PutMapping("/api/v1/tenant/cms/pages/{pageId}")
    public ResponseEntity<CmsService.ManagedPage> update(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID pageId, @RequestBody CmsService.PageInput input,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cms.update(context, pageId, input, correlation(correlationId)));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'cms.page.manage')")
    @PostMapping("/api/v1/tenant/cms/pages/{pageId}/publish")
    public ResponseEntity<CmsService.ManagedPage> publish(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID pageId,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cms.publish(context, pageId, true, correlation(correlationId)));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'cms.page.manage')")
    @PostMapping("/api/v1/tenant/cms/pages/{pageId}/unpublish")
    public ResponseEntity<CmsService.ManagedPage> unpublish(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID pageId,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cms.publish(context, pageId, false, correlation(correlationId)));
    }

    @PreAuthorize("@tenantPermissionGuard.has(authentication, 'cms.page.manage')")
    @DeleteMapping("/api/v1/tenant/cms/pages/{pageId}")
    public ResponseEntity<Void> deleteDraft(@AuthenticationPrincipal TenantContext context,
            @PathVariable UUID pageId,
            @RequestHeader(name = "X-Correlation-ID", required = false) String correlationId) {
        cms.deleteDraft(context, pageId, correlation(correlationId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/api/v1/public/{tenantSlug}/pages")
    public ResponseEntity<List<CmsService.PublicPageSummary>> publicPages(@PathVariable String tenantSlug) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(cms.publicPages(tenantSlug));
    }

    @GetMapping("/api/v1/public/{tenantSlug}")
    public ResponseEntity<CmsService.PublicSite> publicSite(@PathVariable String tenantSlug) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(cms.publicSite(tenantSlug));
    }

    @GetMapping("/api/v1/public/{tenantSlug}/pages/{pageSlug}")
    public ResponseEntity<CmsService.PublicPage> publicPage(@PathVariable String tenantSlug,
            @PathVariable String pageSlug, @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) String etag) {
        CmsService.PublicPage page = cms.publicPage(tenantSlug, pageSlug);
        String tag = etag(page);
        if (tag.equals(etag)) return ResponseEntity.status(304).cacheControl(PUBLIC_CACHE).eTag(tag).build();
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).eTag(tag).body(page);
    }

    @GetMapping(value = "/api/v1/public/{tenantSlug}/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> sitemap(@PathVariable String tenantSlug) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">");
        for (CmsService.SitemapPage page : cms.sitemapPages(tenantSlug)) {
            xml.append("<url><loc>").append(xml(publicUrl(tenantSlug, page.slug()))).append("</loc><lastmod>")
                    .append(page.updatedAt()).append("</lastmod></url>");
        }
        xml.append("</urlset>");
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(xml.toString());
    }

    @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> robots() {
        StringBuilder body = new StringBuilder("User-agent: *\nAllow: /api/v1/public/\nDisallow: /api/v1/tenant/\n");
        for (CmsService.SitemapTenant tenant : cms.sitemapTenants()) {
            body.append("Sitemap: ").append(publicBaseUrl).append("/api/v1/public/")
                    .append(tenant.publicSlug()).append("/sitemap.xml\n");
        }
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(body.toString());
    }

    private String publicUrl(String tenantSlug, String pageSlug) {
        return publicBaseUrl + "/api/v1/public/" + tenantSlug + "/pages/" + pageSlug;
    }

    private static String normalizeBase(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Public base URL is required");
        String normalized = value.strip().replaceAll("/+$", "");
        if (!(normalized.startsWith("https://") || normalized.startsWith("http://localhost"))) {
            throw new IllegalArgumentException("Public base URL must use HTTPS outside localhost");
        }
        return normalized;
    }

    private static String etag(CmsService.PublicPage page) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest((page.slug() + "\n" + page.title() + "\n"
                    + page.contentMarkdown() + "\n" + page.updatedAt()).getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(hash, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String xml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    private static UUID correlation(String value) {
        try { return value == null ? UUID.randomUUID() : UUID.fromString(value); }
        catch (IllegalArgumentException invalid) { return UUID.randomUUID(); }
    }
}
