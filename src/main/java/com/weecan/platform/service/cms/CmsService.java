package com.weecan.platform.service.cms;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.model.identity.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** صفحات سایت tenant را با مجوز و ممیزی مدیریت می‌کند و فقط صفحه‌های منتشرشده را عمومی می‌سازد. */
@Service
public class CmsService {
    @PersistenceContext private EntityManager entityManager;
    private final AuditWriter audit;
    private final CmsPublicPageCache cache;
    private final TransactionTemplate transaction;

    public CmsService(AuditWriter audit, CmsPublicPageCache cache,
            PlatformTransactionManager manager) {
        this.audit = audit;
        this.cache = cache;
        this.transaction = new TransactionTemplate(manager);
    }

    public List<ManagedPage> list(TenantContext context) {
        List<?> rows = entityManager.createNativeQuery("""
                SELECT id, slug, title, summary, content_markdown, seo_title, seo_description,
                       status, published_at, created_at, updated_at
                FROM cms_page WHERE tenant_id = ? ORDER BY updated_at DESC, slug
                """).setParameter(1, context.tenantId().toString()).setMaxResults(500).getResultList();
        return rows.stream().map(CmsService::managedPage).toList();
    }

    public ManagedPage create(TenantContext context, PageInput input, UUID correlationId) {
        validate(input);
        UUID id = UuidCreator.getTimeOrderedEpoch();
        transaction.executeWithoutResult(status -> {
            String sql = """
                    INSERT INTO cms_page (id, tenant_id, slug, title, summary, content_markdown,
                        seo_title, seo_description, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """;
            entityManager.createNativeQuery(sql).setParameter(1, id.toString())
                    .setParameter(2, context.tenantId().toString()).setParameter(3, input.slug())
                    .setParameter(4, input.title().strip()).setParameter(5, trim(input.summary()))
                    .setParameter(6, input.contentMarkdown()).setParameter(7, trim(input.seoTitle()))
                    .setParameter(8, trim(input.seoDescription())).setParameter(9, context.actorId().toString())
                    .setParameter(10, context.actorId().toString()).executeUpdate();
            record(context, AuditEvent.Action.CMS_PAGE_CREATED, id, correlationId);
        });
        return findManaged(context.tenantId(), id);
    }

    public ManagedPage update(TenantContext context, UUID pageId, PageInput input, UUID correlationId) {
        validate(input);
        transaction.executeWithoutResult(status -> {
            int rows = entityManager.createNativeQuery("""
                    UPDATE cms_page SET slug = ?, title = ?, summary = ?, content_markdown = ?,
                        seo_title = ?, seo_description = ?, updated_by = ?
                    WHERE tenant_id = ? AND id = ?
                    """).setParameter(1, input.slug()).setParameter(2, input.title().strip())
                    .setParameter(3, trim(input.summary())).setParameter(4, input.contentMarkdown())
                    .setParameter(5, trim(input.seoTitle())).setParameter(6, trim(input.seoDescription()))
                    .setParameter(7, context.actorId().toString()).setParameter(8, context.tenantId().toString())
                    .setParameter(9, pageId.toString()).executeUpdate();
            if (rows != 1) throw notFound();
            record(context, AuditEvent.Action.CMS_PAGE_UPDATED, pageId, correlationId);
        });
        cache.evictTenant(context.tenantId().toString());
        return findManaged(context.tenantId(), pageId);
    }

    public ManagedPage publish(TenantContext context, UUID pageId, boolean published, UUID correlationId) {
        transaction.executeWithoutResult(status -> {
            int rows = entityManager.createNativeQuery("""
                    UPDATE cms_page SET status = ?, published_at = CASE WHEN ? = 'PUBLISHED'
                        THEN CURRENT_TIMESTAMP(6) ELSE NULL END, updated_by = ?
                    WHERE tenant_id = ? AND id = ?
                    """).setParameter(1, published ? "PUBLISHED" : "DRAFT")
                    .setParameter(2, published ? "PUBLISHED" : "DRAFT").setParameter(3, context.actorId().toString())
                    .setParameter(4, context.tenantId().toString()).setParameter(5, pageId.toString()).executeUpdate();
            if (rows != 1) throw notFound();
            record(context, published ? AuditEvent.Action.CMS_PAGE_PUBLISHED
                    : AuditEvent.Action.CMS_PAGE_UNPUBLISHED, pageId, correlationId);
        });
        cache.evictTenant(context.tenantId().toString());
        return findManaged(context.tenantId(), pageId);
    }

    public void deleteDraft(TenantContext context, UUID pageId, UUID correlationId) {
        transaction.executeWithoutResult(status -> {
            int rows = entityManager.createNativeQuery("DELETE FROM cms_page WHERE tenant_id = ? AND id = ? AND status = 'DRAFT'")
                    .setParameter(1, context.tenantId().toString()).setParameter(2, pageId.toString()).executeUpdate();
            if (rows != 1) throw notFound();
            record(context, AuditEvent.Action.CMS_PAGE_DELETED, pageId, correlationId);
        });
        cache.evictTenant(context.tenantId().toString());
    }

    public List<PublicPageSummary> publicPages(String tenantSlug) {
        String tenantId = publicTenantId(tenantSlug);
        List<?> rows = entityManager.createNativeQuery("""
                SELECT slug, title, summary, seo_title, seo_description, updated_at
                FROM cms_page WHERE tenant_id = ? AND status = 'PUBLISHED' ORDER BY title, slug
                """).setParameter(1, tenantId).setMaxResults(500).getResultList();
        return rows.stream().map(CmsService::publicSummary).toList();
    }

    public PublicSite publicSite(String tenantSlug) {
        if (!validSlug(tenantSlug)) throw notFound();
        // Public branding is not gated on the optional CMS module: a tenant may run only shop or academy.
        List<?> rows = entityManager.createNativeQuery("""
                SELECT branding.tenant_id, branding.display_name, branding.default_locale, branding.primary_color,
                       branding.accent_color, CAST(branding.theme_config_json AS CHAR)
                FROM tenant_branding_profile branding
                JOIN tenant ON tenant.id = branding.tenant_id AND tenant.status = 'ACTIVE'
                WHERE branding.public_slug = ?
                """).setParameter(1, tenantSlug).getResultList();
        if (rows.isEmpty()) throw notFound();
        Object[] row = (Object[]) rows.getFirst();
        String tenantId = (String) row[0];
        Map<String, Boolean> modules = new java.util.LinkedHashMap<>();
        List<?> moduleRows = entityManager.createNativeQuery("""
                SELECT registry.module_key,
                       CASE WHEN enabled.enabled = TRUE THEN 'Y' ELSE 'N' END
                FROM platform_module registry
                LEFT JOIN tenant_module enabled ON enabled.tenant_id = ?
                  AND enabled.module_key = registry.module_key
                WHERE registry.status = 'ACTIVE'
                ORDER BY registry.module_key
                """).setParameter(1, tenantId).getResultList();
        for (Object value : moduleRows) {
            Object[] module = (Object[]) value;
            modules.put((String) module[0], "Y".equals(String.valueOf(module[1])));
        }
        return new PublicSite(tenantSlug, (String) row[1], (String) row[2], (String) row[3], (String) row[4],
                (String) row[5], modules);
    }

    public PublicPage publicPage(String tenantSlug, String pageSlug) {
        if (!validSlug(tenantSlug) || !validSlug(pageSlug)) throw notFound();
        String tenantId = publicTenantId(tenantSlug);
        return cache.get(tenantId, pageSlug).orElseGet(() -> {
            List<?> rows = entityManager.createNativeQuery("""
                    SELECT slug, title, summary, content_markdown, seo_title, seo_description, updated_at
                    FROM cms_page WHERE tenant_id = ? AND slug = ? AND status = 'PUBLISHED'
                    """).setParameter(1, tenantId).setParameter(2, pageSlug).getResultList();
            if (rows.isEmpty()) throw notFound();
            Object[] row = (Object[]) rows.getFirst();
            PublicPage page = new PublicPage((String) row[0], (String) row[1], (String) row[2],
                    (String) row[3], (String) row[4], (String) row[5], instant(row[6]));
            cache.put(tenantId, pageSlug, page);
            return page;
        });
    }

    public List<SitemapTenant> sitemapTenants() {
        return entityManager.createNativeQuery("""
                SELECT DISTINCT branding.public_slug FROM tenant_branding_profile branding
                JOIN tenant ON tenant.id = branding.tenant_id AND tenant.status = 'ACTIVE'
                JOIN tenant_module module ON module.tenant_id = tenant.id
                  AND module.module_key = 'cms' AND module.enabled = TRUE
                WHERE branding.public_slug IS NOT NULL ORDER BY branding.public_slug
                """).getResultList().stream().map(value -> new SitemapTenant((String) value)).toList();
    }

    public List<SitemapPage> sitemapPages(String tenantSlug) {
        String tenantId = publicTenantId(tenantSlug);
        List<?> rows = entityManager.createNativeQuery("""
                SELECT slug, updated_at FROM cms_page
                WHERE tenant_id = ? AND status = 'PUBLISHED' ORDER BY slug
                """).setParameter(1, tenantId).setMaxResults(50_000).getResultList();
        return rows.stream().map(value -> {
                    Object[] row = (Object[]) value;
                    return new SitemapPage((String) row[0], instant(row[1]));
                }).toList();
    }

    private String publicTenantId(String tenantSlug) {
        if (!validSlug(tenantSlug)) throw notFound();
        List<?> rows = entityManager.createNativeQuery("""
                SELECT tenant.id FROM tenant_branding_profile branding
                JOIN tenant ON tenant.id = branding.tenant_id AND tenant.status = 'ACTIVE'
                JOIN tenant_module module ON module.tenant_id = tenant.id
                  AND module.module_key = 'cms' AND module.enabled = TRUE
                WHERE branding.public_slug = ?
                """).setParameter(1, tenantSlug).getResultList();
        if (rows.isEmpty()) throw notFound();
        return (String) rows.getFirst();
    }

    private ManagedPage findManaged(UUID tenantId, UUID pageId) {
        List<?> rows = entityManager.createNativeQuery("""
                SELECT id, slug, title, summary, content_markdown, seo_title, seo_description,
                       status, published_at, created_at, updated_at
                FROM cms_page WHERE tenant_id = ? AND id = ?
                """).setParameter(1, tenantId.toString()).setParameter(2, pageId.toString()).getResultList();
        if (rows.isEmpty()) throw notFound();
        return managedPage(rows.getFirst());
    }

    private void record(TenantContext context, AuditEvent.Action action, UUID pageId, UUID correlationId) {
        audit.append(new AuditEvent(context.tenantId(), context.actorId(), action, AuditEvent.Outcome.SUCCESS,
                AuditEvent.ResourceType.PAGE, pageId, correlationId));
    }

    private static void validate(PageInput input) {
        if (input == null || !validSlug(input.slug()) || input.title() == null || input.title().isBlank()
                || input.title().strip().length() > 200 || input.contentMarkdown() == null
                || input.contentMarkdown().isBlank() || input.contentMarkdown().length() > 500_000
                || input.contentMarkdown().matches("(?s).*<\\s*/?\\s*[A-Za-z][^>]*>.*")
                || input.contentMarkdown().matches("(?is).*javascript\\s*:.*")
                || length(input.summary()) > 500 || length(input.seoTitle()) > 70
                || length(input.seoDescription()) > 320) throw new IllegalArgumentException("Invalid CMS page");
    }

    private static boolean validSlug(String slug) {
        return slug != null && slug.matches("[a-z0-9](?:[a-z0-9-]{0,118}[a-z0-9])?");
    }
    private static int length(String value) { return value == null ? 0 : value.strip().length(); }
    private static String trim(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Page not found");
    }

    private static ManagedPage managedPage(Object value) {
        Object[] row = (Object[]) value;
        return new ManagedPage(UUID.fromString((String) row[0]), (String) row[1], (String) row[2],
                (String) row[3], (String) row[4], (String) row[5], (String) row[6], (String) row[7],
                instant(row[8]), instant(row[9]), instant(row[10]));
    }
    private static PublicPageSummary publicSummary(Object value) {
        Object[] row = (Object[]) value;
        return new PublicPageSummary((String) row[0], (String) row[1], (String) row[2],
                (String) row[3], (String) row[4], instant(row[5]));
    }
    private static Instant instant(Object value) {
        if (value == null) return null;
        if (value instanceof Instant instant) return instant;
        if (value instanceof LocalDateTime local) return local.toInstant(ZoneOffset.UTC);
        if (value instanceof OffsetDateTime offset) return offset.toInstant();
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof java.util.Date date) return date.toInstant();
        throw new IllegalStateException("Unexpected database timestamp type: " + value.getClass().getName());
    }

    public record PageInput(String slug, String title, String summary, String contentMarkdown,
            String seoTitle, String seoDescription) { }
    public record ManagedPage(UUID id, String slug, String title, String summary, String contentMarkdown,
            String seoTitle, String seoDescription, String status, Instant publishedAt,
            Instant createdAt, Instant updatedAt) { }
    public record PublicPageSummary(String slug, String title, String summary, String seoTitle,
            String seoDescription, Instant updatedAt) { }
    public record PublicSite(String publicSlug, String displayName, String locale, String primaryColor,
            String accentColor, String themeJson, Map<String, Boolean> modules) { }
    public record PublicPage(String slug, String title, String summary, String contentMarkdown,
            String seoTitle, String seoDescription, Instant updatedAt) { }
    public record SitemapTenant(String publicSlug) { }
    public record SitemapPage(String slug, Instant updatedAt) { }
}
