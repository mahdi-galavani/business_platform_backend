package com.weecan.platform.service.storefront;

import static com.weecan.platform.service.storefront.StorefrontDtos.Article;
import static com.weecan.platform.service.storefront.StorefrontDtos.BankDetails;
import static com.weecan.platform.service.storefront.StorefrontDtos.Course;
import static com.weecan.platform.service.storefront.StorefrontDtos.PaymentMethod;
import static com.weecan.platform.service.storefront.StorefrontDtos.Product;
import static com.weecan.platform.service.storefront.StorefrontDtos.ProductReview;
import static com.weecan.platform.service.storefront.StorefrontDtos.ProductSpec;
import static com.weecan.platform.service.storefront.StorefrontDtos.ReviewInput;
import static com.weecan.platform.service.storefront.StorefrontDtos.ShippingMethod;
import static com.weecan.platform.service.storefront.StorefrontDtos.Testimonial;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.identity.TenantContextHolder;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Public, read-mostly storefront catalog (products, courses, editorial content, reviews, methods). */
@Service
public class StorefrontCatalogService {
    public static final String MODULE_COMMERCE = "commerce";
    public static final String MODULE_ACADEMY = "academy";
    public static final String MODULE_CMS = "cms";
    private static final String DEFAULT_TENANT_ID = "00000000-0000-0000-0000-000000000001";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public StorefrontCatalogService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // ------------------------------------------------------------------ tenant helpers

    public String publicTenantId(String slug) {
        if (slug == null || !slug.matches("[a-z0-9](?:[a-z0-9-]{0,78}[a-z0-9])?")) throw siteNotFound();
        List<String> rows = jdbc.query("""
                SELECT tenant.id FROM tenant_branding_profile branding
                JOIN tenant ON tenant.id = branding.tenant_id AND tenant.status = 'ACTIVE'
                WHERE branding.public_slug = ?
                """, (rs, row) -> rs.getString(1), slug);
        if (rows.isEmpty()) throw siteNotFound();
        return rows.getFirst();
    }

    /** Resolves a tenant for endpoints that do not carry a public slug (shipping/payment methods, tracking). */
    public String defaultTenantId(String slugHint) {
        if (slugHint != null && !slugHint.isBlank()) return publicTenantId(slugHint.strip());
        List<String> rows = jdbc.query("""
                SELECT branding.tenant_id FROM tenant_branding_profile branding
                JOIN tenant ON tenant.id = branding.tenant_id AND tenant.status = 'ACTIVE'
                WHERE branding.public_slug IS NOT NULL
                ORDER BY CASE WHEN branding.tenant_id = ? THEN 0 ELSE 1 END, branding.public_slug
                LIMIT 1
                """, (rs, row) -> rs.getString(1), DEFAULT_TENANT_ID);
        if (rows.isEmpty()) throw siteNotFound();
        return rows.getFirst();
    }

    public Map<String, Boolean> modules(String tenantId) {
        Map<String, Boolean> modules = new LinkedHashMap<>();
        jdbc.query("""
                SELECT registry.module_key, COALESCE(enabled.enabled, FALSE) AS enabled
                FROM platform_module registry
                LEFT JOIN tenant_module enabled ON enabled.tenant_id = ?
                  AND enabled.module_key = registry.module_key
                WHERE registry.status = 'ACTIVE'
                ORDER BY registry.module_key
                """, rs -> {
            while (rs.next()) modules.put(rs.getString("module_key"), rs.getBoolean("enabled"));
        }, tenantId);
        return modules;
    }

    public boolean moduleEnabled(String tenantId, String moduleKey) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM tenant_module
                WHERE tenant_id = ? AND module_key = ? AND enabled = TRUE
                """, Integer.class, tenantId, moduleKey);
        return count != null && count > 0;
    }

    public void requireModule(String tenantId, String moduleKey) {
        if (!moduleEnabled(tenantId, moduleKey)) {
            throw new StorefrontException(HttpStatus.NOT_FOUND, "MODULE_DISABLED",
                    "این بخش برای این کسب‌وکار فعال نیست.", Map.of("module", moduleKey));
        }
    }

    // ------------------------------------------------------------------ products

    public List<Product> products(String slug, String category, String query, Boolean inStock) {
        String tenantId = publicTenantId(slug);
        requireModule(tenantId, MODULE_COMMERCE);
        StringBuilder sql = new StringBuilder("""
                SELECT id, sku, name, category, subtitle, type, price, old_price, rating, reviews_count, tag,
                       in_stock, stock_count, image, visual_tone, variants_json, specs_json, benefits_json, description, gallery_json
                FROM storefront_product WHERE tenant_id = ? AND active = TRUE
                """);
        List<Object> args = new ArrayList<>();
        args.add(tenantId);
        if (category != null && !category.isBlank()) {
            sql.append(" AND category = ?");
            args.add(category.strip());
        }
        if (query != null && !query.isBlank()) {
            String like = "%" + query.strip().toLowerCase() + "%";
            sql.append(" AND (LOWER(name) LIKE ? OR LOWER(COALESCE(subtitle, '')) LIKE ? OR LOWER(category) LIKE ?)");
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (inStock != null) {
            sql.append(inStock ? " AND in_stock = TRUE AND stock_count > 0" : " AND (in_stock = FALSE OR stock_count = 0)");
        }
        sql.append(" ORDER BY sort_order, id LIMIT 500");
        return jdbc.query(sql.toString(), (rs, row) -> mapProduct(rs), args.toArray());
    }

    public Product product(String slug, String productId) {
        String tenantId = publicTenantId(slug);
        requireModule(tenantId, MODULE_COMMERCE);
        return requireProduct(tenantId, productId);
    }

    private Product requireProduct(String tenantId, String productId) {
        if (productId == null || productId.isBlank() || productId.length() > 64) throw productNotFound();
        List<Product> rows = jdbc.query("""
                SELECT id, sku, name, category, subtitle, type, price, old_price, rating, reviews_count, tag,
                       in_stock, stock_count, image, visual_tone, variants_json, specs_json, benefits_json, description, gallery_json
                FROM storefront_product WHERE tenant_id = ? AND id = ? AND active = TRUE
                """, (rs, row) -> mapProduct(rs), tenantId, productId);
        if (rows.isEmpty()) throw productNotFound();
        return rows.getFirst();
    }

    // ------------------------------------------------------------------ reviews

    public List<ProductReview> reviews(String slug, String productId) {
        String tenantId = publicTenantId(slug);
        requireModule(tenantId, MODULE_COMMERCE);
        requireProduct(tenantId, productId);
        return jdbc.query("""
                SELECT id, product_id, author_name, rating, comment, created_at, verified_purchase
                FROM storefront_product_review
                WHERE tenant_id = ? AND product_id = ?
                ORDER BY created_at DESC, id DESC LIMIT 200
                """, (rs, row) -> mapReview(rs), tenantId, productId);
    }

    public ProductReview addReview(String slug, String productId, ReviewInput input) {
        String tenantId = publicTenantId(slug);
        requireModule(tenantId, MODULE_COMMERCE);
        requireProduct(tenantId, productId);
        if (input == null) throw StorefrontException.badRequest("INVALID_REVIEW", "اطلاعات دیدگاه کامل نیست.");
        String author = input.authorName() == null ? "" : input.authorName().strip();
        String comment = input.comment() == null ? "" : input.comment().strip();
        Integer rating = input.rating();
        if (author.isEmpty() || author.length() > 120) {
            throw StorefrontException.badRequest("INVALID_REVIEW", "نام نویسنده باید بین ۱ تا ۱۲۰ نویسه باشد.");
        }
        if (rating == null || rating < 1 || rating > 5) {
            throw StorefrontException.badRequest("INVALID_REVIEW", "امتیاز باید بین ۱ تا ۵ باشد.");
        }
        if (comment.isEmpty() || comment.length() > 2000) {
            throw StorefrontException.badRequest("INVALID_REVIEW", "متن دیدگاه باید بین ۱ تا ۲۰۰۰ نویسه باشد.");
        }
        TenantContext context = TenantContextHolder.get();
        String userId = context == null ? null : context.actorId().toString();
        boolean verified = false;
        if (userId != null) {
            Integer purchases = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM storefront_order o
                    JOIN storefront_order_item i ON i.tenant_id = o.tenant_id AND i.order_id = o.id
                    WHERE o.tenant_id = ? AND o.user_id = ? AND i.product_id = ?
                      AND o.status IN ('DELIVERED', 'RETURN_REQUESTED', 'RETURNED', 'SHIPPED', 'PREPARING', 'PAID')
                    """, Integer.class, tenantId, userId, productId);
            verified = purchases != null && purchases > 0;
        }
        String id = "rev-" + System.currentTimeMillis() + "-" + UuidCreator.getTimeOrderedEpoch().toString().substring(24);
        jdbc.update("""
                INSERT INTO storefront_product_review
                    (tenant_id, id, product_id, user_id, author_name, rating, comment, verified_purchase)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, tenantId, id, productId, userId, author, rating, comment, verified);
        jdbc.update("""
                UPDATE storefront_product SET reviews_count = reviews_count + 1
                WHERE tenant_id = ? AND id = ?
                """, tenantId, productId);
        List<ProductReview> created = jdbc.query("""
                SELECT id, product_id, author_name, rating, comment, created_at, verified_purchase
                FROM storefront_product_review WHERE tenant_id = ? AND id = ?
                """, (rs, row) -> mapReview(rs), tenantId, id);
        if (created.isEmpty()) throw new IllegalStateException("Created review was not found");
        return created.getFirst();
    }

    // ------------------------------------------------------------------ academy / editorial

    /** One public card per published class; class fees are frozen at creation and displayed in toman. */
    public List<Course> courses(String slug) {
        return offerings(slug, null);
    }

    public Course course(String slug, String courseId) {
        return offerings(slug, courseId).stream().findFirst().orElseThrow(() -> courseNotFound());
    }

    private List<Course> offerings(String slug, String id) {
        String tenant = publicTenantId(slug);
        requireModule(tenant, MODULE_ACADEMY);
        return jdbc.query("""
                SELECT c.id,co.title,c.public_category,co.level_name,c.public_format,c.public_image,co.gallery_json,
                       c.original_price,c.deposit,
                       IF(c.currency='IRR',c.tuition/10,c.tuition) AS price,p.display_name,t.starts_on,co.syllabus,
                       (SELECT COUNT(*) FROM academy_enrollment e WHERE e.tenant_id=c.tenant_id AND e.class_id=c.id
                           AND e.status IN ('ENROLLED','COMPLETED')) AS students,
                       (SELECT COUNT(*) FROM academy_session s WHERE s.tenant_id=c.tenant_id AND s.class_id=c.id
                           AND s.status='SCHEDULED') AS lessons,
                       (SELECT SUM(TIMESTAMPDIFF(MINUTE,s.starts_at,s.ends_at)) FROM academy_session s
                           WHERE s.tenant_id=c.tenant_id AND s.class_id=c.id AND s.status='SCHEDULED') AS minutes
                FROM academy_class c JOIN academy_course co ON co.tenant_id=c.tenant_id AND co.id=c.course_id
                JOIN academy_term t ON t.tenant_id=c.tenant_id AND t.id=c.term_id
                JOIN academy_person p ON p.tenant_id=c.tenant_id AND p.id=c.instructor_id
                JOIN academy_visible_class visible ON visible.tenant_id=c.tenant_id AND visible.id=c.id
                WHERE c.tenant_id=?
                    AND (? IS NULL OR c.id=?) ORDER BY t.starts_on,co.title,c.id
                """, (rs,index) -> {
            String key = rs.getString("id");
            String syllabus = java.util.Objects.toString(rs.getString("syllabus"), "");
            List<String> gallery = readList(rs.getString("gallery_json"), new TypeReference<List<String>>() { });
            String cover = gallery.isEmpty() ? rs.getString("public_image") : gallery.getFirst();
            return new Course(key, key.substring(0,8), rs.getString("title"), rs.getString("public_category"),
                    rs.getString("level_name"), rs.getString("public_format"), rs.getInt("minutes")/60,
                    rs.getInt("lessons"), rs.getLong("price"), rs.getObject("original_price",Long.class), "", rs.getInt("students"),
                    rs.getString("display_name"), "", null, cover, "espresso",
                    rs.getString("starts_on"), syllabus, List.of(), gallery, rs.getObject("deposit",Long.class));
        }, tenant, id, id);
    }

    public List<Article> articles(String slug) {
        String tenantId = publicTenantId(slug);
        requireModule(tenantId, MODULE_CMS);
        return jdbc.query("""
                SELECT id, category, title, read_time, date_label, excerpt
                FROM storefront_article WHERE tenant_id = ? AND active = TRUE
                ORDER BY sort_order, id LIMIT 200
                """, (rs, row) -> new Article(rs.getString("id"), rs.getString("category"), rs.getString("title"),
                rs.getString("read_time"), rs.getString("date_label"), rs.getString("excerpt")), tenantId);
    }

    public List<Testimonial> testimonials(String slug) {
        String tenantId = publicTenantId(slug);
        requireModule(tenantId, MODULE_CMS);
        return jdbc.query("""
                SELECT id, name, role, organization, quote
                FROM storefront_testimonial WHERE tenant_id = ? AND active = TRUE
                ORDER BY sort_order, id LIMIT 200
                """, (rs, row) -> new Testimonial(rs.getString("id"), rs.getString("name"), rs.getString("role"),
                rs.getString("organization"), rs.getString("quote")), tenantId);
    }

    // ------------------------------------------------------------------ shipping / payment methods

    public List<ShippingMethod> shippingMethods(String tenantId) {
        return jdbc.query("""
                SELECT id, code, title, description, eta_label, base_fee, free_over, requires_date_slot,
                       time_slots_json
                FROM storefront_shipping_method WHERE tenant_id = ? AND active = TRUE
                ORDER BY sort_order, id
                """, (rs, row) -> mapShippingMethod(rs), tenantId);
    }

    public List<PaymentMethod> paymentMethods(String tenantId) {
        return jdbc.query("""
                SELECT id, code, title, description, badge, bank_details_json
                FROM storefront_payment_method WHERE tenant_id = ? AND active = TRUE AND code IN ('cod','card_to_card')
                ORDER BY sort_order, id
                """, (rs, row) -> {
            String bankJson = rs.getString("bank_details_json");
            BankDetails bank = bankJson == null || bankJson.isBlank() ? null : read(bankJson, new TypeReference<BankDetails>() { });
            return new PaymentMethod(rs.getString("id"), rs.getString("code"), rs.getString("title"),
                    rs.getString("description"), rs.getString("badge"), bank);
        }, tenantId);
    }

    // ------------------------------------------------------------------ mapping helpers

    ShippingMethod mapShippingMethod(ResultSet rs) throws SQLException {
        return new ShippingMethod(rs.getString("id"), rs.getString("code"), rs.getString("title"),
                rs.getString("description"), rs.getString("eta_label"), rs.getLong("base_fee"),
                nullableLong(rs, "free_over"), rs.getBoolean("requires_date_slot"),
                readList(rs.getString("time_slots_json"), new TypeReference<List<String>>() { }));
    }

    private Product mapProduct(ResultSet rs) throws SQLException {
        List<String> variants = readList(rs.getString("variants_json"), new TypeReference<List<String>>() { });
        List<ProductSpec> specs = readList(rs.getString("specs_json"), new TypeReference<List<ProductSpec>>() { });
        List<String> benefits = readList(rs.getString("benefits_json"), new TypeReference<List<String>>() { });
        return new Product(rs.getString("id"), rs.getString("sku"), rs.getString("name"), rs.getString("category"),
                rs.getString("subtitle"), rs.getString("type"), rs.getLong("price"), nullableLong(rs, "old_price"),
                java.util.Objects.toString(rs.getString("rating"), ""), rs.getInt("reviews_count"), rs.getString("tag"), rs.getBoolean("in_stock"),
                rs.getInt("stock_count"), rs.getString("image"), rs.getString("visual_tone"), variants, specs,
                benefits, rs.getString("description"),
                readList(rs.getString("gallery_json"), new TypeReference<List<String>>() { }));
    }

    private ProductReview mapReview(ResultSet rs) throws SQLException {
        return new ProductReview(rs.getString("id"), rs.getString("product_id"), rs.getString("author_name"),
                rs.getInt("rating"), rs.getString("comment"), instant(rs.getTimestamp("created_at")),
                rs.getBoolean("verified_purchase"));
    }

    <T> T read(String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (tools.jackson.core.JacksonException invalid) {
            throw new IllegalStateException("Invalid JSON value in storefront catalog", invalid);
        }
    }

    <T> List<T> readList(String value, TypeReference<List<T>> type) {
        if (value == null || value.isBlank()) return List.of();
        return read(value, type);
    }

    static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    static LocalDate localDate(java.sql.Date value) {
        return value == null ? null : value.toLocalDate();
    }

    static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static StorefrontException siteNotFound() {
        return StorefrontException.notFound("SITE_NOT_FOUND", "سایت مورد نظر پیدا نشد.");
    }

    private static StorefrontException productNotFound() {
        return StorefrontException.notFound("PRODUCT_NOT_FOUND", "محصول مورد نظر پیدا نشد.");
    }

    private static StorefrontException courseNotFound() {
        return StorefrontException.notFound("COURSE_NOT_FOUND", "دوره مورد نظر پیدا نشد.");
    }
}
